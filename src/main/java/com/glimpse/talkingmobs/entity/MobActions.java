package com.glimpse.talkingmobs.entity;

import com.glimpse.talkingmobs.TalkingMobs;
import com.glimpse.talkingmobs.llm.Dialogue;
import com.glimpse.talkingmobs.mixin.MobTargetAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.behavior.EntityTracker;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public class MobActions {
	private static final double SPEED = 1.0;
	private static final long FOLLOW_MILLIS = 90_000;
	private static final long APPROACH_MILLIS = 8_000;
	private static final long ERRAND_MILLIS = 90_000;
	private static final double HOP = 12.0;
	private static final float PATH_ROOM = 32f;

	private static final Map<UUID, Long> FOLLOWING = new ConcurrentHashMap<>();
	private static final Map<UUID, PlaceStore.Place> ERRANDS = new ConcurrentHashMap<>();
	private static final Map<UUID, Long> ERRAND_UNTIL = new ConcurrentHashMap<>();
	private static final Map<UUID, Grudge> GRUDGES = new ConcurrentHashMap<>();
	private static final long GRUDGE_MILLIS = 30_000;
	private static final Map<UUID, Long> TRUCE = new ConcurrentHashMap<>();
	private static final long TRUCE_MILLIS = 120_000;
	private static final long ABANDON_MILLIS = 300_000;

	private record Grudge(UUID victim, long until) {
	}

	public static boolean available(Minecraft client) {
		return client.hasSingleplayerServer();
	}

	public static boolean isFollowing(UUID uuid) {
		Long until = FOLLOWING.get(uuid);
		return until != null && until > System.currentTimeMillis();
	}

	public static String describeActivity(Minecraft client, Entity clientEntity) {
		UUID uuid = clientEntity.getUUID();
		// Ask the server what it is actually set on. A hostile mob attacking you of its
		// own accord has no grudge on record here, and the client copy has no target.
		String fighting = currentTarget(client, clientEntity);
		if (!fighting.isEmpty()) {
			return fighting;
		}
		if (isFollowing(uuid)) {
			return "you are following this player about";
		}
		if (ERRANDS.containsKey(uuid)) {
			return "you are on your way somewhere they sent you";
		}
		Grudge grudge = GRUDGES.get(uuid);
		if (grudge != null && grudge.until() > System.currentTimeMillis()) {
			return "you are set on attacking someone right now";
		}
		return "";
	}

	private static String currentTarget(Minecraft client, Entity clientEntity) {
		if (!available(client)) {
			return "";
		}
		CompletableFuture<String> answer = new CompletableFuture<>();
		client.execute(() -> onServer(client, clientEntity, (mob, player, level) -> {
			LivingEntity target = mob.getTarget();
			answer.complete(target == null ? ""
					: target == player
							? "you are attacking this player, right now, as they speak"
							: "you are attacking " + target.getName().getString() + " right now");
		}));
		try {
			return answer.get(300, TimeUnit.MILLISECONDS);
		} catch (Exception err) {
			return "";
		}
	}

	public static String describeWares(Minecraft client, Entity clientEntity) {
		if (!available(client)) {
			return "you cannot say, not on someone else's world";
		}
		CompletableFuture<String> answer = new CompletableFuture<>();
		client.execute(() ->
				onServer(client, clientEntity, (mob, player, level) -> answer.complete(offersOf(mob))));
		try {
			return answer.get(2, TimeUnit.SECONDS);
		} catch (Exception err) {
			return "you cannot bring your stock to mind";
		}
	}

	private static String offersOf(Mob mob) {
		if (!(mob instanceof Merchant merchant)) {
			return "you have nothing to trade; you are not a trader";
		}
		MerchantOffers offers = merchant.getOffers();
		if (offers == null || offers.isEmpty()) {
			return "you have not settled on anything to trade yet";
		}
		List<String> described = new ArrayList<>();
		for (MerchantOffer offer : offers) {
			if (offer.isOutOfStock()) {
				continue;
			}
			StringBuilder line = new StringBuilder(describeStack(offer.getCostA()));
			if (!offer.getCostB().isEmpty()) {
				line.append(" and ").append(describeStack(offer.getCostB()));
			}
			line.append(" for ").append(describeStack(offer.getResult()));
			described.add(line.toString());
		}
		if (described.isEmpty()) {
			return "you are out of stock on everything until you restock";
		}
		return String.join("; ", described);
	}

	private static String describeStack(ItemStack stack) {
		return stack.getCount() + " " + stack.getHoverName().getString();
	}

	public static String perform(Minecraft client, Entity clientEntity, List<Dialogue.Act> acts) {
		if (acts.isEmpty() || !available(client)) {
			return "";
		}
		UUID uuid = clientEntity.getUUID();

		for (Dialogue.Act act : acts) {
			switch (act.verb()) {
				case "follow" -> {
					FOLLOWING.put(uuid, System.currentTimeMillis() + FOLLOW_MILLIS);
					ERRANDS.remove(uuid);
					ERRAND_UNTIL.remove(uuid);
				}
				case "approach" -> {
					// Walk over, then stop. Runs through the follow bookkeeping so the
					// move flag is always handed back by the tick that expires it.
					FOLLOWING.merge(uuid, System.currentTimeMillis() + APPROACH_MILLIS,
							Math::max);
					ERRANDS.remove(uuid);
					ERRAND_UNTIL.remove(uuid);
				}
				case "stay", "sit", "flee" -> {
					FOLLOWING.remove(uuid);
					ERRANDS.remove(uuid);
					ERRAND_UNTIL.remove(uuid);
					GRUDGES.remove(uuid);
				}
				case "goto" -> FOLLOWING.remove(uuid);
				default -> {
				}
			}
		}
		// The mob finds out whether what it tried actually happened, so it can put
		// that right in the same breath instead of announcing something untrue.
		CompletableFuture<String> report = new CompletableFuture<>();
		client.execute(() -> onServer(client, clientEntity, (mob, player, level) -> {
			StringBuilder note = new StringBuilder();
			for (Dialogue.Act act : acts) {
				run(act, mob, player, level, note);
			}
			report.complete(note.toString().trim());
		}));
		try {
			return report.get(1, TimeUnit.SECONDS);
		} catch (Exception err) {
			return "";
		}
	}

	// Clearing the target achieves nothing on its own: the targeting goals just pick
	// the player again on the very next tick. The control flag is what actually holds
	// them off, and it stays off until the truce runs out.
	private static void callOff(Mob mob) {
		mob.setTarget(null);
		mob.setLastHurtByMob(null);
		if (mob instanceof NeutralMob neutral) {
			neutral.stopBeingAngry();
		}
		forgetTargetMemory(mob);
		if (holdOffTargeting(mob, true)) {
			TRUCE.put(mob.getUUID(), System.currentTimeMillis() + TRUCE_MILLIS);
		}
	}

	private static boolean holdOffTargeting(Mob mob, boolean off) {
		try {
			GoalSelector targeting = ((MobTargetAccessor) mob).talkingmobs$targetSelector();
			if (off) {
				targeting.disableControlFlag(Goal.Flag.TARGET);
			} else {
				targeting.enableControlFlag(Goal.Flag.TARGET);
			}
			return true;
		} catch (Throwable err) {
			return false;
		}
	}

	// Piglins, hoglins and the like keep their quarry in the brain rather than a goal.
	private static void forgetTargetMemory(Mob mob) {
		try {
			mob.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
			mob.getBrain().eraseMemory(MemoryModuleType.ANGRY_AT);
		} catch (Throwable err) {
			// mob has no such memory, nothing to forget
		}
	}

	private static void resume(Mob mob) {
		holdOffTargeting(mob, false);
	}

	// Wandering goals take the move flag back next tick, and a villager walks
	// wherever its brain says, so hold the flag off and set the walk target too.
	private static void driveToward(Mob mob, Player player) {
		if (mob instanceof TamableAnimal tamable) {
			tamable.setInSittingPose(false);
		}
		mob.getGoalSelector().disableControlFlag(Goal.Flag.MOVE);
		remember(mob, MemoryModuleType.LOOK_TARGET, new EntityTracker(player, true));
		mob.getNavigation().setRequiredPathLength(PATH_ROOM);
		if (mob.distanceTo(player) <= HOP) {
			remember(mob, MemoryModuleType.WALK_TARGET, new WalkTarget(player, (float) SPEED, 2));
			mob.getNavigation().moveTo(player, SPEED);
		} else {
			Vec3 leg = nextLeg(mob, player.getX(), player.getY(), player.getZ());
			remember(mob, MemoryModuleType.WALK_TARGET, new WalkTarget(leg, (float) SPEED, 2));
			mob.getNavigation().moveTo(leg.x, leg.y, leg.z, SPEED);
		}
		mob.lookAt(player, 30f, 30f);
	}

	private static void walkTo(Mob mob, double x, double y, double z) {
		mob.getGoalSelector().disableControlFlag(Goal.Flag.MOVE);
		Vec3 leg = nextLeg(mob, x, y, z);
		remember(mob, MemoryModuleType.WALK_TARGET, new WalkTarget(leg, (float) SPEED, 2));
		mob.getNavigation().setRequiredPathLength(PATH_ROOM);
		mob.getNavigation().moveTo(leg.x, leg.y, leg.z, SPEED);
	}

	// Vanilla will not path further than a mob's follow range, which is 16 blocks for
	// most animals, and returns no path at all beyond it. So walk it in stages.
	private static Vec3 nextLeg(Mob mob, double x, double y, double z) {
		double dx = x - mob.getX();
		double dz = z - mob.getZ();
		double flat = Math.sqrt(dx * dx + dz * dz);
		if (flat <= HOP) {
			return new Vec3(x, y, z);
		}
		return new Vec3(mob.getX() + dx / flat * HOP, mob.getY(), mob.getZ() + dz / flat * HOP);
	}

	private static void releaseMovement(Mob mob) {
		mob.getGoalSelector().enableControlFlag(Goal.Flag.MOVE);
		forget(mob, MemoryModuleType.WALK_TARGET);
	}

	private static <U> void remember(Mob mob, MemoryModuleType<U> type, U value) {
		try {
			mob.getBrain().setMemory(type, value);
		} catch (Throwable err) {
			// this kind of mob keeps no such memory
		}
	}

	private static void forget(Mob mob, MemoryModuleType<?> type) {
		try {
			mob.getBrain().eraseMemory(type);
		} catch (Throwable err) {
			// as above
		}
	}

	private static void tickTruces(Minecraft client, Map<UUID, Entity> present) {
		if (TRUCE.isEmpty()) {
			return;
		}
		long now = System.currentTimeMillis();
		for (Map.Entry<UUID, Long> entry : TRUCE.entrySet()) {
			Entity entity = present.get(entry.getKey());
			if (entity == null) {
				continue;
			}
			boolean over = entry.getValue() < now;
			if (over) {
				TRUCE.remove(entry.getKey());
			}
			onServer(client, entity, (mob, player, level) -> {
				// Hit it while it is standing down and the truce is off. Otherwise you
				// could talk anything into holding still and kill it for free.
				if (over || mob.getLastHurtByMob() == player) {
					TRUCE.remove(mob.getUUID());
					resume(mob);
					return;
				}
				// A brain mob will have picked its quarry up again by now.
				mob.setTarget(null);
				forgetTargetMemory(mob);
			});
		}
	}

	private static void run(Dialogue.Act act, Mob mob, Player player, ServerLevel level,
			StringBuilder note) {
		switch (act.verb()) {
			case "follow", "approach" -> driveToward(mob, player);
			case "stay" -> {
				releaseMovement(mob);
				mob.getNavigation().stop();
				callOff(mob);
			}
			case "flee" -> {
				callOff(mob);
				// Backing off is a one-off, so hand movement straight back. Holding the
				// flag here would leave a mob that had been following frozen for good.
				releaseMovement(mob);
				Vec3 away = mob.position().subtract(player.position()).normalize().scale(12);
				Vec3 target = mob.position().add(away);
				mob.getNavigation().moveTo(target.x, target.y, target.z, SPEED * 1.3);
			}
			case "look" -> mob.lookAt(player, 60f, 60f);
			case "remember" -> TalkingMobs.places.remember(act.value(),
					player.getX(), player.getY(), player.getZ());
			case "goto" -> {
				PlaceStore.Place place = TalkingMobs.places.find(act.value());
				if (place == null) {
					// Nowhere by that name. Following was already dropped, so give the
					// mob its legs back rather than leaving it standing still.
					releaseMovement(mob);
					note.append("You know nowhere called \"").append(act.value())
							.append("\", and have not moved. ");
				} else {
					if (mob instanceof TamableAnimal tamable) {
						tamable.setInSittingPose(false);
					}
					ERRANDS.put(mob.getUUID(), place);
					ERRAND_UNTIL.put(mob.getUUID(), System.currentTimeMillis() + ERRAND_MILLIS);
					FOLLOWING.remove(mob.getUUID());
					walkTo(mob, place.x, place.y, place.z);
					note.append("You set off, ")
							.append(PlaceStore.wayTo(place, mob.getX(), mob.getZ())).append(". ");
				}
			}
			case "jump" -> mob.getJumpControl().jump();
			case "emote" -> emote(act.value(), mob, level);
			case "name" -> {
				String name = act.value();
				if (!name.isBlank() && name.length() <= 24) {
					mob.setCustomName(Component.literal(name));
					mob.setCustomNameVisible(true);
				}
			}
			case "attack" -> {
				TRUCE.remove(mob.getUUID());
				resume(mob);
				LivingEntity victim = act.value().isBlank()
						? nearestEnemy(mob, level).orElse(null)
						: namedNearby(act.value(), mob, level);
				if (victim == null) {
					note.append("You cannot see anyone like that nearby. ");
				}
				if (victim != null) {
					mob.setTarget(victim);
					GRUDGES.put(mob.getUUID(),
							new Grudge(victim.getUUID(), System.currentTimeMillis() + GRUDGE_MILLIS));
				}
			}
			case "befriend" -> {
				if (mob instanceof TamableAnimal tamable && !tamable.isTame()) {
					tamable.tame(player);
					emote("love", mob, level);
				}
			}
			case "sit" -> {
				releaseMovement(mob);
				mob.getNavigation().stop();
				callOff(mob);
				if (mob instanceof TamableAnimal tamable) {
					tamable.setInSittingPose(true);
				}
			}
			case "stand" -> {
				if (mob instanceof TamableAnimal tamable) {
					tamable.setInSittingPose(false);
				}
			}
			default -> {
			}
		}
	}

	private static void emote(String mood, Mob mob, ServerLevel level) {
		ParticleOptions particle = switch (mood == null ? "" : mood.toLowerCase()) {
			case "angry", "cross", "furious" -> ParticleTypes.ANGRY_VILLAGER;
			case "love", "fond", "affectionate" -> ParticleTypes.HEART;
			case "sad", "unhappy", "afraid" -> ParticleTypes.SMOKE;
			default -> ParticleTypes.HAPPY_VILLAGER;
		};
		level.sendParticles(particle,
				mob.getX(), mob.getY() + mob.getBbHeight() + 0.3, mob.getZ(),
				8, 0.35, 0.25, 0.35, 0.02);
	}

	private static LivingEntity namedNearby(String wanted, Mob mob, ServerLevel level) {
		String needle = wanted.toLowerCase().replaceAll("^(the|that|a)\\s+", "").trim();
		if (needle.isEmpty()) {
			return null;
		}
		LivingEntity byName = null;
		LivingEntity byKind = null;
		double bestName = Double.MAX_VALUE;
		double bestKind = Double.MAX_VALUE;

		for (Entity candidate : level.getEntities(mob, mob.getBoundingBox().inflate(24))) {
			if (!(candidate instanceof LivingEntity living) || candidate == mob) {
				continue;
			}
			double distance = candidate.distanceToSqr(mob);
			String named = candidate.hasCustomName() && candidate.getCustomName() != null
					? candidate.getCustomName().getString().toLowerCase()
					: "";

			if (!named.isEmpty() && (needle.contains(named) || named.contains(needle))
					&& distance < bestName) {
				bestName = distance;
				byName = living;
				continue;
			}
			String kind = candidate.getType().getDescription().getString().toLowerCase();
			if ((kind.contains(needle) || needle.contains(kind)) && distance < bestKind) {
				bestKind = distance;
				byKind = living;
			}
		}
		return byName != null ? byName : byKind;
	}

	private static java.util.Optional<LivingEntity> nearestEnemy(Mob mob, ServerLevel level) {
		LivingEntity best = null;
		double bestDistance = Double.MAX_VALUE;
		for (Entity candidate : level.getEntities(mob, mob.getBoundingBox().inflate(16))) {
			if (candidate instanceof LivingEntity living && candidate instanceof Enemy) {
				double distance = candidate.distanceToSqr(mob);
				if (distance < bestDistance) {
					bestDistance = distance;
					best = living;
				}
			}
		}
		return java.util.Optional.ofNullable(best);
	}

	public static void tick(Minecraft client) {
		if ((FOLLOWING.isEmpty() && ERRANDS.isEmpty() && GRUDGES.isEmpty() && TRUCE.isEmpty())
				|| !available(client) || client.level == null) {
			return;
		}
		java.util.Set<UUID> wanted = new java.util.HashSet<>(FOLLOWING.keySet());
		wanted.addAll(ERRANDS.keySet());
		wanted.addAll(GRUDGES.keySet());
		wanted.addAll(TRUCE.keySet());
		for (Grudge grudge : GRUDGES.values()) {
			wanted.add(grudge.victim());
		}
		Map<UUID, Entity> present = resolve(client, wanted);

		tickTruces(client, present);
		tickErrands(client, present);
		tickGrudges(client, present);
		if (FOLLOWING.isEmpty()) {
			return;
		}
		long now = System.currentTimeMillis();
		for (Map.Entry<UUID, Long> entry : FOLLOWING.entrySet()) {
			Entity entity = present.get(entry.getKey());
			boolean over = entry.getValue() < now;
			if (entity == null) {
				// Cannot hand the move flag back to a mob that is not here. Keep the
				// entry so a mob that wanders back gets released rather than frozen.
				if (now - entry.getValue() > ABANDON_MILLIS) {
					FOLLOWING.remove(entry.getKey());
				}
				continue;
			}
			if (over) {
				FOLLOWING.remove(entry.getKey());
			}
			onServer(client, entity, (mob, player, level) -> {
				if (over) {
					releaseMovement(mob);
				} else if (mob.distanceTo(player) > 2.5) {
					driveToward(mob, player);
				} else {
					mob.lookAt(player, 30f, 30f);
				}
			});
		}
	}

	private static void tickGrudges(Minecraft client, Map<UUID, Entity> present) {
		long now = System.currentTimeMillis();
		GRUDGES.entrySet().removeIf(entry -> entry.getValue().until() < now);
		for (Map.Entry<UUID, Grudge> grudge : GRUDGES.entrySet()) {
			Entity attacker = present.get(grudge.getKey());
			Entity victim = present.get(grudge.getValue().victim());
			if (attacker == null || victim == null || !victim.isAlive()) {
				GRUDGES.remove(grudge.getKey());
				continue;
			}
			int victimId = victim.getId();
			onServer(client, attacker, (mob, player, level) -> {
				if (level.getEntity(victimId) instanceof LivingEntity target && target.isAlive()) {
					mob.setTarget(target);
				}
			});
		}
	}

	private static void tickErrands(Minecraft client, Map<UUID, Entity> present) {
		for (Map.Entry<UUID, PlaceStore.Place> errand : ERRANDS.entrySet()) {
			Entity entity = present.get(errand.getKey());
			if (entity == null) {
				continue;
			}
			PlaceStore.Place place = errand.getValue();
			double dx = entity.getX() - place.x;
			double dz = entity.getZ() - place.z;
			Long until = ERRAND_UNTIL.get(errand.getKey());
			boolean arrived = dx * dx + dz * dz < 9.0;
			boolean gaveUp = until != null && until < System.currentTimeMillis();
			if (arrived || gaveUp) {
				ERRANDS.remove(errand.getKey());
				ERRAND_UNTIL.remove(errand.getKey());
				onServer(client, entity, (mob, player, level) -> releaseMovement(mob));
				continue;
			}
			onServer(client, entity, (mob, player, level) ->
					mob.getNavigation().moveTo(place.x, place.y, place.z, SPEED));
		}
	}

	private static Map<UUID, Entity> resolve(Minecraft client, java.util.Set<UUID> wanted) {
		Map<UUID, Entity> found = new java.util.HashMap<>();
		if (client.level == null || wanted.isEmpty()) {
			return found;
		}
		for (Entity candidate : client.level.entitiesForRendering()) {
			if (wanted.contains(candidate.getUUID())) {
				found.put(candidate.getUUID(), candidate);
			}
		}
		return found;
	}

	private interface MobTask {
		void run(Mob mob, Player player, ServerLevel level);
	}

	private static void onServer(Minecraft client, Entity clientEntity, MobTask task) {
		IntegratedServer server = client.getSingleplayerServer();
		if (server == null || client.level == null || client.player == null) {
			return;
		}
		// Ids here, entities on the far side. The client copies are different objects.
		int entityId = clientEntity.getId();
		int playerId = client.player.getId();
		var dimension = client.level.dimension();

		server.execute(() -> {
			ServerLevel level = server.getLevel(dimension);
			if (level == null) {
				return;
			}
			if (level.getEntity(entityId) instanceof Mob mob
					&& level.getEntity(playerId) instanceof Player player) {
				task.run(mob, player, level);
			}
		});
	}
}
