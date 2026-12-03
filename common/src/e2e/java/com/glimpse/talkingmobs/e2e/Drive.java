package com.glimpse.talkingmobs.e2e;

import com.glimpse.talkingmobs.TalkingMobs;
import com.glimpse.talkingmobs.util.Trace;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

public final class Drive {
	private static final double Y = 200;
	private static final String WORLD = "e2e";
	private static boolean started;
	private static boolean opening;
	private static final List<String> REPORT = new ArrayList<>();
	private static boolean failed;

	public static void tick(Minecraft client) {
		if (!opening && client.level == null && client.gui.overlay() == null && client.gui.screen() != null) {
			opening = true;
			open(client);
		}
		if (started || client.level == null || client.player == null || client.getSingleplayerServer() == null) {
			return;
		}
		started = true;
		Thread.ofPlatform().daemon().name("talkingmobs-e2e").start(() -> run(client));
	}

	private static void open(Minecraft client) {
		if (client.getLevelSource().levelExists(WORLD)) {
			client.createWorldOpenFlows().openWorld(WORLD, () -> client.setScreenAndShow(new TitleScreen()));
			return;
		}
		LevelSettings settings = new LevelSettings(WORLD, GameType.CREATIVE,
				new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false), true,
				WorldDataConfiguration.DEFAULT);
		client.createWorldOpenFlows().createFreshLevel(WORLD, settings, new WorldOptions(20261203L, false, false),
				WorldPresets::createNormalWorldDimensions, new TitleScreen());
	}

	private static void run(Minecraft client) {
		Path out = client.gameDirectory.toPath().resolve("talkingmobs-e2e.txt");
		try {
			pause(3000);
			note("loader " + System.getProperty("talkingmobs.e2e.loader", "?") + ", minecraft "
					+ net.minecraft.SharedConstants.getCurrentVersion().name());
			note("mod loaded, config at " + Trace.where());
			stage(client);
			converse(client, "villager", "What are you selling today?", "1-villager");
			follows(client, converse(client, "wolf", "Ash, come here and follow me.", "2-wolf"));
		} catch (Throwable err) {
			fail("crashed: " + err);
		} finally {
			note(failed ? "FAIL" : "PASS");
			try {
				Files.write(out, REPORT, StandardCharsets.UTF_8);
			} catch (Exception ignored) {
			}
			client.execute(client::stop);
		}
	}

	private static void stage(Minecraft client) {
		TalkingMobs.config.llmProvider = "lmstudio";
		TalkingMobs.config.llmEndpoint = System.getProperty("talkingmobs.e2e.endpoint", "http://127.0.0.1:1234");
		TalkingMobs.config.llmModel = System.getProperty("talkingmobs.e2e.model", "");
		TalkingMobs.config.trace = true;
		TalkingMobs.config.ambient = false;
		on(client, () -> {
			TalkingMobs.saveConfig();
			client.getTutorial().setStep(TutorialSteps.NONE);
			return null;
		});
		UUID player = on(client, () -> client.player.getUUID());
		server(client, "gamerule send_command_feedback false");
		server(client, "gamemode creative @a");
		server(client, "time set noon");
		server(client, "weather clear");
		server(client, "fill -10 199 -10 10 199 10 minecraft:smooth_stone");
		server(client, "fill -10 200 -10 10 202 10 minecraft:glass hollow");
		server(client, "fill -9 200 -9 9 202 9 minecraft:air");
		server(client, "fill -10 203 -10 10 203 10 minecraft:air");
		server(client, "kill @e[type=!player]");
		server(client, "tp @p 0 " + Y + " 0 0 0");
		pause(1500);
		server(client, "summon minecraft:villager 0 " + Y + " 3 {NoAI:1b,VillagerData:{profession:\"minecraft:farmer\",level:2,type:\"minecraft:plains\"}}");
		server(client, "summon minecraft:wolf -4 " + Y + " 3 {Owner:" + intArray(player) + ",CustomName:\"Ash\"}");
		pause(1500);
	}

	private static String converse(Minecraft client, String type, String words, String shot) throws Exception {
		long before = traceSize();
		for (int attempt = 1; attempt <= 3 && !readTrace().substring((int) before).contains("heard: "); attempt++) {
			server(client, "tp @p 0 " + Y + " 0 facing entity @e[type=minecraft:" + type + ",limit=1,sort=nearest] eyes");
			pause(800);
			on(client, () -> {
				client.player.connection.sendCommand("tmob say " + words);
				return null;
			});
			pause(3000);
		}
		note("sent /tmob say to the " + type);
		String said = await(before, 120_000);
		if (said == null || said.startsWith("failed")) {
			fail(type + " gave no reply: " + said);
			return "";
		}
		note(type + " " + said);
		pause(600);
		shoot(client, shot);
		return said;
	}

	private static void follows(Minecraft client, String said) {
		if (!said.contains("verb=follow")) {
			note("wolf did not choose to follow, so movement was not checked");
			return;
		}
		double start = on(client, () -> distanceTo(client, "wolf"));
		server(client, "tp @p 7 " + Y + " -7");
		pause(6000);
		double end = on(client, () -> distanceTo(client, "wolf"));
		note(String.format("wolf following: %.1f blocks away after the player moved, %.1f before", end, start));
		if (end > 5) {
			fail("wolf agreed to follow but stayed put");
		}
	}

	private static double distanceTo(Minecraft client, String type) {
		double best = Double.MAX_VALUE;
		for (Entity entity : client.level.entitiesForRendering()) {
			if (entity.getType().toString().endsWith(type)) {
				best = Math.min(best, entity.distanceTo(client.player));
			}
		}
		return best;
	}

	private static String await(long from, long millis) throws Exception {
		long until = System.currentTimeMillis() + millis;
		while (System.currentTimeMillis() < until) {
			pause(250);
			String fresh = readTrace().substring((int) Math.min(from, readTrace().length()));
			for (String line : fresh.split("\n")) {
				String body = line.length() > 14 ? line.substring(14) : line;
				if (body.startsWith("said:") || body.startsWith("failed:") || body.startsWith("broke:")) {
					String did = fresh.lines().filter(l -> l.contains("  did ")).map(l -> l.substring(l.indexOf("did "))).findFirst().orElse("did nothing");
					return body + " | " + did;
				}
			}
		}
		return null;
	}

	private static long traceSize() {
		return readTrace().length();
	}

	private static String readTrace() {
		try {
			return Files.exists(Trace.where()) ? Files.readString(Trace.where()) : "";
		} catch (Exception err) {
			return "";
		}
	}

	private static void shoot(Minecraft client, String name) throws Exception {
		Path dir = client.gameDirectory.toPath().resolve("screenshots");
		Files.createDirectories(dir);
		Path file = dir.resolve("e2e-" + name + ".png");
		on(client, () -> {
			Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
				try (image) {
					image.writeToFile(file);
				} catch (Exception err) {
					fail("screenshot failed: " + err);
				}
			});
			return null;
		});
		pause(500);
		note("screenshot " + file);
	}

	private static void server(Minecraft client, String command) {
		IntegratedServer server = client.getSingleplayerServer();
		server.submit(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command)).join();
	}

	private static <T> T on(Minecraft client, Supplier<T> work) {
		return client.submit(work).join();
	}

	private static String intArray(UUID uuid) {
		long most = uuid.getMostSignificantBits();
		long least = uuid.getLeastSignificantBits();
		return "[I;" + (int) (most >> 32) + "," + (int) most + "," + (int) (least >> 32) + "," + (int) least + "]";
	}

	private static void pause(long millis) {
		try {
			Thread.sleep(millis);
		} catch (InterruptedException err) {
			Thread.currentThread().interrupt();
		}
	}

	private static void note(String line) {
		REPORT.add(line);
		TalkingMobs.LOG.info("[e2e] {}", line);
	}

	private static void fail(String line) {
		failed = true;
		note("FAILED: " + line);
	}
}
