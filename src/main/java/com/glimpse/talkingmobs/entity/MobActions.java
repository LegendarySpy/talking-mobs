package com.glimpse.talkingmobs.entity;

import com.glimpse.talkingmobs.TalkingMobs;
import com.glimpse.talkingmobs.llm.Dialogue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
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

	private static final Map<UUID, Long> FOLLOWING = new ConcurrentHashMap<>();
	private static final Map<UUID, PlaceStore.Place> ERRANDS = new ConcurrentHashMap<>();
	private static final Map<UUID, Grudge> GRUDGES = new ConcurrentHashMap<>();
	private static final long GRUDGE_MILLIS = 30_000;

	private record Grudge(UUID victim, long until) {
	}

	public static boolean available(Minecraft client) {
		return client.hasSingleplayerServer();
	}

	public static boolean isFollowing(UUID uuid) {
		Long until = FOLLOWING.get(uuid);
		return until != null && until > System.currentTimeMillis();
	}

	public static String describeActivity(UUID uuid) {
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

	public static void perform(Minecraft client, Entity clientEntity, List<Dialogue.Act> acts) {
		if (acts.isEmpty() || !available(client)) {
			return;
		}
		UUID uuid = clientEntity.getUUID();

		for (Dialogue.Act act : acts) {
			switch (act.verb()) {
				case "follow" -> {
					FOLLOWING.put(uuid, System.currentTimeMillis() + FOLLOW_MILLIS);
					ERRANDS.remove(uuid);
				}
				case "stay", "sit", "flee" -> {
					FOLLOWING.remove(uuid);
					ERRANDS.remove(uuid);
					if (act.verb().equals("stay")) {
						GRUDGES.remove(uuid);
					}
				}
				case "goto" -> FOLLOWING.remove(uuid);
				default -> {
				}
			}
		}
		onServer(client, clientEntity, (mob, player, level) -> {
			for (Dialogue.Act act : acts) {
				run(act, mob, player, level);
			}
		});
	}

	private static void run(Dialogue.Act act, Mob mob, Player player, ServerLevel level) {
		switch (act.verb()) {
			case "follow", "approach" -> {
				if (mob instanceof TamableAnimal tamable) {
					tamable.setInSittingPose(false);
				}
				mob.getNavigation().moveTo(player, SPEED);
				mob.lookAt(player, 30f, 30f);
			}
			case "stay" -> mob.getNavigation().stop();
			case "flee" -> {
				Vec3 away = mob.position().subtract(player.position()).normalize().scale(12);
				Vec3 target = mob.position().add(away);
				mob.getNavigation().moveTo(target.x, target.y, target.z, SPEED * 1.3);
			}
			case "look" -> mob.lookAt(player, 60f, 60f);
			case "remember" -> TalkingMobs.places.remember(act.value(),
					player.getX(), player.getY(), player.getZ());
			case "goto" -> {
				PlaceStore.Place place = TalkingMobs.places.find(act.value());
				if (place != null) {
					if (mob instanceof TamableAnimal tamable) {
						tamable.setInSittingPose(false);
					}
					ERRANDS.put(mob.getUUID(), place);
					FOLLOWING.remove(mob.getUUID());
					mob.getNavigation().moveTo(place.x, place.y, place.z, SPEED);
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
				LivingEntity victim = act.value().isBlank()
						? nearestEnemy(mob, level).orElse(null)
						: namedNearby(act.value(), mob, level);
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
				mob.getNavigation().stop();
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
		if ((FOLLOWING.isEmpty() && ERRANDS.isEmpty() && GRUDGES.isEmpty())
				|| !available(client) || client.level == null) {
			return;
		}
		java.util.Set<UUID> wanted = new java.util.HashSet<>(FOLLOWING.keySet());
		wanted.addAll(ERRANDS.keySet());
		wanted.addAll(GRUDGES.keySet());
		for (Grudge grudge : GRUDGES.values()) {
			wanted.add(grudge.victim());
		}
		Map<UUID, Entity> present = resolve(client, wanted);

		tickErrands(client, present);
		tickGrudges(client, present);
		if (FOLLOWING.isEmpty()) {
			return;
		}
		long now = System.currentTimeMillis();
		FOLLOWING.entrySet().removeIf(entry -> entry.getValue() < now);

		for (UUID uuid : FOLLOWING.keySet()) {
			Entity entity = present.get(uuid);
			if (entity == null) {
				continue;
			}
			onServer(client, entity, (mob, player, level) -> {
				if (mob.distanceTo(player) > 3.5) {
					mob.getNavigation().moveTo(player, SPEED);
				}
				mob.lookAt(player, 30f, 30f);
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
			if (dx * dx + dz * dz < 9.0) {
				ERRANDS.remove(errand.getKey());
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
