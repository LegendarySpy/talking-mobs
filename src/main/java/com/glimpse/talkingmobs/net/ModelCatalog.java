package com.glimpse.talkingmobs.net;

import com.glimpse.talkingmobs.TalkingMobs;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class ModelCatalog {
	private static final long FRESH_MILLIS = 60_000;

	private record Cached(List<String> ids, long at) {
	}

	private static final Map<String, Cached> CACHE = new ConcurrentHashMap<>();
	private static final java.util.Set<String> REFRESHING = ConcurrentHashMap.newKeySet();

	private ModelCatalog() {
	}

	public static List<String> cached(String endpoint, String apiKey) {
		Cached hit = CACHE.get(key(endpoint, apiKey));
		return hit == null ? List.of() : hit.ids();
	}

	public static void warm(String endpoint, String apiKey) {
		String cacheKey = key(endpoint, apiKey);
		Cached hit = CACHE.get(cacheKey);
		if (hit != null && System.currentTimeMillis() - hit.at() < FRESH_MILLIS) {
			return;
		}
		if (!REFRESHING.add(cacheKey)) {
			return;
		}
		TalkingMobs.chore(() -> {
			try {
				refresh(endpoint, apiKey);
			} finally {
				REFRESHING.remove(cacheKey);
			}
		});
	}

	public static List<String> refresh(String endpoint, String apiKey) {
		List<String> ids = fetch(endpoint, apiKey);
		CACHE.put(key(endpoint, apiKey), new Cached(ids, System.currentTimeMillis()));
		return ids;
	}

	private static String key(String endpoint, String apiKey) {
		return Http.base(endpoint) + " " + (apiKey == null ? "" : apiKey);
	}

	public static void invalidate() {
		CACHE.clear();
	}

	public static List<String> fetch(String endpoint, String apiKey) {
		if (endpoint == null || endpoint.isBlank()) {
			return List.of();
		}
		try {
			HttpResponse<String> response = Http.send(
					Http.request(endpoint, "/models", apiKey)
							.timeout(Duration.ofSeconds(6))
							.GET()
							.build(),
					HttpResponse.BodyHandlers.ofString());
			return response.statusCode() >= 400 ? List.of() : parse(response.body());
		} catch (Exception err) {
			return List.of();
		}
	}

	private static List<String> parse(String body) {
		List<String> ids = new ArrayList<>();
		try {
			JsonObject json = JsonParser.parseString(body).getAsJsonObject();
			JsonArray data = json.getAsJsonArray("data");
			for (JsonElement element : data) {
				JsonObject model = element.getAsJsonObject();
				if (model.has("id")) {
					ids.add(model.get("id").getAsString());
				}
			}
		} catch (RuntimeException err) {
		}
		ids.sort(String::compareToIgnoreCase);
		return ids;
	}

	public static List<String> suggestions(String endpoint, String apiKey, boolean speech) {
		List<String> filtered = new ArrayList<>();
		for (String id : cached(endpoint, apiKey)) {
			if (isSpeechModel(id) == speech) {
				filtered.add(id);
			}
		}
		return filtered;
	}

	public static boolean isSpeechModel(String id) {
		String lower = id.toLowerCase();
		return lower.contains("whisper") || lower.contains("transcribe")
				|| lower.contains("voxtral") || lower.contains("speech");
	}

	public static List<String> speechModels(String endpoint, String apiKey) {
		List<String> speech = new ArrayList<>();
		for (String id : refresh(endpoint, apiKey)) {
			if (isSpeechModel(id)) {
				speech.add(id);
			}
		}
		return speech;
	}

	public static List<String> chatModels(String endpoint, String apiKey) {
		List<String> chat = new ArrayList<>();
		for (String id : refresh(endpoint, apiKey)) {
			String lower = id.toLowerCase();
			if (!isSpeechModel(id) && !lower.contains("tts") && !lower.contains("embed")
					&& !lower.contains("guard") && !lower.contains("rerank")) {
				chat.add(id);
			}
		}
		return chat;
	}
}
