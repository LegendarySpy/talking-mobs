package com.glimpse.talkingmobs.net;

import com.glimpse.talkingmobs.TalkingMobs;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.TimeUnit;

public class GlimpseCli {
	private static final String[] CANDIDATES = {
			System.getProperty("user.home") + "/.local/bin/glimpse",
			"/usr/local/bin/glimpse",
			"/opt/homebrew/bin/glimpse",
			"C:\\Program Files\\Glimpse\\glimpse.exe"
	};

	private static String resolved;
	private static boolean resolveAttempted;

	public static synchronized String path() {
		if (resolveAttempted) {
			return resolved;
		}
		resolveAttempted = true;
		for (String candidate : CANDIDATES) {
			Path path = Paths.get(candidate);
			if (Files.exists(path)) {
				resolved = candidate;
				return resolved;
			}
		}

		if (run(List.of("glimpse", "--help")) != null) {
			resolved = "glimpse";
		}
		return resolved;
	}

	private static volatile List<String> cachedModels = List.of();
	private static volatile long cachedAt;
	private static final AtomicBoolean READING = new AtomicBoolean();

	public static List<String> cached() {
		return cachedModels;
	}

	public static void warm() {
		if (System.currentTimeMillis() - cachedAt < 60_000 || !READING.compareAndSet(false, true)) {
			return;
		}
		TalkingMobs.chore(() -> {
			try {
				models();
			} finally {
				READING.set(false);
			}
		});
	}

	public static List<String> models() {
		List<String> found = read();
		cachedModels = found;
		cachedAt = System.currentTimeMillis();
		return found;
	}

	public static String transcribe(Path wav, String model, String language) {
		String cli = path();
		if (cli == null) {
			throw new SpeechClient.SpeechException("Glimpse isn't installed. tryglimpse.cc");
		}
		String local = localModel(model);
		if (local == null) {
			throw new SpeechClient.SpeechException("no on-device speech model installed");
		}
		List<String> command = new ArrayList<>(List.of(cli, "transcribe",
				wav.toAbsolutePath().toString(), "--stdout", "--no-cleanup", "--json",
				"--model=" + local));
		if (language != null && !language.isBlank()) {
			command.add("--language=" + language);
		}
		String out = run(command, TRANSCRIBE_SECONDS);
		if (out == null) {
			throw new SpeechClient.SpeechException("Glimpse couldn't transcribe that");
		}
		return spoken(out);
	}

	private static String localModel(String wanted) {
		List<String> installed = cachedModels.isEmpty() ? models() : cachedModels;
		if (wanted != null && !wanted.isBlank() && installed.contains(wanted)) {
			return wanted;
		}
		return installed.isEmpty() ? null : installed.get(0);
	}

	private static String spoken(String out) {
		try {
			JsonObject json = JsonParser.parseString(out).getAsJsonObject();
			JsonArray files = json.getAsJsonArray("files");
			if (files != null && !files.isEmpty()) {
				JsonObject first = files.get(0).getAsJsonObject();
				if (first.has("text") && !first.get("text").isJsonNull()) {
					return first.get("text").getAsString().trim();
				}
			}
			if (json.has("error")) {
				throw new SpeechClient.SpeechException("Glimpse said: "
						+ Http.brief(json.get("error").toString()));
			}
		} catch (SpeechClient.SpeechException err) {
			throw err;
		} catch (RuntimeException err) {
			return out.trim();
		}
		return "";
	}

	private static volatile String active = "";

	// cachedModels is local models only, so anything else active means remote speech.
	public static boolean sendsAudioAway() {
		String chosen = active;
		return !chosen.isBlank() && !cachedModels.contains(chosen);
	}

	private static List<String> read() {
		List<String> keys = new ArrayList<>();
		String cli = path();
		if (cli == null) {
			return keys;
		}
		String out = run(List.of(cli, "model", "list", "--installed-only", "--json"));
		if (out == null) {
			return keys;
		}
		try {
			JsonObject json = JsonParser.parseString(out).getAsJsonObject();
			active = json.has("active") && !json.get("active").isJsonNull()
					? json.get("active").getAsString()
					: "";
			JsonArray models = json.getAsJsonArray("models");
			for (JsonElement element : models) {
				JsonObject model = element.getAsJsonObject();
				boolean installed = model.has("installed") && model.get("installed").getAsBoolean();
				boolean remote = model.has("remote") && model.get("remote").getAsBoolean();
				if (installed && !remote && model.has("key")) {
					keys.add(model.get("key").getAsString());
				}
			}
		} catch (RuntimeException ignored) {
		}
		return keys;
	}

	public static String defaultModel() {
		List<String> models = models();
		return models.isEmpty() ? null : models.get(0);
	}

	private static final int PROBE_SECONDS = 5;
	private static final int TRANSCRIBE_SECONDS = 60;

	private static String run(List<String> command) {
		return run(command, PROBE_SECONDS);
	}

	private static String run(List<String> command, int seconds) {
		Process process = null;
		try {
			process = new ProcessBuilder(command).redirectErrorStream(false).start();
			Process reading = process;
			CompletableFuture<byte[]> output =
					CompletableFuture.supplyAsync(() -> drain(reading.getInputStream()));
			if (!process.waitFor(seconds, TimeUnit.SECONDS)) {
				return null;
			}
			byte[] out = output.get(1, TimeUnit.SECONDS);
			return process.exitValue() != 0 || out == null
					? null
					: new String(out, StandardCharsets.UTF_8);
		} catch (InterruptedException err) {
			Thread.currentThread().interrupt();
			return null;
		} catch (Exception err) {
			return null;
		} finally {
			if (process != null && process.isAlive()) {
				process.destroyForcibly();
			}
		}
	}

	private static byte[] drain(InputStream stream) {
		try {
			return stream.readAllBytes();
		} catch (IOException err) {
			return null;
		}
	}
}
