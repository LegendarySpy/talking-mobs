package com.glimpse.talkingmobs;

import com.glimpse.talkingmobs.audio.MicRecorder;
import com.glimpse.talkingmobs.command.Commands;
import com.glimpse.talkingmobs.config.Settings;
import com.glimpse.talkingmobs.entity.ContextCollector;
import com.glimpse.talkingmobs.entity.EntityContext;
import com.glimpse.talkingmobs.entity.EventLog;
import com.glimpse.talkingmobs.entity.GossipStore;
import com.glimpse.talkingmobs.entity.MemoryStore;
import com.glimpse.talkingmobs.entity.MobActions;
import com.glimpse.talkingmobs.entity.PlaceStore;
import com.glimpse.talkingmobs.entity.Targeting;
import com.glimpse.talkingmobs.llm.AgentLoop;
import com.glimpse.talkingmobs.llm.Dialogue;
import com.glimpse.talkingmobs.llm.LlmClient;
import com.glimpse.talkingmobs.llm.PromptBuilder;
import com.glimpse.talkingmobs.llm.TokenLedger;
import com.glimpse.talkingmobs.net.GlimpseCli;
import com.glimpse.talkingmobs.net.Http;
import com.glimpse.talkingmobs.net.SpeechClient;
import com.glimpse.talkingmobs.render.Bubble;
import com.glimpse.talkingmobs.render.BubbleRenderer;
import com.glimpse.talkingmobs.render.PovCamera;
import com.glimpse.talkingmobs.render.Voice;
import com.glimpse.talkingmobs.ui.SettingsScreen;
import com.glimpse.talkingmobs.util.Trace;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.trading.Merchant;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

public class TalkingMobs implements ClientModInitializer {
	public static final String MOD_ID = "talkingmobs";
	public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

	private static final long AMBIENT_REPEAT_MILLIS = 300_000;
	private static final double AMBIENT_RANGE = 5.0;
	private static final int MAIN_THREAD_TIMEOUT_SECONDS = 2;
	private static final int CAPTURE_TIMEOUT_SECONDS = 3;
	private static final long STUCK_MILLIS = 180_000;

	public static Settings config;
	public static MemoryStore memory;
	public static TokenLedger ledger;
	public static GossipStore gossip;
	public static PlaceStore places;

	private static Path configFile;
	private static long configStamp;
	private static KeyMapping talkKey;
	private static KeyMapping settingsKey;
	private static boolean settingsWanted;

	private static final MicRecorder RECORDER = new MicRecorder();
	private static volatile boolean busy;
	private static volatile long busySince;
	private static boolean keyHeld;
	private static boolean recording;
	private static int ticks;
	private static long lastAmbient;
	private static final Map<UUID, Long> AMBIENT_SEEN = new HashMap<>();
	private static Entity target;

	private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(runnable -> {
		Thread thread = new Thread(runnable, "talkingmobs-worker");
		thread.setDaemon(true);
		return thread;
	});

	@Override
	public void onInitializeClient() {
		Path configDir = FabricLoader.getInstance().getConfigDir();
		Path state = configDir.resolve(MOD_ID);
		adoptEarlierFiles(configDir, state);
		configFile = state.resolve("settings.json");
		config = Settings.load(configFile);
		configStamp = stampOf(configFile);
		memory = MemoryStore.load(state.resolve("memory.json"));
		ledger = TokenLedger.load(state.resolve("tokens.json"));
		gossip = GossipStore.load(state.resolve("gossip.json"));
		places = PlaceStore.load(state.resolve("places.json"));
		Trace.to(state.resolve("trace.log"));
		Trace.enabled(config.trace);

		talkKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.talkingmobs.talk",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_V,
				KeyMapping.Category.GAMEPLAY));

		settingsKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.talkingmobs.settings",
				InputConstants.Type.KEYSYM,
				InputConstants.UNKNOWN.getValue(),
				KeyMapping.Category.MISC));

		Commands.register();
		BubbleRenderer.register();
		ClientTickEvents.END_CLIENT_TICK.register(TalkingMobs::tick);
		resolveSpeechModel();

		LOG.info("Talking Mobs ready");
	}

	private static void adoptEarlierFiles(Path configDir, Path state) {
		Map<String, String> renamed = Map.of(
				"parley.json", "settings.json",
				"parley-memory.json", "memory.json",
				"parley-tokens.json", "tokens.json",
				"parley-gossip.json", "gossip.json",
				"parley-places.json", "places.json");
		for (Map.Entry<String, String> entry : renamed.entrySet()) {
			Path from = configDir.resolve(entry.getKey());
			Path to = state.resolve(entry.getValue());
			try {
				if (Files.exists(from) && !Files.exists(to)) {
					Files.createDirectories(state);
					Files.move(from, to);
					LOG.info("Talking Mobs adopted {} as {}", entry.getKey(), entry.getValue());
				}
			} catch (Exception err) {
				LOG.warn("Talking Mobs could not adopt {}", entry.getKey(), err);
			}
		}
	}

	private static final ExecutorService CHORES = Executors.newFixedThreadPool(3, runnable -> {
		Thread thread = new Thread(runnable, "talkingmobs-chores");
		thread.setDaemon(true);
		return thread;
	});

	private static void claim() {
		busy = true;
		busySince = System.currentTimeMillis();
	}

	public static void off(Runnable work) {
		WORKER.submit(work);
	}

	public static void chore(Runnable work) {
		CHORES.submit(work);
	}

	public static void onClient(Runnable work) {
		Minecraft.getInstance().execute(work);
	}

	public static void openSettings() {
		settingsWanted = true;
	}

	private static void resolveSpeechModel() {
		if (!config.isGlimpse() || !config.speechModel.isBlank()) {
			return;
		}
		off(() -> {
			String model = GlimpseCli.defaultModel();
			if (model != null) {
				config.speechModel = model;
				saveConfig();
				LOG.info("Talking Mobs using Glimpse speech model {}", model);
			}
		});
	}

	public static void saveConfig() {
		config.save(configFile);
		Trace.enabled(config.trace);
		configStamp = stampOf(configFile);
	}

	private static void reloadConfigIfChanged() {
		long stamp = stampOf(configFile);
		if (stamp != configStamp) {
			configStamp = stamp;
			config = Settings.load(configFile);
			Trace.enabled(config.trace);
			LOG.info("Talking Mobs reloaded its settings from disk");
		}
	}

	private static long stampOf(Path file) {
		try {
			return Files.exists(file) ? Files.getLastModifiedTime(file).toMillis() : 0L;
		} catch (Exception err) {
			return 0L;
		}
	}

	private static void tick(Minecraft client) {
		if (client.player == null || client.level == null) {
			return;
		}
		ticks++;
		if (busy && !recording && System.currentTimeMillis() - busySince > STUCK_MILLIS) {
			LOG.warn("Talking Mobs gave up waiting on a reply after {} ms",
					System.currentTimeMillis() - busySince);
			busy = false;
			Bubble.clear();
		}
		// Often enough to keep beating a villager's brain to the walk target.
		if (ticks % 2 == 0) {
			MobActions.tick(client);
		}
		if (config.events && ticks % 4 == 0) {
			EventLog.tick(client);
		}
		if (ticks % 1200 == 0) {
			EventLog.forgetDistant(client);
		}
		if (config.ambient && ticks % 40 == 0) {
			ambientTick(client);
		}

		if (settingsKey.consumeClick()) {
			settingsWanted = true;
		}
		if (settingsWanted) {
			settingsWanted = false;
			client.setScreenAndShow(new SettingsScreen());
			return;
		}

		boolean down = talkKey.isDown();
		if (down == keyHeld) {
			return;
		}
		keyHeld = down;
		if (down) {
			beginTalking(client);
		} else {
			endTalking(client);
		}
	}

	private static void beginTalking(Minecraft client) {
		reloadConfigIfChanged();
		if (busy) {
			tell(client, Component.literal("Still waiting on a reply.").withStyle(ChatFormatting.GRAY));
			return;
		}
		Entity looking = Targeting.lookingAt(client, config.targetRange);
		if (looking == null) {
			tell(client, Component.literal("Nothing close enough to talk to.")
					.withStyle(ChatFormatting.GRAY));
			return;
		}
		try {
			RECORDER.start();
			target = looking;
			recording = true;
			claim();
			if (config.showsBubble()) {
				Bubble.listening(looking);
			}
		} catch (Exception err) {
			recording = false;
			busy = false;
			target = null;
			tell(client, Component.literal("No microphone available: " + err.getMessage())
					.withStyle(ChatFormatting.RED));
		}
	}

	private static void endTalking(Minecraft client) {
		if (!recording) {
			return;
		}
		recording = false;
		Entity speaking = target;
		target = null;
		Path wav;
		try {
			wav = RECORDER.stop();
		} catch (Exception err) {
			busy = false;
			Bubble.clear();
			tell(client, Component.literal("Could not save the recording: " + err.getMessage())
					.withStyle(ChatFormatting.RED));
			return;
		}
		if (wav == null || speaking == null) {
			busy = false;
			Bubble.clear();
			deleteQuietly(wav);
			return;
		}
		Bubble.thinking();
		Opening opening;
		try {
			opening = prepare(client, speaking);
		} catch (Exception err) {
			busy = false;
			Bubble.clear();
			LOG.error("Talking Mobs could not read the creature", err);
			deleteQuietly(wav);
			return;
		}

		off(() -> {
			String heard;
			try {
				heard = SpeechClient.transcribe(config, wav);
			} catch (Throwable err) {
				abandon(client, spoken(err), ChatFormatting.RED);
				return;
			} finally {
				deleteQuietly(wav);
			}
			if (heard.isBlank()) {
				abandon(client, "Didn't catch that.", ChatFormatting.GRAY);
				return;
			}
			if (config.showsChat()) {
				client.execute(() -> tell(client, Component.literal("You: " + heard)
						.withStyle(ChatFormatting.GRAY)));
			}
			respond(client, opening, heard, false);
		});
	}

	private static String spoken(Throwable err) {
		if (err instanceof SpeechClient.SpeechException || err instanceof Http.NoEndpoint) {
			return err.getMessage();
		}
		LOG.error("Talking Mobs could not transcribe", err);
		return "Could not transcribe that: " + err;
	}

	public static boolean sayTo(String words) {
		Minecraft client = Minecraft.getInstance();
		if (words.isBlank() || client.player == null || busy || keyHeld) {
			return false;
		}
		reloadConfigIfChanged();
		Entity speaking = Targeting.lookingAt(client, config.targetRange);
		if (speaking == null) {
			return false;
		}
		Opening opening = prepare(client, speaking);
		if (config.showsBubble()) {
			Bubble.listening(speaking);
			Bubble.thinking();
		}
		claim();
		off(() -> respond(client, opening, words, false));
		return true;
	}

	private record Opening(Entity entity, EntityContext context, String displayName,
			boolean canAct, boolean canTrade) {
	}

	private static Opening prepare(Minecraft client, Entity speaking) {
		EntityContext context = ContextCollector.collect(client, speaking);
		if (context.facts.containsKey("grievance")) {
			memory.noteGrievance(context.uuid);
		}
		if (config.relationships) {
			memory.applyRelationship(context);
		}
		if (config.events) {
			EventLog.describe(context);
		}
		if (config.gossip) {
			gossip.describe(context, speaking.getX(), speaking.getY(), speaking.getZ());
		}
		context.put("what you are doing", MobActions.describeActivity(client, speaking));
		return new Opening(speaking, context, context.displayName(),
				config.actions && MobActions.available(client), speaking instanceof Merchant);
	}

	private static void respond(Minecraft client, Opening opening, String heard, boolean unprompted) {
		Entity speaking = opening.entity();
		EntityContext context = opening.context();
		try {
			boolean canSense = config.agentSteps > 1;
			PromptBuilder.Abilities can = new PromptBuilder.Abilities(config.vision && canSense,
					canSense, opening.canAct(), opening.canTrade());
			String prompt = PromptBuilder.system(context, can, places.names());
			long began = System.currentTimeMillis();
			Trace.say("");
			Trace.say((unprompted ? "unprompted " : "") + context.typeName + " \""
					+ opening.displayName() + "\" can act=" + opening.canAct()
					+ " trade=" + opening.canTrade() + " steps=" + config.agentSteps);
			Trace.say("heard", heard);
			Trace.say("doing", context.facts.get("what you are doing"));
			var conversation = LlmClient.messages(prompt, memory.history(context.uuid), heard, null);

			AgentLoop.Outcome outcome = AgentLoop.run(config, conversation,
					senses(client, speaking, context),
					partial -> {
						if (config.showsBubble()) {
							Bubble.stream(Dialogue.clip(Dialogue.streaming(partial), config.replySentences));
						}
					});

			ledger.record(worldId(client), outcome.promptTokens(), outcome.completionTokens());
			Trace.say("spoke after " + (System.currentTimeMillis() - began) + " ms, "
					+ outcome.promptTokens() + " in / " + outcome.completionTokens() + " out");
			Trace.say("said", outcome.speech());
			String reply = outcome.speech();

			if (!reply.isBlank()) {
				memory.record(context.uuid, heard, reply, config.memoryTurns);
			}
			if (!unprompted && config.gossip && config.overhear) {
				gossip.overheard(context.uuid, context.typeName, heard,
						speaking.getX(), speaking.getY(), speaking.getZ());
			}
			client.execute(() -> deliver(client, opening, reply));
		} catch (SpeechClient.SpeechException | LlmClient.LlmException err) {
			Trace.say("failed", err.getMessage());
			client.execute(() -> {
				Bubble.clear();
				if (!unprompted) {
					tell(client, Component.literal(err.getMessage()).withStyle(ChatFormatting.RED));
				}
			});
		} catch (Exception err) {
			Trace.say("broke", String.valueOf(err));
			LOG.error("Talking Mobs failed", err);
			client.execute(Bubble::clear);
		} finally {
			busy = false;
		}
	}

	private static AgentLoop.ToolBox senses(Minecraft client, Entity speaking, EntityContext context) {
		return new AgentLoop.ToolBox() {
			@Override
			public String see() {
				return config.vision ? capturePov(client, speaking) : null;
			}

			@Override
			public String scan() {
				return onMainThread(client,
						() -> ContextCollector.describeNeighbours(client, speaking), "");
			}

			@Override
			public String recall(String topic) {
				return memory.recall(context.uuid, topic);
			}

			@Override
			public String listen() {
				return gossip.recent(context.uuid,
						speaking.getX(), speaking.getY(), speaking.getZ());
			}

			@Override
			public String inspect(String who) {
				return onMainThread(client,
						() -> ContextCollector.describeOne(client, speaking, who),
						"you cannot make them out");
			}

			@Override
			public String wares() {
				return MobActions.describeWares(client, speaking);
			}

			@Override
			public String places() {
				return TalkingMobs.places.describe(speaking.getX(), speaking.getZ());
			}

			@Override
			public String act(List<Dialogue.Act> actions) {
				return MobActions.perform(client, speaking, actions);
			}
		};
	}

	private static void deliver(Minecraft client, Opening opening, String reply) {
		// Any reply restarts the clock, or a mob greets you the second you stop talking.
		long spokeAt = System.currentTimeMillis();
		lastAmbient = spokeAt;
		AMBIENT_SEEN.put(opening.entity().getUUID(), spokeAt);

		String spoken = Dialogue.clip(
				Dialogue.withoutSelfName(reply, opening.displayName()), config.replySentences);
		if (spoken.isBlank()) {
			Bubble.clear();
			return;
		}
		Voice.speak(client, opening.entity());
		if (config.showsBubble()) {
			Bubble.speaking(spoken, config.bubbleSeconds);
		} else {
			Bubble.clear();
		}
		if (config.showsChat()) {
			tell(client, Component.literal("<" + opening.displayName() + "> ")
					.withStyle(ChatFormatting.YELLOW)
					.append(Component.literal(spoken).withStyle(ChatFormatting.WHITE)));
		}
	}


	private static void abandon(Minecraft client, String message, ChatFormatting style) {
		client.execute(() -> {
			Bubble.clear();
			tell(client, Component.literal(message).withStyle(style));
		});
		busy = false;
	}

	private static void deleteQuietly(Path file) {
		try {
			Files.deleteIfExists(file);
		} catch (Exception ignored) {
			return;
		}
	}

	private static void ambientTick(Minecraft client) {
		if (busy || keyHeld || client.player == null || client.level == null) {
			return;
		}
		long now = System.currentTimeMillis();
		if (now - lastAmbient < config.ambientCooldown * 1000) {
			return;
		}

		Entity best = null;
		double nearest = AMBIENT_RANGE;
		for (Entity candidate : client.level.entitiesForRendering()) {
			if (candidate == client.player || !(candidate instanceof LivingEntity)
					|| !candidate.isAlive()) {
				continue;
			}
			double distance = candidate.distanceTo(client.player);
			if (distance > nearest || !memory.knows(candidate.getUUID())) {
				continue;
			}
			Long seen = AMBIENT_SEEN.get(candidate.getUUID());
			if (seen != null && now - seen < AMBIENT_REPEAT_MILLIS) {
				continue;
			}
			best = candidate;
			nearest = distance;
		}
		if (best == null) {
			return;
		}

		lastAmbient = now;
		AMBIENT_SEEN.put(best.getUUID(), now);

		Opening opening = prepare(client, best);
		claim();
		if (config.showsBubble()) {
			Bubble.listening(best);
			Bubble.thinking();
		}
		off(() -> respond(client, opening, "(you notice them come near)", true));
	}

	public static String worldId(Minecraft client) {
		if (client.hasSingleplayerServer() && client.getSingleplayerServer() != null) {
			return client.getSingleplayerServer().getWorldData().getLevelName();
		}
		return client.getCurrentServer() != null ? client.getCurrentServer().ip : "unknown";
	}

	private static <T> T onMainThread(Minecraft client, Supplier<T> work, T fallback) {
		CompletableFuture<T> result = new CompletableFuture<>();
		client.execute(() -> {
			try {
				result.complete(work.get());
			} catch (Throwable err) {
				result.completeExceptionally(err);
			}
		});
		try {
			return result.get(MAIN_THREAD_TIMEOUT_SECONDS, TimeUnit.SECONDS);
		} catch (Exception err) {
			return fallback;
		}
	}

	private static String capturePov(Minecraft client, Entity entity) {
		CompletableFuture<String> result = new CompletableFuture<>();
		client.execute(() -> PovCamera.capture(client, entity)
				.whenComplete((image, err) -> {
					if (err != null) {
						result.completeExceptionally(err);
					} else {
						result.complete(image);
					}
				}));
		try {
			return result.get(CAPTURE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
		} catch (Exception err) {
			LOG.warn("Talking Mobs could not capture the entity's view", err);
			return null;
		}
	}

	private static void tell(Minecraft client, Component message) {
		if (client.player != null) {
			client.player.sendSystemMessage(message);
		}
	}
}
