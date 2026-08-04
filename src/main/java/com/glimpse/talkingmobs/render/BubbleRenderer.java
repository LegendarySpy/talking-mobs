package com.glimpse.talkingmobs.render;

import com.glimpse.talkingmobs.TalkingMobs;
import com.glimpse.talkingmobs.entity.MemoryStore;
import com.glimpse.talkingmobs.entity.Targeting;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;

import java.util.ArrayList;
import java.util.List;

public class BubbleRenderer {
	private static final int MAX_WIDTH = 180;
	private static final int PADDING = 5;
	private static final int TAIL = 4;
	private static final int TEXT_COLOUR = 0xFFFFFF;
	private static final int BACKGROUND = 0x000000;
	private static final int RIM = 0xFFFFFF;

	public static void register() {
		HudElementRegistry.addLast(
				Identifier.fromNamespaceAndPath(TalkingMobs.MOD_ID, "bubble"),
				BubbleRenderer::draw);
	}

	private static net.minecraft.world.entity.Entity glancedAt;
	private static long glancedAtChecked;

	private static void draw(GuiGraphicsExtractor graphics, DeltaTracker delta) {
		Minecraft client = Minecraft.getInstance();
		if (client.level == null) {
			return;
		}
		Bubble bubble = Bubble.current();
		if (bubble == null) {
			drawAcquaintance(graphics, client, delta);
			return;
		}

		float alpha = bubble.alpha();
		if (alpha <= 0f) {
			return;
		}

		float partialTick = delta.getGameTimeDeltaPartialTick(false);
		Vec3 head = bubble.entity.getPosition(partialTick)
				.add(0, bubble.entity.getBbHeight() + 0.55, 0);

		Camera camera = client.gameRenderer.mainCamera();

		double range = TalkingMobs.config.bubbleRange;
		double distance = camera.position().distanceTo(head);
		if (distance > range) {
			return;
		}
		double fadeFrom = range * 0.75;
		if (distance > fadeFrom) {
			alpha *= (float) ((range - distance) / (range - fadeFrom));
		}
		if (alpha <= 0.02f) {
			return;
		}

		Vec3 toHead = head.subtract(camera.position());
		Vector3fc forward = camera.forwardVector();

		if (toHead.x * forward.x() + toHead.y * forward.y() + toHead.z * forward.z() <= 0) {
			return;
		}

		Vec3 ndc = client.gameRenderer.projectPointToScreen(head);
		int screenWidth = graphics.guiWidth();
		int screenHeight = graphics.guiHeight();
		int centreX = Math.round((float) ((ndc.x + 1) * 0.5 * screenWidth));
		int bottomY = Math.round((float) ((1 - ndc.y) * 0.5 * screenHeight));

		Font font = client.font;
		List<String> lines = layout(bubble, font);
		if (lines.isEmpty()) {
			return;
		}

		int textWidth = font.width(template(bubble));
		for (String line : lines) {
			textWidth = Math.max(textWidth, font.width(line));
		}
		int boxWidth = textWidth + PADDING * 2;
		int boxHeight = lines.size() * font.lineHeight + PADDING * 2;

		int left = centreX - boxWidth / 2;
		int top = bottomY - boxHeight - TAIL;

		left = Math.max(3, Math.min(left, screenWidth - boxWidth - 3));
		top = Math.max(3, Math.min(top, screenHeight - boxHeight - TAIL - 3));
		int right = left + boxWidth;
		int bottom = top + boxHeight;

		// Follows the mob when the box is clamped, but has to stay on the box.
		int tailX = Math.max(left + TAIL + 3, Math.min(centreX, right - TAIL - 3));

		int rimAlpha = (int) (alpha * 0.35f * 255) << 24;
		int backgroundAlpha = (int) (alpha * 0.78f * 255) << 24;
		shape(graphics, left - 1, top - 1, right + 1, bottom + 1, tailX, TAIL + 1,
				rimAlpha | RIM);
		shape(graphics, left, top, right, bottom, tailX, TAIL, backgroundAlpha | BACKGROUND);

		int textAlpha = (int) (alpha * 255) << 24;
		int y = top + PADDING;
		for (String line : lines) {
			int x = left + (boxWidth - font.width(line)) / 2;
			graphics.text(font, line, x, y, textAlpha | TEXT_COLOUR);
			y += font.lineHeight;
		}
	}

	// Drawn twice, once a pixel bigger, to get the rim.
	private static void shape(GuiGraphicsExtractor graphics, int left, int top, int right,
			int bottom, int tailX, int tail, int colour) {
		graphics.fill(left + 3, top, right - 3, top + 1, colour);
		graphics.fill(left + 1, top + 1, right - 1, top + 3, colour);
		graphics.fill(left, top + 3, right, bottom - 3, colour);
		graphics.fill(left + 1, bottom - 3, right - 1, bottom - 1, colour);
		graphics.fill(left + 3, bottom - 1, right - 3, bottom, colour);
		for (int step = 0; step < tail; step++) {
			int half = tail - step;
			graphics.fill(tailX - half, bottom + step, tailX + half, bottom + step + 1, colour);
		}
	}

	private static void drawAcquaintance(GuiGraphicsExtractor graphics, Minecraft client,
			DeltaTracker delta) {
		long now = System.currentTimeMillis();
		if (now - glancedAtChecked > 200) {
			glancedAtChecked = now;
			glancedAt = Targeting.lookingAt(client, TalkingMobs.config.targetRange);
		}
		net.minecraft.world.entity.Entity looked = glancedAt;
		if (looked == null || !looked.isAlive() || !TalkingMobs.memory.knows(looked.getUUID())) {
			return;
		}

		String name = looked.hasCustomName() && looked.getCustomName() != null
				? looked.getCustomName().getString()
				: MemoryStore.seedName(looked.getUUID());

		float partialTick = delta.getGameTimeDeltaPartialTick(false);
		Vec3 head = looked.getPosition(partialTick).add(0, looked.getBbHeight() + 0.45, 0);
		Camera camera = client.gameRenderer.mainCamera();
		Vec3 toHead = head.subtract(camera.position());
		Vector3fc forward = camera.forwardVector();
		if (toHead.x * forward.x() + toHead.y * forward.y() + toHead.z * forward.z() <= 0) {
			return;
		}

		Vec3 ndc = client.gameRenderer.projectPointToScreen(head);
		Font font = client.font;
		int x = Math.round((float) ((ndc.x + 1) * 0.5 * graphics.guiWidth())) - font.width(name) / 2;
		int y = Math.round((float) ((1 - ndc.y) * 0.5 * graphics.guiHeight())) - font.lineHeight;
		graphics.text(font, name, x, y, 0x88FFFFFF);
	}

	private static List<String> layout(Bubble bubble, Font font) {
		return switch (bubble.state) {
			case LISTENING -> List.of("listening" + ellipsis());
			case THINKING -> List.of(ellipsis());
			case SPEAKING -> wrap(bubble.text, font);
		};
	}

	private static String template(Bubble bubble) {
		return switch (bubble.state) {
			case LISTENING -> "listening...";
			case THINKING -> "...";
			case SPEAKING -> "";
		};
	}

	private static String ellipsis() {
		int dots = (int) ((System.currentTimeMillis() / 400) % 3) + 1;
		return ".".repeat(dots);
	}

	private static List<String> wrap(String text, Font font) {
		List<String> lines = new ArrayList<>();
		if (text == null || text.isBlank()) {
			return lines;
		}
		StringBuilder line = new StringBuilder();
		for (String word : text.split(" ")) {
			String candidate = line.isEmpty() ? word : line + " " + word;
			if (font.width(candidate) > MAX_WIDTH && !line.isEmpty()) {
				lines.add(line.toString());
				line = new StringBuilder(word);
			} else {
				line = new StringBuilder(candidate);
			}
		}
		if (!line.isEmpty()) {
			lines.add(line.toString());
		}
		return lines;
	}
}
