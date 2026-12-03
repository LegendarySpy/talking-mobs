package com.glimpse.talkingmobs.entity;

import com.glimpse.talkingmobs.TalkingMobs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

public class ContextCollector {
	public static EntityContext collect(Minecraft client, Entity entity) {
		EntityContext context = new EntityContext();
		context.uuid = entity.getUUID();
		context.typeId = EntityType.getKey(entity.getType()).toString();
		context.typeName = entity.getType().getDescription().getString();
		context.seedName = MemoryStore.seedName(context.uuid);
		if (entity.hasCustomName() && entity.getCustomName() != null) {
			context.customName = entity.getCustomName().getString();
		}

		if (entity instanceof LivingEntity living) {
			collectLiving(context, living, client.player);
		}
		if (entity instanceof Villager villager) {
			collectVillager(context, villager);
		}
		if (entity instanceof TamableAnimal tamable) {
			collectTamed(context, tamable, client);
		}
		collectWorld(context, client, entity);
		collectPlayer(context, client.player, entity);
		if (TalkingMobs.config.surroundings) {
			collectSurroundings(context, client, entity);
		}
		return context;
	}

	private static final int MAX_NEIGHBOURS = 6;

	private static void collectSurroundings(EntityContext context, Minecraft client, Entity entity) {
		String described = describeNeighbours(client, entity);
		if (!described.isEmpty()) {
			context.put("others around you", described);
		}
	}

	public static String describeNeighbours(Minecraft client, Entity entity) {
		if (client.level == null) {
			return "";
		}
		List<Entity> nearby = new ArrayList<>();
		for (Entity other : client.level.entitiesForRendering()) {
			if (other == entity || other == client.player || !(other instanceof LivingEntity)
					|| !other.isAlive()) {
				continue;
			}
			if (other.distanceTo(entity) <= 16f) {
				nearby.add(other);
			}
		}
		if (nearby.isEmpty()) {
			return "nothing but empty ground";
		}
		nearby.sort((left, right) -> Float.compare(left.distanceTo(entity), right.distanceTo(entity)));

		List<String> described = new ArrayList<>();
		for (Entity other : nearby.subList(0, Math.min(MAX_NEIGHBOURS, nearby.size()))) {
			String kind = other.getType().getDescription().getString();
			String named = other.hasCustomName() && other.getCustomName() != null
					? " named " + other.getCustomName().getString()
					: "";
			described.add(String.format("a %s%s %d blocks %s",
					kind, named, Math.round(other.distanceTo(entity)), bearing(entity, other)));
		}
		if (nearby.size() > MAX_NEIGHBOURS) {
			described.add("and " + (nearby.size() - MAX_NEIGHBOURS) + " others further off");
		}
		return String.join(", ", described);
	}

	public static String describeOne(Minecraft client, Entity self, String who) {
		if (client.level == null || who == null || who.isBlank()) {
			return "you are not sure who they mean";
		}
		String needle = who.toLowerCase().replaceAll("^(the|that|a)\\s+", "").trim();
		Entity best = null;
		double nearest = Double.MAX_VALUE;
		for (Entity other : client.level.entitiesForRendering()) {
			if (other == self || !(other instanceof LivingEntity) || !other.isAlive()) {
				continue;
			}
			String kind = other.getType().getDescription().getString().toLowerCase();
			String named = other.hasCustomName() && other.getCustomName() != null
					? other.getCustomName().getString().toLowerCase()
					: "";
			if (!kind.contains(needle) && !needle.contains(kind) && !named.contains(needle)) {
				continue;
			}
			double distance = other.distanceToSqr(self);
			if (distance < nearest) {
				nearest = distance;
				best = other;
			}
		}
		if (best == null) {
			return "no such creature is anywhere near you";
		}

		StringBuilder detail = new StringBuilder("a ")
				.append(best.getType().getDescription().getString());
		if (best.hasCustomName() && best.getCustomName() != null) {
			detail.append(" called ").append(best.getCustomName().getString());
		}
		detail.append(", ").append(Math.round(best.distanceTo(self))).append(" blocks ")
				.append(bearing(self, best));
		if (best instanceof LivingEntity living) {
			int percent = living.getMaxHealth() > 0
					? Math.round(living.getHealth() / living.getMaxHealth() * 100f)
					: 100;
			detail.append(percent >= 100 ? ", unhurt" : ", hurt (" + percent + "% of its strength)");
			if (living.isBaby()) {
				detail.append(", still young");
			}
			ItemStack held = living.getMainHandItem();
			if (!held.isEmpty()) {
				detail.append(", holding ").append(held.getHoverName().getString());
			}
			if (living.isOnFire()) {
				detail.append(", and it is on fire");
			}
		}
		return detail.toString();
	}

	private static String bearing(Entity from, Entity to) {
		double dx = to.getX() - from.getX();
		double dz = to.getZ() - from.getZ();
		if (Math.abs(dx) > Math.abs(dz) * 2) {
			return dx > 0 ? "east" : "west";
		}
		if (Math.abs(dz) > Math.abs(dx) * 2) {
			return dz > 0 ? "south" : "north";
		}
		return (dz > 0 ? "south" : "north") + (dx > 0 ? "east" : "west");
	}

	private static void collectLiving(EntityContext context, LivingEntity living, LocalPlayer player) {
		float health = living.getHealth();
		float max = living.getMaxHealth();
		int percent = max > 0 ? Math.round(health / max * 100f) : 100;
		context.put("health", String.format("%.0f of %.0f (%d%%)", health, max, percent));
		if (percent <= 35) {
			context.put("condition", "badly hurt");
		} else if (percent < 100) {
			context.put("condition", "wounded");
		}

		if (living.isBaby()) {
			context.put("age", "you are still young");
		}

		ItemStack mainHand = living.getMainHandItem();
		if (!mainHand.isEmpty()) {
			context.put("holding", mainHand.getHoverName().getString());
		}
		ItemStack offHand = living.getOffhandItem();
		if (!offHand.isEmpty()) {
			context.put("holding in other hand", offHand.getHoverName().getString());
		}

		List<String> effects = new ArrayList<>();
		for (MobEffectInstance effect : living.getActiveEffects()) {
			effects.add(effect.getEffect().value().getDisplayName().getString());
		}
		if (!effects.isEmpty()) {
			context.put("affected by", String.join(", ", effects));
		}

		if (living.isOnFire()) {
			context.put("urgent", "you are on fire");
		}

		if (player != null && living.getLastHurtByMob() == player) {
			context.put("grievance", "this player hit you recently");
		}
	}

	private static void collectTamed(EntityContext context, TamableAnimal tamable, Minecraft client) {
		if (!tamable.isTame()) {
			context.put("bond", "you are wild, and belong to no one");
			return;
		}
		LivingEntity owner = tamable.getOwner();
		if (owner != null && owner == client.player) {
			context.put("bond", "this player tamed you and you are theirs; "
					+ "they are your person and you are devoted to them");
		} else if (owner != null) {
			context.put("bond", "you belong to " + owner.getName().getString()
					+ ", not to the one speaking to you");
		} else {
			context.put("bond", "you are tamed, though your person is not here");
		}
		if (tamable.isInSittingPose()) {
			context.put("posture", "you are sitting where you were told to wait");
		}
	}

	private static void collectVillager(EntityContext context, Villager villager) {
		var data = villager.getVillagerData();
		data.profession().unwrapKey()
				.ifPresent(key -> context.put("profession", key.identifier().getPath()));
		data.type().unwrapKey()
				.ifPresent(key -> context.put("home region", key.identifier().getPath()));
		context.put("trading level", String.valueOf(data.level()));
	}

	private static void collectWorld(EntityContext context, Minecraft client, Entity entity) {
		if (client.level == null) {
			return;
		}
		client.level.getBiome(entity.blockPosition()).unwrapKey()
				.ifPresent(key -> context.put("biome", key.identifier().getPath().replace('_', ' ')));
		String dimension = client.level.dimension().identifier().getPath();
		if (!dimension.equals("overworld")) {
			context.put("dimension", dimension.replace('_', ' '));
		}
		context.put("time", timeOfDay(client.level.getDefaultClockTime()));

		if (client.level.isThundering()) {
			context.put("weather", "thunderstorm");
		} else if (client.level.isRaining()) {
			context.put("weather", "raining");
		}
	}

	private static void collectPlayer(EntityContext context, LocalPlayer player, Entity entity) {
		if (player == null) {
			return;
		}

		context.put("who is speaking to you", player.getName().getString());
		context.put("player distance", String.format("%.1f blocks", player.distanceTo(entity)));

		ItemStack held = player.getMainHandItem();
		context.put("player is holding", held.isEmpty() ? "nothing" : held.getHoverName().getString());

		List<String> armour = new ArrayList<>();
		for (EquipmentSlot slot : new EquipmentSlot[]{
				EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
			ItemStack piece = player.getItemBySlot(slot);
			if (!piece.isEmpty()) {
				armour.add(piece.getHoverName().getString());
			}
		}
		if (!armour.isEmpty()) {
			context.put("player is wearing", String.join(", ", armour));
		}

		float percent = player.getMaxHealth() > 0
				? player.getHealth() / player.getMaxHealth() * 100f
				: 100f;

		List<String> manner = new ArrayList<>();
		if (percent <= 35) {
			manner.add("badly hurt");
		} else if (percent < 75) {
			manner.add("wounded");
		}
		if (player.isOnFire()) {
			manner.add("on fire");
		}
		if (player.isCrouching()) {
			manner.add("crouched low, moving quietly");
		} else if (player.isSprinting()) {
			manner.add("out of breath from running");
		}
		if (player.isInWater()) {
			manner.add("soaked through");
		}
		if (!manner.isEmpty()) {
			context.put("they look", String.join(", ", manner));
		}
	}

	private static String timeOfDay(long dayTime) {
		long time = dayTime % 24000L;
		if (time < 1000) {
			return "dawn";
		}
		if (time < 11000) {
			return "daytime";
		}
		if (time < 13000) {
			return "dusk";
		}
		if (time < 23000) {
			return "night";
		}
		return "just before dawn";
	}
}
