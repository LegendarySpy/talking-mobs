package com.glimpse.talkingmobs.llm;

import com.glimpse.talkingmobs.config.Settings;
import com.glimpse.talkingmobs.net.Http;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class LlmClient {
	private static final String[] OPTIONAL = {"reasoning_effort", "stream_options", "temperature"};
	private static final Set<String> UNSUPPORTED = ConcurrentHashMap.newKeySet();

	private static boolean supports(String endpoint, String param) {
		return !UNSUPPORTED.contains(Http.base(endpoint) + " " + param);
	}

	private static void refuses(String endpoint, String param) {
		UNSUPPORTED.add(Http.base(endpoint) + " " + param);
	}

	private static String offending(String body) {
		String lower = body == null ? "" : body.toLowerCase();
		for (String param : OPTIONAL) {
			if (lower.contains(param)) {
				return param;
			}
		}
		return null;
	}

	public record Completion(String text, long promptTokens, long completionTokens) {
	}

	public record Turn(String role, String content) {
	}

	public static class LlmException extends RuntimeException {
		public LlmException(String message) {
			super(message);
		}
	}

	public static JsonArray messages(String systemPrompt, List<Turn> history,
			String userMessage, String imageBase64) {
		JsonArray messages = new JsonArray();
		messages.add(textMessage("system", systemPrompt));
		for (Turn turn : history) {
			messages.add(textMessage(turn.role(), turn.content()));
		}
		messages.add(imageBase64 == null
				? textMessage("user", userMessage)
				: visionMessage(userMessage, imageBase64));
		return messages;
	}

	public static void addAssistant(JsonArray messages, String content) {
		messages.add(textMessage("assistant", content));
	}

	public static void urge(JsonArray messages, String content) {
		JsonObject last = messages.isEmpty()
				? null
				: messages.get(messages.size() - 1).getAsJsonObject();
		if (last == null || !"user".equals(last.get("role").getAsString())) {
			messages.add(textMessage("user", content));
			return;
		}
		JsonElement carried = last.get("content");
		if (carried.isJsonPrimitive()) {
			last.addProperty("content", carried.getAsString() + "\n" + content);
			return;
		}
		if (carried.isJsonArray()) {
			JsonObject part = new JsonObject();
			part.addProperty("type", "text");
			part.addProperty("text", content);
			carried.getAsJsonArray().add(part);
			return;
		}
		messages.add(textMessage("user", content));
	}

	public static void addToolResult(JsonArray messages, String content, String imageBase64) {
		messages.add(imageBase64 == null
				? textMessage("user", content)
				: visionMessage(content, imageBase64));
	}

	public static Completion replyStreaming(Settings settings, JsonArray conversation,
			Consumer<String> onPartial) {
		HttpResponse<Stream<String>> response = null;
		// On a 400 naming an optional param, drop it and retry without it.
		for (int attempt = 0; attempt < OPTIONAL.length + 1; attempt++) {
			JsonObject payload = basePayload(settings, conversation);
			payload.addProperty("stream", true);
			if (supports(settings.llmEndpoint, "stream_options")) {
				JsonObject streamOptions = new JsonObject();
				streamOptions.addProperty("include_usage", true);
				payload.add("stream_options", streamOptions);
			}

			response = post(settings, payload, HttpResponse.BodyHandlers.ofLines(),
					Duration.ofSeconds(120), "text/event-stream");
			if (response.statusCode() != 400) {
				break;
			}
			String body = response.body().limit(10).collect(Collectors.joining(" "));
			String param = offending(body);
			if (param == null || !supports(settings.llmEndpoint, param)) {
				throw new LlmException("The model endpoint: "
						+ Http.rejected(400, body, !settings.llmKey().isEmpty()));
			}
			refuses(settings.llmEndpoint, param);
		}

		if (response.statusCode() >= 400) {
			String body = response.body().limit(5).collect(Collectors.joining(" "));
			throw new LlmException("The model endpoint: "
					+ Http.rejected(response.statusCode(), body, !settings.llmKey().isEmpty()));
		}

		StringBuilder raw = new StringBuilder();
		String[] shown = {""};
		long[] usage = {0, 0};
		boolean[] thought = {false};
		try (Stream<String> lines = response.body()) {
			lines.forEach(line -> {
				if (!line.startsWith("data:")) {
					return;
				}
				String data = line.substring(5).trim();
				if (data.isEmpty() || "[DONE]".equals(data)) {
					return;
				}
				readUsage(data, usage);
				thought[0] |= data.contains("\"reasoning_content\":\"") || data.contains("\"reasoning\":\"");
				String piece = deltaContent(data);
				if (piece.isEmpty()) {
					return;
				}
				raw.append(piece);

				String visible = speakable(raw.toString());
				if (!visible.equals(shown[0])) {
					shown[0] = visible;
					onPartial.accept(visible);
				}
			});
		}

		String text = speakable(raw.toString());
		if (text.isBlank()) {
			throw new LlmException(raw.isEmpty() && !thought[0]
					? "empty reply"
					: "all thinking, no reply. try /tmob set reasoning none, or raise /tmob set tokens");
		}
		return new Completion(text, usage[0], usage[1]);
	}

	public static Completion complete(Settings settings, String userMessage) {
		JsonArray messages = new JsonArray();
		messages.add(textMessage("user", userMessage));
		JsonObject payload = basePayload(settings, messages);

		HttpResponse<String> response = post(settings, payload,
				HttpResponse.BodyHandlers.ofString(), Duration.ofSeconds(30), "application/json");
		if (response.statusCode() >= 400) {
			throw new LlmException(Http.rejected(response.statusCode(), response.body(),
					!settings.llmKey().isEmpty()));
		}
		try {
			JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
			JsonElement content = json.getAsJsonArray("choices").get(0).getAsJsonObject()
					.getAsJsonObject("message").get("content");
			String text = content == null || content.isJsonNull() ? "" : content.getAsString();
			long[] usage = {0, 0};
			readUsage(response.body(), usage);
			return new Completion(speakable(text), usage[0], usage[1]);
		} catch (RuntimeException err) {
			throw new LlmException("the reply was not in the expected shape: "
					+ Http.brief(response.body()));
		}
	}

	private static <T> HttpResponse<T> post(Settings settings, JsonObject payload,
			HttpResponse.BodyHandler<T> handler, Duration timeout, String accept) {
		HttpRequest request = Http.request(settings.llmEndpoint, "/chat/completions", settings.llmKey())
				.timeout(timeout)
				.header("Content-Type", "application/json")
				.header("Accept", accept)
				.POST(HttpRequest.BodyPublishers.ofString(payload.toString(), StandardCharsets.UTF_8))
				.build();
		try {
			return Http.send(request, handler);
		} catch (IOException | InterruptedException err) {
			if (err instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			throw new LlmException("Can't reach the model: "
					+ Http.unreachable(settings.llmEndpoint, err));
		}
	}

	private static void readUsage(String data, long[] usage) {
		try {
			JsonObject json = JsonParser.parseString(data).getAsJsonObject();
			if (!json.has("usage") || json.get("usage").isJsonNull()) {
				return;
			}
			JsonObject used = json.getAsJsonObject("usage");
			if (used.has("prompt_tokens")) {
				usage[0] = used.get("prompt_tokens").getAsLong();
			}
			if (used.has("completion_tokens")) {
				usage[1] = used.get("completion_tokens").getAsLong();
			}
		} catch (RuntimeException ignored) {
		}
	}

	private static String deltaContent(String data) {
		try {
			JsonObject json = JsonParser.parseString(data).getAsJsonObject();
			JsonObject delta = json.getAsJsonArray("choices").get(0).getAsJsonObject()
					.getAsJsonObject("delta");
			if (delta != null && delta.has("content") && !delta.get("content").isJsonNull()) {
				return delta.get("content").getAsString();
			}
		} catch (RuntimeException err) {
		}
		return "";
	}

	private static JsonObject basePayload(Settings settings, JsonArray messages) {
		JsonObject payload = new JsonObject();
		if (!settings.llmModel.isBlank()) {
			payload.addProperty("model", settings.llmModel);
		}
		payload.add("messages", messages);
		payload.addProperty("max_tokens", settings.llmMaxTokens);
		if (!settings.llmReasoningEffort.isBlank() && !settings.llmReasoningEffort.equals("default")
				&& supports(settings.llmEndpoint, "reasoning_effort")) {
			payload.addProperty("reasoning_effort", settings.llmReasoningEffort);
		}
		if (supports(settings.llmEndpoint, "temperature")) {
			payload.addProperty("temperature", settings.llmTemperature);
		}
		return payload;
	}

	static String speakable(String raw) {
		if (raw == null) {
			return "";
		}
		return raw.replaceAll("(?is)<think(ing)?>.*?</think(ing)?>", "")
				.replaceAll("(?is)<think(ing)?>.*$", "")
				.trim();
	}

	private static JsonObject textMessage(String role, String content) {
		JsonObject message = new JsonObject();
		message.addProperty("role", role);
		message.addProperty("content", content);
		return message;
	}

	private static JsonObject visionMessage(String text, String imageBase64) {
		JsonArray parts = new JsonArray();

		JsonObject textPart = new JsonObject();
		textPart.addProperty("type", "text");
		textPart.addProperty("text", text);
		parts.add(textPart);

		JsonObject url = new JsonObject();
		url.addProperty("url", "data:image/png;base64," + imageBase64);
		JsonObject imagePart = new JsonObject();
		imagePart.addProperty("type", "image_url");
		imagePart.add("image_url", url);
		parts.add(imagePart);

		JsonObject message = new JsonObject();
		message.addProperty("role", "user");
		message.add("content", parts);
		return message;
	}
}
