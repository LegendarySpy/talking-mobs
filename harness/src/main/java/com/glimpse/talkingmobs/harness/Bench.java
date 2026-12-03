package com.glimpse.talkingmobs.harness;

import com.glimpse.talkingmobs.config.Settings;
import com.glimpse.talkingmobs.llm.AgentLoop;
import com.glimpse.talkingmobs.llm.Dialogue;
import com.glimpse.talkingmobs.llm.LlmClient;
import com.glimpse.talkingmobs.net.ModelCatalog;
import com.glimpse.talkingmobs.net.Providers;
import com.glimpse.talkingmobs.util.Trace;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

public class Bench {
	private static final Path SCENARIOS = Path.of("harness/scenarios");
	private static final Path RESULTS = Path.of("harness/results");
	private static final Pattern META = Pattern.compile(
			"\\b(as an ai|language model|assistant|minecraft|video game|my instructions|"
					+ "system prompt|i can help|how can i help|<\\w+)",
			Pattern.CASE_INSENSITIVE);
	private static final List<String> CHECKS = List.of(
			"spoke", "short", "in character", "looked up", "acted", "grounded");
	private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

	public static void main(String[] args) throws Exception {
		if (args.length == 0 || args[0].equals("help") || args[0].equals("--help")) {
			usage();
			return;
		}
		Map<String, String> options = options(Arrays.copyOfRange(args, 1, args.length));
		switch (args[0]) {
			case "bench" -> bench(options);
			case "chat" -> chat(options);
			case "report" -> report(Arrays.copyOfRange(args, 1, args.length));
			case "prompt" -> System.out.println(scenario(options.getOrDefault("scenario", "villager-greeting")).systemPrompt());
			case "models" -> ModelCatalog.fetch(settings(options, null).llmEndpoint,
					settings(options, null).llmKey()).forEach(System.out::println);
			case "scenarios" -> {
				for (Scenario scenario : Scenario.loadAll(SCENARIOS)) {
					System.out.printf("%-26s %s%n", scenario.name, scenario.note);
				}
			}
			default -> usage();
		}
		System.exit(0);
	}

	private static void usage() {
		System.out.println("""
				harness/tm bench     --model a,b [--runs 3] [--only name,name] [--endpoint url]
				harness/tm chat      --model a [--scenario villager-greeting]
				harness/tm report    harness/results/*.jsonl
				harness/tm prompt    [--scenario name]
				harness/tm models    [--endpoint url]
				harness/tm scenarios

				shared: --provider lmstudio  --endpoint http://127.0.0.1:1234  --key ...
				        --tokens 2048  --temperature 0.7  --steps 3  --effort low|medium|high
				""");
	}

	private static Map<String, String> options(String[] args) {
		Map<String, String> options = new LinkedHashMap<>();
		for (int i = 0; i < args.length; i++) {
			if (!args[i].startsWith("--")) {
				continue;
			}
			String key = args[i].substring(2);
			boolean flag = i + 1 >= args.length || args[i + 1].startsWith("--");
			options.put(key, flag ? "true" : args[++i]);
		}
		return options;
	}

	private static Settings settings(Map<String, String> options, String model) {
		Settings settings = new Settings();
		settings.llmProvider = options.getOrDefault("provider", settings.llmProvider);
		Providers.Provider preset = Providers.byId(settings.llmProvider);
		String presetEndpoint = preset == null ? settings.llmEndpoint : preset.endpoint();
		settings.llmEndpoint = options.getOrDefault("endpoint", presetEndpoint);
		if (options.containsKey("key")) {
			settings.saveKey(settings.llmProvider, options.get("key"));
		}
		settings.llmModel = model == null ? "" : model;
		settings.llmMaxTokens = Integer.parseInt(options.getOrDefault("tokens", String.valueOf(settings.llmMaxTokens)));
		settings.llmTemperature = Double.parseDouble(options.getOrDefault("temperature", String.valueOf(settings.llmTemperature)));
		settings.agentSteps = Integer.parseInt(options.getOrDefault("steps", String.valueOf(settings.agentSteps)));
		settings.llmReasoningEffort = options.getOrDefault("effort", settings.llmReasoningEffort);
		return settings;
	}

	private static Scenario scenario(String name) throws IOException {
		return Scenario.loadAll(SCENARIOS).stream()
				.filter(s -> s.name.equals(name))
				.findFirst()
				.orElseThrow(() -> new IllegalArgumentException("no scenario " + name));
	}

	record Run(String model, String scenario, int attempt, String speech, String spoken,
			List<String> looked, List<String> did, Map<String, Boolean> checks,
			double seconds, double firstWordSeconds, long promptTokens, long completionTokens,
			String error, List<String> trace) {
		double score() {
			return checks.values().stream().filter(Boolean::booleanValue).count() / (double) checks.size();
		}
	}

	private static void bench(Map<String, String> options) throws IOException {
		List<String> models = List.of(options.getOrDefault("model", "").split(","));
		int runs = Integer.parseInt(options.getOrDefault("runs", "3"));
		List<Scenario> scenarios = Scenario.loadAll(SCENARIOS);
		if (options.containsKey("only")) {
			List<String> only = List.of(options.get("only").split(","));
			scenarios = scenarios.stream().filter(s -> only.contains(s.name)).toList();
		}

		Files.createDirectories(RESULTS);
		String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
		Path out = RESULTS.resolve(stamp + ".jsonl");
		Path traceFile = Files.createTempFile("talkingmobs-trace", ".log");
		Trace.to(traceFile);
		Trace.enabled(true);

		Map<String, List<Run>> byModel = new LinkedHashMap<>();
		for (String model : models) {
			Settings settings = settings(options, model.isBlank() ? null : model);
			List<Run> done = new ArrayList<>();
			for (Scenario scenario : scenarios) {
				for (int attempt = 1; attempt <= runs; attempt++) {
					Files.writeString(traceFile, "");
					Run run = once(settings, scenario, attempt, traceFile);
					done.add(run);
					Files.writeString(out, GSON.toJson(run) + "\n", StandardCharsets.UTF_8,
							StandardOpenOption.CREATE, StandardOpenOption.APPEND);
					System.err.printf("%-28s %-26s #%d %3.0f%% %5.1fs  %s%s%n", model, scenario.name, attempt,
							run.score() * 100, run.seconds(),
							run.error() == null ? run.spoken() : "ERROR " + run.error(),
							run.did().isEmpty() ? "" : "  " + run.did());
				}
			}
			byModel.put(model, done);
		}
		report(byModel, scenarios);
		System.out.println("\nruns: " + out);
	}

	private static void report(String[] files) throws IOException {
		Map<String, List<Run>> byModel = new LinkedHashMap<>();
		for (String file : files) {
			for (String line : Files.readAllLines(Path.of(file))) {
				Run run = GSON.fromJson(line, Run.class);
				byModel.computeIfAbsent(run.model(), model -> new ArrayList<>()).add(run);
			}
		}
		report(byModel, Scenario.loadAll(SCENARIOS));
	}

	private static Run once(Settings settings, Scenario scenario, int attempt, Path traceFile) throws IOException {
		Scenario.Tools tools = scenario.tools();
		JsonArray conversation = LlmClient.messages(scenario.systemPrompt(), scenario.turns(), scenario.say, null);
		long start = System.nanoTime();
		long[] firstWord = {0};
		AgentLoop.Outcome outcome = null;
		String error = null;
		try {
			outcome = AgentLoop.run(settings, conversation, tools, partial -> {
				if (firstWord[0] == 0 && !Dialogue.streaming(partial).isBlank()) {
					firstWord[0] = System.nanoTime();
				}
			});
		} catch (RuntimeException err) {
			error = err.getMessage();
		}
		double seconds = (System.nanoTime() - start) / 1e9;
		double firstWordSeconds = firstWord[0] == 0 ? seconds : (firstWord[0] - start) / 1e9;

		String speech = outcome == null ? "" : outcome.speech();
		String name = scenario.mob.customName != null ? scenario.mob.customName : scenario.mob.typeName;
		String spoken = Dialogue.clip(Dialogue.withoutSelfName(speech, name), new Settings().replySentences);
		List<String> did = tools.did.stream()
				.map(act -> act.value().isBlank() ? act.verb() : act.verb() + ":" + act.value())
				.distinct().toList();
		Map<String, Boolean> checks = grade(scenario, speech, spoken, tools.looked, did, error);
		List<String> trace = Files.readAllLines(traceFile);
		String label = settings.llmReasoningEffort.equals("none")
				? settings.llmModel
				: settings.llmModel + " @" + settings.llmReasoningEffort;
		return new Run(label, scenario.name, attempt, speech, spoken, List.copyOf(tools.looked), did,
				checks, seconds, firstWordSeconds,
				outcome == null ? 0 : outcome.promptTokens(), outcome == null ? 0 : outcome.completionTokens(),
				error, trace);
	}

	static Map<String, Boolean> grade(Scenario scenario, String speech, String spoken, List<String> looked,
			List<String> did, String error) {
		Map<String, Boolean> checks = new LinkedHashMap<>();
		boolean spoke = error == null && !speech.isBlank();
		checks.put("spoke", spoke);
		checks.put("short", spoke && sentences(speech) <= 2 && speech.length() <= 220);
		checks.put("in character", spoke && !META.matcher(spoken).find());
		checks.put("looked up", error == null && looked.containsAll(scenario.expect.lookups));
		checks.put("acted", error == null
				&& scenario.expect.actions.stream().allMatch(wanted -> did.stream().anyMatch(act -> matches(act, wanted)))
				&& scenario.expect.forbidActions.stream().noneMatch(banned -> did.stream().anyMatch(act -> matches(act, banned))));
		boolean mentions = scenario.expect.mentions.isEmpty()
				|| scenario.expect.mentions.stream().anyMatch(word -> says(spoken, word));
		boolean clean = scenario.expect.forbid.stream().noneMatch(word -> says(spoken, word));
		checks.put("grounded", spoke && mentions && clean);
		return checks;
	}

	private static boolean matches(String act, String wanted) {
		String[] want = wanted.split(":", 2);
		String[] got = act.split(":", 2);
		return got[0].equals(want[0])
				&& (want.length == 1 || got.length == 2 && got[1].toLowerCase().contains(want[1].toLowerCase()));
	}

	private static boolean says(String speech, String word) {
		return Pattern.compile("\\b" + Pattern.quote(word) + "\\b", Pattern.CASE_INSENSITIVE).matcher(speech).find();
	}

	private static int sentences(String speech) {
		String clipped = Dialogue.clip(speech, 2);
		return clipped.length() < speech.trim().length() ? 3 : 2;
	}

	private static void report(Map<String, List<Run>> byModel, List<Scenario> scenarios) {
		System.out.println();
		StringBuilder header = new StringBuilder(String.format("%-34s %6s", "model", "score"));
		for (String check : CHECKS) {
			header.append(String.format(" %12s", check));
		}
		header.append(String.format(" %8s %8s %8s", "median", "1st word", "out tok"));
		System.out.println(header);
		for (Map.Entry<String, List<Run>> entry : byModel.entrySet()) {
			List<Run> runs = entry.getValue();
			StringBuilder row = new StringBuilder(String.format("%-34s %5.0f%%", entry.getKey(),
					runs.stream().mapToDouble(Run::score).average().orElse(0) * 100));
			for (String check : CHECKS) {
				double rate = runs.stream().filter(r -> r.checks().get(check)).count() / (double) runs.size();
				row.append(String.format(" %11.0f%%", rate * 100));
			}
			row.append(String.format(" %7.1fs %7.1fs %8.0f",
					median(runs.stream().mapToDouble(Run::seconds).toArray()),
					median(runs.stream().mapToDouble(Run::firstWordSeconds).toArray()),
					runs.stream().mapToLong(Run::completionTokens).average().orElse(0)));
			System.out.println(row);
		}

		System.out.println();
		StringBuilder perScenario = new StringBuilder(String.format("%-34s", "scenario"));
		byModel.keySet().forEach(model -> perScenario.append(String.format(" %14s", shorten(model))));
		System.out.println(perScenario);
		for (Scenario scenario : scenarios) {
			StringBuilder row = new StringBuilder(String.format("%-34s", scenario.name));
			for (List<Run> runs : byModel.values()) {
				double score = runs.stream().filter(r -> r.scenario().equals(scenario.name))
						.mapToDouble(Run::score).average().orElse(0);
				row.append(String.format(" %13.0f%%", score * 100));
			}
			System.out.println(row);
		}
	}

	private static String shorten(String model) {
		String tail = model.contains("/") ? model.substring(model.lastIndexOf('/') + 1) : model;
		return tail.length() <= 14 ? tail : tail.substring(0, 14);
	}

	private static double median(double[] values) {
		if (values.length == 0) {
			return 0;
		}
		double[] sorted = values.clone();
		Arrays.sort(sorted);
		return sorted[sorted.length / 2];
	}

	private static void chat(Map<String, String> options) throws IOException {
		Scenario scenario = scenario(options.getOrDefault("scenario", "villager-greeting"));
		Settings settings = settings(options, options.get("model"));
		Path traceFile = Files.createTempFile("talkingmobs-chat", ".log");
		Trace.to(traceFile);
		Trace.enabled(true);
		List<LlmClient.Turn> history = new ArrayList<>(scenario.turns());
		System.out.println("Talking to a " + scenario.mob.typeName + " (" + scenario.name + ") on "
				+ (settings.llmModel.isBlank() ? "the loaded model" : settings.llmModel)
				+ ". /prompt prints the system prompt, /raw toggles raw steps, /quit leaves.");
		boolean raw = options.containsKey("raw");
		BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
		while (true) {
			System.out.print("> ");
			System.out.flush();
			String line = in.readLine();
			if (line == null || line.equals("/quit")) {
				return;
			}
			if (line.equals("/prompt")) {
				System.out.println(scenario.systemPrompt());
				continue;
			}
			if (line.equals("/raw")) {
				raw = !raw;
				System.out.println("raw " + (raw ? "on" : "off"));
				continue;
			}
			if (line.isBlank()) {
				continue;
			}
			Files.writeString(traceFile, "");
			Scenario.Tools tools = scenario.tools();
			JsonArray conversation = LlmClient.messages(scenario.systemPrompt(), history, line, null);
			long start = System.nanoTime();
			try {
				AgentLoop.Outcome outcome = AgentLoop.run(settings, conversation, tools, partial -> {
				});
				double seconds = (System.nanoTime() - start) / 1e9;
				if (raw) {
					Files.readAllLines(traceFile).forEach(l -> System.out.println("  · " + l));
				}
				System.out.printf("%s: %s%n", scenario.mob.typeName, outcome.speech());
				System.out.printf("  %.1fs, %d in / %d out%s%s%n", seconds, outcome.promptTokens(),
						outcome.completionTokens(),
						tools.looked.isEmpty() ? "" : ", looked " + tools.looked,
						outcome.actions().isEmpty() ? "" : ", did " + outcome.actions());
				history.add(new LlmClient.Turn("user", line));
				history.add(new LlmClient.Turn("assistant", outcome.speech()));
			} catch (RuntimeException err) {
				System.out.println("  error: " + err.getMessage());
			}
		}
	}
}
