package com.glimpse.talkingmobs.entity;

import com.glimpse.talkingmobs.TalkingMobs;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class EventLog {
	private static final long REMEMBER_MILLIS = 180_000;
	private static final int MAX_EVENTS = 4;
	private static final double WATCH_RANGE = 32.0;

	private record Event(String text, long at) {
	}

	private static final Map<UUID, Deque<Event>> EVENTS = new HashMap<>();
	private static final Map<UUID, Float> LAST_HEALTH = new HashMap<>();

	public static void tick(Minecraft client) {
		if (client.level == null || client.player == null) {
			return;
		}
		for (Entity entity : client.level.entitiesForRendering()) {
			if (!(entity instanceof LivingEntity living) || entity == client.player) {
				continue;
			}
			if (entity.distanceTo(client.player) > WATCH_RANGE) {
				continue;
			}
			UUID uuid = entity.getUUID();
			float health = living.getHealth();
			Float previous = LAST_HEALTH.put(uuid, health);
			if (previous == null) {
				continue;
			}
			if (health < previous - 0.01f) {
				String cause = hurtCause(living, client);
				record(uuid, cause);
				if (cause.startsWith("this player struck")) {
					spread(living, "was struck by this player");
				}
			} else if (health > previous + 0.5f) {
				record(uuid, "you were fed or healed just now");
				spread(living, "was fed by this player");
			}
		}
	}

	private static String hurtCause(LivingEntity living, Minecraft client) {
		LivingEntity attacker = living.getLastHurtByMob();
		if (attacker == client.player) {
			return "this player struck you just now";
		}
		if (attacker != null) {
			return "you were attacked by a " + attacker.getType().getDescription().getString();
		}
		if (living.isOnFire()) {
			return "you were burning";
		}
		return "you were hurt, you are not sure by what";
	}

	private static void spread(LivingEntity living, String what) {
		if (!TalkingMobs.config.gossip) {
			return;
		}
		String who = "a " + living.getType().getDescription().getString();
		TalkingMobs.gossip.record(living.getUUID(),
				who + " " + what, living.getX(), living.getY(), living.getZ());
	}

	private static void record(UUID uuid, String text) {
		Deque<Event> events = EVENTS.computeIfAbsent(uuid, key -> new ArrayDeque<>());
		Event latest = events.peekLast();

		if (latest != null && latest.text().equals(text)
				&& System.currentTimeMillis() - latest.at() < 3_000) {
			return;
		}
		events.addLast(new Event(text, System.currentTimeMillis()));
		while (events.size() > MAX_EVENTS) {
			events.removeFirst();
		}
	}

	public static void describe(EntityContext context) {
		Deque<Event> events = EVENTS.get(context.uuid);
		if (events == null || events.isEmpty()) {
			return;
		}
		long cutoff = System.currentTimeMillis() - REMEMBER_MILLIS;
		StringBuilder recent = new StringBuilder();
		for (Event event : events) {
			if (event.at() < cutoff) {
				continue;
			}
			if (!recent.isEmpty()) {
				recent.append("; ");
			}
			recent.append(event.text());
		}
		if (!recent.isEmpty()) {
			context.put("what just happened to you", recent.toString());
		}
	}

	public static void forgetDistant(Minecraft client) {
		if (client.level == null) {
			return;
		}
		long cutoff = System.currentTimeMillis() - REMEMBER_MILLIS;
		EVENTS.values().forEach(events -> events.removeIf(event -> event.at() < cutoff));
		EVENTS.entrySet().removeIf(entry -> entry.getValue().isEmpty());
		if (LAST_HEALTH.size() > 512) {
			LAST_HEALTH.clear();
		}
	}
}
