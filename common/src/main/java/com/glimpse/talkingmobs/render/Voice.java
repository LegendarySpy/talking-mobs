package com.glimpse.talkingmobs.render;

import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import com.glimpse.talkingmobs.mixin.MobSoundAccessor;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;

import java.util.Map;
import java.util.Random;

public class Voice {
	private static SoundEvent ownVoice(Entity entity) {
		try {
			if (entity instanceof Mob mob) {
				return ((MobSoundAccessor) mob).talkingmobs$ambientSound();
			}
		} catch (Throwable err) {
			// mixin didn't apply, fall through to the table below
		}
		return null;
	}

	private static final Map<String, SoundEvent> SOUNDS = Map.ofEntries(
			Map.entry("minecraft:villager", SoundEvents.VILLAGER_AMBIENT),
			Map.entry("minecraft:wandering_trader", SoundEvents.WANDERING_TRADER_AMBIENT),
			Map.entry("minecraft:sheep", SoundEvents.SHEEP_AMBIENT),
			Map.entry("minecraft:horse", SoundEvents.HORSE_AMBIENT),
			Map.entry("minecraft:fox", SoundEvents.FOX_AMBIENT),
			Map.entry("minecraft:goat", SoundEvents.GOAT_AMBIENT),
			Map.entry("minecraft:llama", SoundEvents.LLAMA_AMBIENT),
			Map.entry("minecraft:panda", SoundEvents.PANDA_AMBIENT),
			Map.entry("minecraft:parrot", SoundEvents.PARROT_AMBIENT),
			Map.entry("minecraft:zombie", SoundEvents.ZOMBIE_AMBIENT),
			Map.entry("minecraft:skeleton", SoundEvents.SKELETON_AMBIENT),
			Map.entry("minecraft:enderman", SoundEvents.ENDERMAN_AMBIENT),
			Map.entry("minecraft:spider", SoundEvents.SPIDER_AMBIENT),
			Map.entry("minecraft:bee", SoundEvents.BEE_LOOP)
	);

	public static void speak(Minecraft client, Entity entity) {
		if (client.level == null || entity == null) {
			return;
		}
		SoundEvent sound = ownVoice(entity);
		if (sound == null) {
			sound = SOUNDS.get(EntityType.getKey(entity.getType()).toString());
		}
		if (sound == null) {
			return;
		}
		Random random = new Random(entity.getUUID().getMostSignificantBits());
		float pitch = 0.85f + random.nextFloat() * 0.4f;
		client.level.playLocalSound(entity, sound, SoundSource.NEUTRAL, 0.7f, pitch);
	}
}
