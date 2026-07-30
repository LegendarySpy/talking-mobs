package com.glimpse.talkingmobs.render;

import net.minecraft.world.entity.Entity;

public class Bubble {
	public enum State {
		LISTENING,
		THINKING,
		SPEAKING
	}

	private static volatile Bubble active;

	public final Entity entity;
	public volatile State state;
	public volatile String text;
	private volatile long expiresAt;

	private Bubble(Entity entity, State state, String text) {
		this.entity = entity;
		this.state = state;
		this.text = text;
	}

	public static Bubble current() {
		Bubble bubble = active;
		if (bubble != null && bubble.isGone()) {
			active = null;
			return null;
		}
		return bubble;
	}

	public static void listening(Entity entity) {
		active = new Bubble(entity, State.LISTENING, "");
	}

	public static void thinking() {
		Bubble bubble = active;
		if (bubble != null) {
			bubble.state = State.THINKING;
		}
	}

	public static void stream(String partial) {
		Bubble bubble = active;
		if (bubble == null) {
			return;
		}
		bubble.state = State.SPEAKING;
		bubble.text = partial;
		bubble.expiresAt = 0;
	}

	public static void speaking(String text, double seconds) {
		Bubble bubble = active;
		if (bubble == null) {
			return;
		}
		bubble.state = State.SPEAKING;
		bubble.text = text;

		double hold = seconds + Math.min(text.length() / 20.0, 6.0);
		bubble.expiresAt = System.currentTimeMillis() + (long) (hold * 1000);
	}

	public static void clear() {
		active = null;
	}

	public float alpha() {
		if (expiresAt == 0) {
			return 1f;
		}
		long remaining = expiresAt - System.currentTimeMillis();
		if (remaining <= 0) {
			return 0f;
		}
		return remaining < 1000 ? remaining / 1000f : 1f;
	}

	private boolean isGone() {
		if (!entity.isAlive()) {
			return true;
		}
		return expiresAt != 0 && System.currentTimeMillis() > expiresAt;
	}
}
