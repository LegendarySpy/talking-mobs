package com.glimpse.talkingmobs.render;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;

final class LevelFrame {
	static void render(GameRenderer renderer, DeltaTracker delta) {
		renderer.renderLevel(delta);
	}
}
