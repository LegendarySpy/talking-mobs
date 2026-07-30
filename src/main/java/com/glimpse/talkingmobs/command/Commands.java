package com.glimpse.talkingmobs.command;

import com.glimpse.talkingmobs.TalkingMobs;
import com.glimpse.talkingmobs.config.Settings;
import com.glimpse.talkingmobs.entity.Targeting;
import com.glimpse.talkingmobs.llm.TokenLedger;
import com.glimpse.talkingmobs.net.Diagnostics;
import com.glimpse.talkingmobs.net.GlimpseCli;
import com.glimpse.talkingmobs.net.Http;
import com.glimpse.talkingmobs.net.ModelCatalog;
import com.glimpse.talkingmobs.net.Providers;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

public class Commands {
	private static final String ROOT = "talkingmobs";
	private static final String ALIAS = "tm";

	private static final List<String> OUTPUTS = List.of("bubble", "chat", "both");
	private static final List<String> EFFORTS = List.of("none", "low", "medium", "high", "default");
	private static final List<String> FEATURES = List.of("actions", "events", "surroundings",
			"relationships", "gossip", "overhear", "ambient", "vision");

	public static void register() {
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> build(dispatcher));
	}

	private static void build(CommandDispatcher<FabricClientCommandSource> dispatcher) {
		LiteralArgumentBuilder<FabricClientCommandSource> root = ClientCommands.literal(ROOT)
				.executes(Commands::status);

		root.then(ClientCommands.literal("use")
				.then(ClientCommands.argument("provider", StringArgumentType.word())
						.suggests(from(Providers.chatIds(), Providers.speechIds()))
						.executes(context -> use(context,
								StringArgumentType.getString(context, "provider")))));

		root.then(ClientCommands.literal("test").executes(Commands::test));

		root.then(ClientCommands.literal("models")
				.executes(context -> listModels(context, "chat"))
				.then(ClientCommands.argument("kind", StringArgumentType.word())
						.suggests(from(List.of("chat", "speech")))
						.executes(context -> listModels(context,
								StringArgumentType.getString(context, "kind")))));

		root.then(ClientCommands.literal("say")
				.then(ClientCommands.argument("words", StringArgumentType.greedyString())
						.executes(context -> say(context,
								StringArgumentType.getString(context, "words")))));

		root.then(speechBranch());
		root.then(llmBranch());
		root.then(setBranch());

		root.then(ClientCommands.literal("feature")
				.then(ClientCommands.argument("name", StringArgumentType.word())
						.suggests(from(FEATURES))
						.then(ClientCommands.argument("enabled", BoolArgumentType.bool())
								.executes(context -> {
									String name = StringArgumentType.getString(context, "name");
									boolean on = BoolArgumentType.getBool(context, "enabled");
									if (!setFeature(name, on)) {
										return error(context, "Unknown feature. One of: "
												+ String.join(", ", FEATURES));
									}
									return saved(context, name, on ? "on" : "off");
								}))));

		root.then(ClientCommands.literal("stats").executes(Commands::stats));

		root.then(ClientCommands.literal("forget")
				.executes(Commands::forgetTarget)
				.then(ClientCommands.literal("all").executes(context -> {
					TalkingMobs.memory.forgetAll();
					TalkingMobs.gossip.clear();
					TalkingMobs.places.clear();
					return feedback(context, "Everyone has forgotten you, and the talk has died down.");
				})));

		LiteralCommandNode<FabricClientCommandSource> node = dispatcher.register(root);
		dispatcher.register(ClientCommands.literal(ALIAS).redirect(node)
				.executes(Commands::status));
	}

	private static int use(CommandContext<FabricClientCommandSource> context, String id) {
		Providers.Provider provider = Providers.byId(id);
		if (provider == null) {
			return error(context, "Unknown provider. One of: "
					+ String.join(", ", Providers.chatIds()) + ", glimpse");
		}
		Settings settings = settings();
		List<String> serving = new ArrayList<>();

		if (provider.chat()) {
			if (!provider.endpoint().isBlank() && !provider.endpoint().equals(settings.llmEndpoint)) {
				settings.llmApiKey = "";
			}
			settings.llmProvider = provider.id();
			if (!provider.endpoint().isBlank()) {
				settings.llmEndpoint = provider.endpoint();
			}
			serving.add("replies");
		}
		if (provider.speech()) {
			if (!provider.endpoint().isBlank()
					&& !provider.endpoint().equals(settings.speechEndpoint)) {
				settings.speechApiKey = "";
			}
			settings.speechProvider = provider.id();
			if (!provider.endpoint().isBlank()) {
				settings.speechEndpoint = provider.endpoint();
			}
			if (!provider.speechModel().isBlank()) {
				settings.speechModel = provider.speechModel();
			}
			serving.add("listening");
		}
		TalkingMobs.saveConfig();
		ModelCatalog.invalidate();

		feedback(context, provider.label() + " will handle " + String.join(" and ", serving) + ".");

		String key = provider.chat() ? settings.llmKey() : settings.speechKey();
		if (provider.needsKey() && key.isEmpty()) {
			warn(context, "It needs a key. Either set " + provider.keyEnv()
					+ " in your environment, or run: /" + ALIAS + " "
					+ (provider.chat() ? "llm" : "speech") + " key <key>");
			return 1;
		}
		feedback(context, "Checking it over...");
		return test(context);
	}

	private static int listModels(CommandContext<FabricClientCommandSource> context, String kind) {
		boolean speech = kind.startsWith("s");
		Settings settings = settings();
		String endpoint = speech ? settings.speechEndpoint : settings.llmEndpoint;
		String key = speech ? settings.speechKey() : settings.llmKey();
		String chosen = speech ? settings.speechModel : settings.llmModel;

		offThread(context, () -> {
			List<Component> lines = new ArrayList<>();
			List<String> models = speech && settings.isGlimpse()
					? GlimpseCli.models()
					: speech
							? ModelCatalog.speechModels(endpoint, key)
							: ModelCatalog.chatModels(endpoint, key);
			if (models.isEmpty()) {
				lines.add(Component.literal("Nothing listed at " + Http.base(endpoint)
						+ ". Run /" + ALIAS + " test to find out why.")
						.withStyle(ChatFormatting.YELLOW));
				return lines;
			}
			lines.add(Component.literal(models.size() + " " + (speech ? "speech" : "chat")
					+ " models available:").withStyle(ChatFormatting.GRAY));
			for (String model : models) {
				boolean current = model.equals(chosen);
				lines.add(Component.literal((current ? "  * " : "    ") + model)
						.withStyle(current ? ChatFormatting.GREEN : ChatFormatting.WHITE));
			}
			return lines;
		});
		return 1;
	}

	private static int test(CommandContext<FabricClientCommandSource> context) {
		Settings settings = settings();
		offThread(context, () -> {
			List<Component> lines = new ArrayList<>();
			for (Diagnostics.Check check : Diagnostics.run(settings)) {
				ChatFormatting colour = switch (check.result()) {
					case PASS -> ChatFormatting.GREEN;
					case WARN -> ChatFormatting.YELLOW;
					case FAIL -> ChatFormatting.RED;
				};
				String tag = switch (check.result()) {
					case PASS -> "[ok]  ";
					case WARN -> "[warn]";
					case FAIL -> "[fail]";
				};
				lines.add(Component.literal(tag + " ").withStyle(colour)
						.append(Component.literal(check.name() + ": ").withStyle(ChatFormatting.WHITE))
						.append(Component.literal(check.detail()).withStyle(ChatFormatting.GRAY)));
			}
			return lines;
		});
		return 1;
	}

	private static LiteralArgumentBuilder<FabricClientCommandSource> speechBranch() {
		return ClientCommands.literal("speech")
				.then(ClientCommands.literal("provider")
						.then(ClientCommands.argument("provider", StringArgumentType.word())
								.suggests(from(Providers.speechIds()))
								.executes(context -> {
									String value = StringArgumentType.getString(context, "provider");
									if (Providers.byId(value) == null) {
										return error(context, "Unknown provider. One of: "
												+ String.join(", ", Providers.speechIds()));
									}
									settings().speechProvider = value;
									ModelCatalog.invalidate();
									return saved(context, "Speech provider", value);
								})))
				.then(ClientCommands.literal("endpoint")
						.then(ClientCommands.argument("url", StringArgumentType.greedyString())
								.executes(context -> {
									settings().speechEndpoint =
											StringArgumentType.getString(context, "url").trim();
									settings().speechProvider = "custom";
									ModelCatalog.invalidate();
									return saved(context, "Speech endpoint",
											Http.base(settings().speechEndpoint));
								})))
				.then(ClientCommands.literal("key")
						.then(ClientCommands.argument("key", StringArgumentType.greedyString())
								.executes(context -> setKey(context, true,
										StringArgumentType.getString(context, "key")))))
				.then(ClientCommands.literal("model")
						.then(ClientCommands.argument("model", StringArgumentType.greedyString())
								.suggests(Commands::suggestSpeechModels)
								.executes(context -> {
									settings().speechModel =
											StringArgumentType.getString(context, "model").trim();
									return saved(context, "Speech model", settings().speechModel);
								})))
				.then(ClientCommands.literal("language")
						.then(ClientCommands.argument("code", StringArgumentType.word())
								.suggests(from(List.of("auto", "en", "de", "es", "fr", "ja", "zh")))
								.executes(context -> {
									String value = StringArgumentType.getString(context, "code");
									settings().speechLanguage = "auto".equals(value) ? "" : value;
									return saved(context, "Speech language",
											settings().speechLanguage.isBlank()
													? "auto-detect" : settings().speechLanguage);
								})));
	}

	private static LiteralArgumentBuilder<FabricClientCommandSource> llmBranch() {
		return ClientCommands.literal("llm")
				.then(ClientCommands.literal("provider")
						.then(ClientCommands.argument("provider", StringArgumentType.word())
								.suggests(from(Providers.chatIds()))
								.executes(context -> {
									String value = StringArgumentType.getString(context, "provider");
									if (Providers.byId(value) == null) {
										return error(context, "Unknown provider. One of: "
												+ String.join(", ", Providers.chatIds()));
									}
									settings().llmProvider = value;
									ModelCatalog.invalidate();
									return saved(context, "Model provider", value);
								})))
				.then(ClientCommands.literal("endpoint")
						.then(ClientCommands.argument("url", StringArgumentType.greedyString())
								.executes(context -> {
									settings().llmEndpoint =
											StringArgumentType.getString(context, "url").trim();
									settings().llmProvider = "custom";
									ModelCatalog.invalidate();
									return saved(context, "Model endpoint",
											Http.base(settings().llmEndpoint));
								})))
				.then(ClientCommands.literal("key")
						.then(ClientCommands.argument("key", StringArgumentType.greedyString())
								.executes(context -> setKey(context, false,
										StringArgumentType.getString(context, "key")))))
				.then(ClientCommands.literal("model")
						.then(ClientCommands.argument("model", StringArgumentType.greedyString())
								.suggests(Commands::suggestChatModels)
								.executes(context -> {
									settings().llmModel =
											StringArgumentType.getString(context, "model").trim();
									return saved(context, "Model", settings().llmModel);
								})));
	}

	private static int setKey(CommandContext<FabricClientCommandSource> context, boolean speech,
			String raw) {
		String key = raw.trim();
		boolean clearing = key.equalsIgnoreCase("clear") || key.equalsIgnoreCase("none");
		Settings settings = settings();
		if (speech) {
			settings.speechApiKey = clearing ? "" : key;
		} else {
			settings.llmApiKey = clearing ? "" : key;
		}
		TalkingMobs.saveConfig();
		ModelCatalog.invalidate();
		String source = speech ? settings.speechKeySource() : settings.llmKeySource();
		return feedback(context, (speech ? "Speech" : "Model") + " key "
				+ (clearing ? "cleared" : "saved") + ". Now using: " + source + ".");
	}

	private static LiteralArgumentBuilder<FabricClientCommandSource> setBranch() {
		return ClientCommands.literal("set")
				.then(number("tokens", 64, 8192, "Reply budget",
						(settings, value) -> settings.llmMaxTokens = value))
				.then(number("steps", 1, 6, "Lookups before answering",
						(settings, value) -> settings.agentSteps = value))
				.then(number("vision-width", 256, 1536, "Vision width",
						(settings, value) -> settings.visionWidth = value))
				.then(number("memory", 0, 40, "Turns remembered",
						(settings, value) -> settings.memoryTurns = value))
				.then(decimal("temperature", 0.0, 2.0, "Temperature",
						(settings, value) -> settings.llmTemperature = value))
				.then(decimal("range", 2.0, 24.0, "Talking range",
						(settings, value) -> settings.targetRange = value))
				.then(decimal("bubble-seconds", 2.0, 30.0, "Bubble lifetime",
						(settings, value) -> settings.bubbleSeconds = value))
				.then(decimal("bubble-range", 8.0, 96.0, "Bubble range",
						(settings, value) -> settings.bubbleRange = value))
				.then(decimal("ambient-cooldown", 10.0, 900.0, "Unprompted greeting cooldown",
						(settings, value) -> settings.ambientCooldown = value))
				.then(ClientCommands.literal("reasoning")
						.then(ClientCommands.argument("effort", StringArgumentType.word())
								.suggests(from(EFFORTS))
								.executes(context -> {
									String value = StringArgumentType.getString(context, "effort");
									if (!EFFORTS.contains(value)) {
										return error(context, "One of: " + String.join(", ", EFFORTS));
									}
									settings().llmReasoningEffort =
											value.equals("default") ? "" : value;
									return saved(context, "Reasoning effort", value);
								})))
				.then(ClientCommands.literal("output")
						.then(ClientCommands.argument("mode", StringArgumentType.word())
								.suggests(from(OUTPUTS))
								.executes(context -> {
									String value = StringArgumentType.getString(context, "mode");
									if (!OUTPUTS.contains(value)) {
										return error(context, "One of: " + String.join(", ", OUTPUTS));
									}
									settings().output = value;
									return saved(context, "Output", value);
								})));
	}

	private interface IntKnob {
		void set(Settings settings, int value);
	}

	private interface DoubleKnob {
		void set(Settings settings, double value);
	}

	private static LiteralArgumentBuilder<FabricClientCommandSource> number(String name, int min,
			int max, String label, IntKnob knob) {
		return ClientCommands.literal(name)
				.then(ClientCommands.argument("value", IntegerArgumentType.integer(min, max))
						.executes(context -> {
							int value = IntegerArgumentType.getInteger(context, "value");
							knob.set(settings(), value);
							return saved(context, label, String.valueOf(value));
						}));
	}

	private static LiteralArgumentBuilder<FabricClientCommandSource> decimal(String name, double min,
			double max, String label, DoubleKnob knob) {
		return ClientCommands.literal(name)
				.then(ClientCommands.argument("value", DoubleArgumentType.doubleArg(min, max))
						.executes(context -> {
							double value = DoubleArgumentType.getDouble(context, "value");
							knob.set(settings(), value);
							return saved(context, label, String.valueOf(value));
						}));
	}

	private static boolean setFeature(String name, boolean on) {
		Settings settings = settings();
		switch (name) {
			case "actions" -> settings.actions = on;
			case "events" -> settings.events = on;
			case "surroundings" -> settings.surroundings = on;
			case "relationships" -> settings.relationships = on;
			case "gossip" -> settings.gossip = on;
			case "overhear" -> settings.overhear = on;
			case "ambient" -> settings.ambient = on;
			case "vision" -> settings.vision = on;
			default -> {
				return false;
			}
		}
		return true;
	}

	private static int status(CommandContext<FabricClientCommandSource> context) {
		Settings settings = settings();
		Minecraft client = Minecraft.getInstance();

		feedback(context, "Talking Mobs");
		feedback(context, "  Listening: " + Providers.label(settings.speechProvider) + " at "
				+ Http.base(settings.speechEndpoint) + (settings.speechModel.isBlank()
						? " (server default)" : " using " + settings.speechModel));
		feedback(context, "    key: " + settings.speechKeySource());
		feedback(context, "  Replies: " + Providers.label(settings.llmProvider) + " at "
				+ Http.base(settings.llmEndpoint) + (settings.llmModel.isBlank()
						? " (server default)" : " using " + settings.llmModel));
		feedback(context, "    key: " + settings.llmKeySource());
		feedback(context, "  Features: " + featureSummary());
		feedback(context, "  Vision: "
				+ (settings.vision ? "on demand at " + settings.visionWidth + "px" : "off")
				+ "   Lookups: up to " + settings.agentSteps
				+ "   Carrying out orders: "
				+ (client.hasSingleplayerServer() ? "yes" : "singleplayer only"));
		feedback(context, "  Output: " + settings.output + "   Reply budget: " + settings.llmMaxTokens
				+ " tokens   Reasoning: " + (settings.llmReasoningEffort.isBlank()
						? "model default" : settings.llmReasoningEffort));
		feedback(context, "  Known by " + TalkingMobs.memory.knownEntities() + " creatures, "
				+ TalkingMobs.gossip.size() + " rumours going around");
		feedback(context, "  Places: " + (TalkingMobs.places.names().isEmpty()
				? "none named yet" : String.join(", ", TalkingMobs.places.names())));
		feedback(context, "  Run /" + ALIAS + " test to check it all works.");
		return 1;
	}

	private static String featureSummary() {
		Settings settings = settings();
		List<String> off = new ArrayList<>();
		for (String name : FEATURES) {
			boolean on = switch (name) {
				case "actions" -> settings.actions;
				case "events" -> settings.events;
				case "surroundings" -> settings.surroundings;
				case "relationships" -> settings.relationships;
				case "gossip" -> settings.gossip;
				case "overhear" -> settings.overhear;
				case "ambient" -> settings.ambient;
				default -> settings.vision;
			};
			if (!on) {
				off.add(name);
			}
		}
		return off.isEmpty() ? "all on" : "all on except " + String.join(", ", off);
	}

	private static int stats(CommandContext<FabricClientCommandSource> context) {
		TokenLedger ledger = TalkingMobs.ledger;
		feedback(context, "Tokens used");
		line(context, "  this session", ledger.session());
		line(context, "  this world  ", ledger.world(TalkingMobs.worldId(Minecraft.getInstance())));
		line(context, "  all worlds  ", ledger.allTime());
		return 1;
	}

	private static void line(CommandContext<FabricClientCommandSource> context, String label,
			TokenLedger.Totals totals) {
		if (totals.calls == 0) {
			feedback(context, label + ": none yet");
			return;
		}
		feedback(context, String.format("%s: %,d  (%,d in, %,d out) over %,d replies, %,d avg",
				label, totals.total(), totals.prompt, totals.completion, totals.calls,
				totals.total() / Math.max(1, totals.calls)));
	}

	private static int say(CommandContext<FabricClientCommandSource> context, String words) {
		return TalkingMobs.sayTo(words.trim())
				? 1
				: error(context, "Look at something within " + (int) settings().targetRange
						+ " blocks first.");
	}

	private static int forgetTarget(CommandContext<FabricClientCommandSource> context) {
		Entity target = Targeting.lookingAt(Minecraft.getInstance(), settings().targetRange);
		if (target == null) {
			return error(context, "Look at something first.");
		}
		TalkingMobs.memory.forget(target.getUUID());
		return feedback(context, "Forgotten by " + target.getDisplayName().getString() + ".");
	}

	private static void offThread(CommandContext<FabricClientCommandSource> context,
			Supplier<List<Component>> work) {
		FabricClientCommandSource source = context.getSource();
		TalkingMobs.chore(() -> {
			List<Component> lines;
			try {
				lines = work.get();
			} catch (Exception err) {
				lines = List.of(Component.literal("Could not finish: " + err.getMessage())
						.withStyle(ChatFormatting.RED));
			}
			List<Component> printed = lines;
			Minecraft.getInstance().execute(() -> printed.forEach(source::sendFeedback));
		});
	}

	private static CompletableFuture<Suggestions> suggestSpeechModels(
			CommandContext<FabricClientCommandSource> context, SuggestionsBuilder builder) {
		Settings settings = settings();
		if (settings.isGlimpse()) {
			if (GlimpseCli.stale()) {
				TalkingMobs.chore(GlimpseCli::models);
			}
			return offer(builder, GlimpseCli.cached());
		}
		return offer(builder, warmed(settings.speechEndpoint, settings.speechKey(), true));
	}

	private static CompletableFuture<Suggestions> suggestChatModels(
			CommandContext<FabricClientCommandSource> context, SuggestionsBuilder builder) {
		Settings settings = settings();
		return offer(builder, warmed(settings.llmEndpoint, settings.llmKey(), false));
	}

	private static List<String> warmed(String endpoint, String key, boolean speech) {
		if (ModelCatalog.stale(endpoint, key)) {
			TalkingMobs.chore(() -> ModelCatalog.refresh(endpoint, key));
		}
		return ModelCatalog.suggestions(endpoint, key, speech);
	}

	private static CompletableFuture<Suggestions> offer(SuggestionsBuilder builder,
			List<String> options) {
		String remaining = builder.getRemaining().toLowerCase();
		for (String option : options) {
			if (option.toLowerCase().contains(remaining)) {
				builder.suggest(option);
			}
		}
		return builder.buildFuture();
	}

	@SafeVarargs
	private static SuggestionProvider<FabricClientCommandSource> from(List<String>... groups) {
		List<String> options = new ArrayList<>();
		for (List<String> group : groups) {
			for (String option : group) {
				if (!options.contains(option)) {
					options.add(option);
				}
			}
		}
		return (context, builder) -> {
			String remaining = builder.getRemaining().toLowerCase();
			for (String option : options) {
				if (option.startsWith(remaining)) {
					builder.suggest(option);
				}
			}
			return builder.buildFuture();
		};
	}

	private static Settings settings() {
		return TalkingMobs.config;
	}

	private static int saved(CommandContext<FabricClientCommandSource> context, String label,
			String value) {
		TalkingMobs.saveConfig();
		return feedback(context, label + " set to " + (value.isBlank() ? "default" : value) + ".");
	}

	private static int feedback(CommandContext<FabricClientCommandSource> context, String message) {
		context.getSource().sendFeedback(Component.literal(message));
		return 1;
	}

	private static void warn(CommandContext<FabricClientCommandSource> context, String message) {
		context.getSource().sendFeedback(Component.literal(message).withStyle(ChatFormatting.YELLOW));
	}

	private static int error(CommandContext<FabricClientCommandSource> context, String message) {
		context.getSource().sendError(Component.literal(message));
		return 0;
	}
}
