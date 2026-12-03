package com.glimpse.talkingmobs.render;

import com.glimpse.talkingmobs.TalkingMobs;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.Entity;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.concurrent.CompletableFuture;

public class PovCamera {
	private static final int[] DOWNSCALES = {8, 6, 4, 3, 2, 1};

	private static int sendWidth() {
		return Math.max(256, TalkingMobs.config.visionWidth);
	}

	private static int sendHeight() {
		return Math.round(sendWidth() * 9f / 16f);
	}

	public static CompletableFuture<String> capture(Minecraft client, Entity entity) {
		CompletableFuture<String> result = new CompletableFuture<>();
		Entity previous = client.getCameraEntity();

		try {
			// One frame by hand. The finally must put the camera back or the player
			// is left looking out of a chicken.
			client.setCameraEntity(entity);

			GameRenderer renderer = client.gameRenderer;
			DeltaTracker delta = client.getDeltaTracker();
			renderer.update(delta);
			renderer.extract(delta, true);
			LevelFrame.render(renderer, delta);

			RenderTarget target = renderer.mainRenderTarget();
			int downscale = chooseDownscale(target.width, target.height);

			Screenshot.takeScreenshot(target, downscale, image -> {
				Path png = null;
				try (image; NativeImage small = new NativeImage(sendWidth(), sendHeight(), false)) {
					image.resizeSubRectTo(0, 0, image.getWidth(), image.getHeight(), small);
					png = Files.createTempFile("talkingmobs-pov-", ".png");
					small.writeToFile(png);
					result.complete(Base64.getEncoder().encodeToString(Files.readAllBytes(png)));
				} catch (Exception err) {
					result.completeExceptionally(err);
				} finally {
					if (png != null) {
						try {
							Files.deleteIfExists(png);
						} catch (Exception ignored) {
						}
					}
				}
			});
		} catch (Throwable err) {
			result.completeExceptionally(err);
		} finally {
			client.setCameraEntity(previous == null ? client.player : previous);
			try {
				DeltaTracker delta = client.getDeltaTracker();
				client.gameRenderer.update(delta);
				client.gameRenderer.extract(delta, true);
			} catch (Throwable err) {
				TalkingMobs.LOG.warn("Talking Mobs could not restore the camera cleanly", err);
			}
		}
		return result;
	}

	private static int chooseDownscale(int width, int height) {
		for (int candidate : DOWNSCALES) {
			if (width % candidate == 0 && height % candidate == 0
					&& width / candidate >= sendWidth()) {
				return candidate;
			}
		}
		return 1;
	}
}
