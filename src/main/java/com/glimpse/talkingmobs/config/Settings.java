package com.glimpse.talkingmobs.config;

import com.glimpse.talkingmobs.net.Providers;
import com.glimpse.talkingmobs.util.JsonStore;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

public class Settings {
	private static final String GLIMPSE = "glimpse";
	private static final String GLIMPSE_API = "glimpse-api";
	private static final String GLIMPSE_ENDPOINT = "http://127.0.0.1:11435";
	private static final String LM_STUDIO = "lmstudio";
	private static final String LM_STUDIO_ENDPOINT = "http://127.0.0.1:1234";
	private static final String BUBBLE = "bubble";

	public String speechProvider = GLIMPSE;
	public String speechEndpoint = "";
	public String speechModel = "";
	public String speechApiKey = "";
	public String speechLanguage = "";

	public String llmProvider = LM_STUDIO;
	public String llmEndpoint = LM_STUDIO_ENDPOINT;
	public String llmModel = "";
	public String llmApiKey = "";

	public Map<String, String> apiKeys = new LinkedHashMap<>();

	public int llmMaxTokens = 2048;

	public String llmReasoningEffort = "";

	public double llmTemperature = 0.7;

	public boolean eager = false;

	public int replySentences = 2;

	public boolean vision = false;

	public int visionWidth = 768;

	public int agentSteps = 3;

	public boolean actions = true;
	public boolean events = true;
	public boolean surroundings = true;
	public boolean relationships = true;
	public boolean gossip = true;
	public boolean overhear = true;
	public boolean ambient = true;
	public double ambientCooldown = 90.0;

	public String output = BUBBLE;

	public int memoryTurns = 8;

	public double targetRange = 8.0;

	public double bubbleSeconds = 8.0;

	public double bubbleRange = 24.0;

	public boolean usesGlimpseCli() {
		return GLIMPSE.equalsIgnoreCase(speechProvider);
	}

	public boolean isGlimpse() {
		return usesGlimpseCli() || GLIMPSE_API.equalsIgnoreCase(speechProvider);
	}

	public String speechKey() {
		return keyFor(speechProvider);
	}

	public String llmKey() {
		return keyFor(llmProvider);
	}

	private String keyFor(String provider) {
		String saved = apiKeys.get(provider);
		if (saved != null && !saved.isBlank()) {
			return saved.trim();
		}
		return Providers.keyFromEnvironment(provider);
	}

	public void saveKey(String provider, String value) {
		if (value == null || value.isBlank()) {
			apiKeys.remove(provider);
		} else {
			apiKeys.put(provider, value.trim());
		}
	}

	public boolean hasSavedKey(String provider) {
		String saved = apiKeys.get(provider);
		return saved != null && !saved.isBlank();
	}

	public String speechKeySource() {
		return keySource(speechProvider);
	}

	public String llmKeySource() {
		return keySource(llmProvider);
	}

	private String keySource(String provider) {
		if (hasSavedKey(provider)) {
			return "saved for " + Providers.label(provider);
		}
		Providers.Provider known = Providers.byId(provider);
		if (known != null && known.keyless()) {
			return "none needed";
		}
		if (known == null || known.keyEnv() == null) {
			return "none saved";
		}
		return Providers.keyFromEnvironment(provider).isEmpty()
				? "none, set " + known.keyEnv()
				: "from " + known.keyEnv();
	}

	public boolean showsBubble() {
		return "bubble".equalsIgnoreCase(output) || "both".equalsIgnoreCase(output);
	}

	public boolean showsChat() {
		return "chat".equalsIgnoreCase(output) || "both".equalsIgnoreCase(output);
	}

	public static Settings load(Path file) {
		Settings settings = JsonStore.load(file, Settings.class, Settings::new);
		settings.speechProvider = or(settings.speechProvider, GLIMPSE);
		settings.speechEndpoint = or(settings.speechEndpoint, "");
		settings.speechModel = or(settings.speechModel, "");
		settings.speechApiKey = or(settings.speechApiKey, "");
		settings.speechLanguage = or(settings.speechLanguage, "");
		settings.llmProvider = or(settings.llmProvider, LM_STUDIO);
		settings.llmEndpoint = or(settings.llmEndpoint, LM_STUDIO_ENDPOINT);
		settings.llmModel = or(settings.llmModel, "");
		settings.llmApiKey = or(settings.llmApiKey, "");
		if (settings.llmMaxTokens == 1024) {
			// A reasoning model can spend that much thinking and never get to speak.
			settings.llmMaxTokens = 2048;
		}
		settings.llmReasoningEffort = or(settings.llmReasoningEffort, "");
		if (settings.llmReasoningEffort.equals("none")) {
			// Never a real API value, and LM Studio complains about it.
			settings.llmReasoningEffort = "";
		}
		settings.output = or(settings.output, BUBBLE);
		settings.speechProvider = known(settings.speechProvider, settings.speechEndpoint, true);
		settings.llmProvider = known(settings.llmProvider, settings.llmEndpoint, false);
		if (settings.apiKeys == null) {
			settings.apiKeys = new LinkedHashMap<>();
		}
		settings.adopt(settings.speechApiKey, settings.speechProvider);
		settings.speechApiKey = "";
		settings.adopt(settings.llmApiKey, settings.llmProvider);
		settings.llmApiKey = "";
		return settings;
	}

	private void adopt(String legacy, String provider) {
		if (legacy != null && !legacy.isBlank()) {
			apiKeys.putIfAbsent(provider, legacy.trim());
		}
	}

	private static String known(String provider, String endpoint, boolean speech) {
		Providers.Provider found = Providers.byId(provider);
		boolean usable = found != null && !"custom".equalsIgnoreCase(provider)
				&& (speech ? found.speech() : found.chat());
		return usable ? provider : Providers.identify(endpoint, speech);
	}

	private static String or(String value, String fallback) {
		return value == null ? fallback : value;
	}

	public void save(Path file) {
		JsonStore.save(file, this);
	}
}
