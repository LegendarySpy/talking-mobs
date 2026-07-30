package com.glimpse.talkingmobs.config;

import com.glimpse.talkingmobs.net.Providers;
import com.glimpse.talkingmobs.util.JsonStore;

import java.nio.file.Path;

public class Settings {
	private static final String GLIMPSE = "glimpse";
	private static final String GLIMPSE_ENDPOINT = "http://127.0.0.1:11435";
	private static final String LM_STUDIO = "lmstudio";
	private static final String LM_STUDIO_ENDPOINT = "http://127.0.0.1:1234";
	private static final String NO_REASONING = "none";
	private static final String BUBBLE = "bubble";

	public String speechProvider = GLIMPSE;
	public String speechEndpoint = GLIMPSE_ENDPOINT;
	public String speechModel = "";
	public String speechApiKey = "";
	public String speechLanguage = "";

	public String llmProvider = LM_STUDIO;
	public String llmEndpoint = LM_STUDIO_ENDPOINT;
	public String llmModel = "";
	public String llmApiKey = "";

	public int llmMaxTokens = 1024;

	public String llmReasoningEffort = NO_REASONING;

	public double llmTemperature = 0.7;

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

	public boolean isGlimpse() {
		return GLIMPSE.equalsIgnoreCase(speechProvider);
	}

	public String speechKey() {
		return key(speechApiKey, speechProvider);
	}

	public String llmKey() {
		return key(llmApiKey, llmProvider);
	}

	private static String key(String saved, String provider) {
		if (saved != null && !saved.isBlank()) {
			return saved.trim();
		}
		return Providers.keyFromEnvironment(provider);
	}

	public String speechKeySource() {
		return keySource(speechApiKey, speechProvider);
	}

	public String llmKeySource() {
		return keySource(llmApiKey, llmProvider);
	}

	private static String keySource(String saved, String provider) {
		if (saved != null && !saved.isBlank()) {
			return "saved in settings.json";
		}
		Providers.Provider known = Providers.byId(provider);
		if (known == null || known.keyEnv() == null) {
			return "none needed";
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
		settings.speechEndpoint = or(settings.speechEndpoint, GLIMPSE_ENDPOINT);
		settings.speechModel = or(settings.speechModel, "");
		settings.speechApiKey = or(settings.speechApiKey, "");
		settings.speechLanguage = or(settings.speechLanguage, "");
		settings.llmProvider = or(settings.llmProvider, LM_STUDIO);
		settings.llmEndpoint = or(settings.llmEndpoint, LM_STUDIO_ENDPOINT);
		settings.llmModel = or(settings.llmModel, "");
		settings.llmApiKey = or(settings.llmApiKey, "");
		settings.llmReasoningEffort = or(settings.llmReasoningEffort, NO_REASONING);
		settings.output = or(settings.output, BUBBLE);
		settings.speechProvider = known(settings.speechProvider, settings.speechEndpoint, true);
		settings.llmProvider = known(settings.llmProvider, settings.llmEndpoint, false);
		return settings;
	}

	private static String known(String provider, String endpoint, boolean speech) {
		if (Providers.byId(provider) != null && !"custom".equalsIgnoreCase(provider)) {
			return provider;
		}
		return Providers.identify(endpoint, speech);
	}

	private static String or(String value, String fallback) {
		return value == null ? fallback : value;
	}

	public void save(Path file) {
		JsonStore.save(file, this);
	}
}
