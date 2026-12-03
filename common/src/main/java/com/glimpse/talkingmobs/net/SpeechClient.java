package com.glimpse.talkingmobs.net;

import com.glimpse.talkingmobs.config.Settings;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

public class SpeechClient {
	public static class SpeechException extends RuntimeException {
		public SpeechException(String message) {
			super(message);
		}
	}

	public static String transcribe(Settings settings, Path wav) {
		if (settings.usesGlimpseCli()) {
			return GlimpseCli.transcribe(wav, settings.speechModel, settings.speechLanguage);
		}
		return extractText(post(settings, wav).body());
	}

	private static HttpResponse<String> post(Settings settings, Path wav) {
		String key = settings.speechKey();
		String boundary = "talkingmobs" + System.nanoTime();

		byte[] body;
		try {
			body = multipart(boundary, Files.readAllBytes(wav), wav.getFileName().toString(),
					settings.speechModel, settings.speechLanguage);
		} catch (IOException err) {
			throw new SpeechException("Could not read the recording: " + err.getMessage());
		}

		HttpRequest request = Http.request(settings.speechEndpoint, "/audio/transcriptions", key)
				.timeout(Duration.ofSeconds(30))
				.header("Content-Type", "multipart/form-data; boundary=" + boundary)
				.POST(HttpRequest.BodyPublishers.ofByteArray(body))
				.build();

		HttpResponse<String> response;
		try {
			response = Http.send(request, HttpResponse.BodyHandlers.ofString());
		} catch (IOException | InterruptedException err) {
			if (err instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			throw new SpeechException(settings.isGlimpse()
					? "Can't reach the Glimpse API: "
							+ Http.unreachable(settings.speechEndpoint, err)
							+ ". Start it with \"glimpse api start\", or switch listening to "
							+ "Glimpse in /tmob, which needs no server."
					: "Can't hear you: " + Http.unreachable(settings.speechEndpoint, err));
		}

		if (response.statusCode() >= 400) {
			throw new SpeechException(settings.isGlimpse() && response.statusCode() == 401
					? "Glimpse rejected the request. Its API server needs an active licence."
					: "Speech endpoint: " + Http.rejected(response.statusCode(), response.body(),
							!key.isEmpty()));
		}
		return response;
	}

	private static String extractText(String body) {
		try {
			JsonObject json = JsonParser.parseString(body).getAsJsonObject();
			if (json.has("text")) {
				return json.get("text").getAsString().trim();
			}
		} catch (RuntimeException err) {
			return body.trim();
		}
		return body.trim();
	}

	private static byte[] multipart(String boundary, byte[] wav, String filename, String model,
			String language) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		if (model != null && !model.isBlank()) {
			field(out, boundary, "model", model);
		}
		if (language != null && !language.isBlank()) {
			field(out, boundary, "language", language);
		}
		field(out, boundary, "response_format", "json");

		out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
		out.write(("Content-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"\r\n")
				.getBytes(StandardCharsets.UTF_8));
		out.write("Content-Type: audio/wav\r\n\r\n".getBytes(StandardCharsets.UTF_8));
		out.write(wav);
		out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
		return out.toByteArray();
	}

	private static void field(ByteArrayOutputStream out, String boundary, String name, String value)
			throws IOException {
		out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
		out.write(("Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n")
				.getBytes(StandardCharsets.UTF_8));
		out.write(value.getBytes(StandardCharsets.UTF_8));
		out.write("\r\n".getBytes(StandardCharsets.UTF_8));
	}
}
