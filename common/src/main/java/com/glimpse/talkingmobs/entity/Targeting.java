package com.glimpse.talkingmobs.entity;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

public class Targeting {
	private static final double MIN_ALIGNMENT = 0.65;

	public static Entity lookingAt(Minecraft client, double range) {
		LocalPlayer player = client.player;
		if (player == null || client.level == null) {
			return null;
		}

		Vec3 eye = player.getEyePosition();
		Vec3 look = player.getViewVector(1.0f);

		Entity best = null;
		double bestScore = Double.MAX_VALUE;

		for (Entity candidate : client.level.entitiesForRendering()) {
			if (candidate == player || !(candidate instanceof LivingEntity) || !candidate.isAlive()) {
				continue;
			}
			Vec3 toCentre = candidate.position()
					.add(0, candidate.getBbHeight() / 2.0, 0)
					.subtract(eye);
			double distance = toCentre.length();
			if (distance > range || distance < 0.01) {
				continue;
			}
			double alignment = toCentre.normalize().dot(look);
			if (alignment < MIN_ALIGNMENT) {
				continue;
			}

			double score = distance * (2.0 - alignment);
			if (score < bestScore) {
				bestScore = score;
				best = candidate;
			}
		}
		return best;
	}
}
