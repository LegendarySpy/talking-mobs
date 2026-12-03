package com.glimpse.talkingmobs.net;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

public final class Providers {
	// keyless: no key, ever. The Glimpse API takes one if it was started with
	// --api-key, so it gets the same fields as anything else.
	public record Provider(String id, String label, String endpoint, String keyEnv,
			boolean chat, boolean speech, boolean keyless) {
		public boolean needsKey() {
			return keyEnv != null;
		}
	}

	private static final List<Provider> ALL = List.of(
			new Provider("glimpse", "Glimpse", "",
					null, false, true, true),
			new Provider("glimpse-api", "Glimpse API", "http://127.0.0.1:11435",
					null, false, true, false),
			new Provider("lmstudio", "LM Studio", "http://127.0.0.1:1234",
					null, true, false, true),
			new Provider("ollama", "Ollama", "http://127.0.0.1:11434",
					null, true, false, true),
			new Provider("llamacpp", "llama.cpp", "http://127.0.0.1:8080",
					null, true, false, true),
			new Provider("groq", "Groq", "https://api.groq.com/openai/v1",
					"GROQ_API_KEY", true, false, false),
			new Provider("openai", "OpenAI", "https://api.openai.com/v1",
					"OPENAI_API_KEY", true, false, false),
			new Provider("openrouter", "OpenRouter", "https://openrouter.ai/api/v1",
					"OPENROUTER_API_KEY", true, false, false),
			new Provider("cerebras", "Cerebras", "https://api.cerebras.ai/v1",
					"CEREBRAS_API_KEY", true, false, false),
			new Provider("together", "Together", "https://api.together.xyz/v1",
					"TOGETHER_API_KEY", true, false, false),
			new Provider("mistral", "Mistral", "https://api.mistral.ai/v1",
					"MISTRAL_API_KEY", true, false, false),

			new Provider("custom", "Custom", "", null, true, true, false));

	private Providers() {
	}

	public static Provider byId(String id) {
		for (Provider provider : ALL) {
			if (provider.id().equalsIgnoreCase(id == null ? "" : id.trim())) {
				return provider;
			}
		}
		return null;
	}

	public static String label(String id) {
		Provider provider = byId(id);
		return provider == null ? id : provider.label();
	}

	public static boolean wantsKey(String id) {
		Provider provider = byId(id);
		return provider == null || !provider.keyless();
	}

	public static List<String> chatIds() {
		return idsWhere(true);
	}

	public static List<String> speechIds() {
		return idsWhere(false);
	}

	private static List<String> idsWhere(boolean chat) {
		List<String> ids = new ArrayList<>();
		for (Provider provider : ALL) {
			if (chat ? provider.chat() : provider.speech()) {
				ids.add(provider.id());
			}
		}
		return ids;
	}

	public static String identify(String endpoint, boolean speech) {
		String base = Http.base(endpoint);
		for (Provider provider : ALL) {
			if (provider.endpoint().isBlank() || (speech ? !provider.speech() : !provider.chat())) {
				continue;
			}
			if (sameServer(base, provider.endpoint())) {
				return provider.id();
			}
		}
		return "custom";
	}

	private static boolean sameServer(String left, String right) {
		try {
			URI one = URI.create(left);
			URI two = URI.create(right);
			return one.getHost() != null && one.getHost().equalsIgnoreCase(two.getHost())
					&& one.getPort() == two.getPort();
		} catch (RuntimeException err) {
			return false;
		}
	}

	public static String keyFromEnvironment(String id) {
		Provider provider = byId(id);
		if (provider == null || provider.keyEnv() == null) {
			return "";
		}
		String value = System.getenv(provider.keyEnv());
		return value == null ? "" : value.trim();
	}
}
