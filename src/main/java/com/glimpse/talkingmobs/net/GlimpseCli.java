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
			JsonArray models = json.getAsJsonArray("models");
			for (JsonElement element : models) {
				JsonObject model = element.getAsJsonObject();
				boolean installed = model.has("installed") && model.get("installed").getAsBoolean();
				boolean remote = model.has("remote") && model.get("remote").getAsBoolean();
				if (installed && !remote && model.has("key")) {
					keys.add(model.get("key").getAsString());
				}
			}
		} catch (RuntimeException err) {
		}
		return keys;
	}

	public static String defaultModel() {
		List<String> models = models();
		return models.isEmpty() ? null : models.get(0);
	}

	private static String run(List<String> command) {
		Process process = null;
		try {
			process = new ProcessBuilder(command).redirectErrorStream(false).start();
			Process reading = process;
			CompletableFuture<byte[]> output =
					CompletableFuture.supplyAsync(() -> drain(reading.getInputStream()));
			if (!process.waitFor(5, TimeUnit.SECONDS)) {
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
