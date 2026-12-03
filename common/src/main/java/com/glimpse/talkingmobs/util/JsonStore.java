package com.glimpse.talkingmobs.util;

import com.glimpse.talkingmobs.TalkingMobs;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Supplier;

public final class JsonStore {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private JsonStore() {
	}

	public static <T> T load(Path file, Class<T> type, Supplier<T> empty) {
		if (Files.exists(file)) {
			try {
				T loaded = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), type);
				if (loaded != null) {
					return loaded;
				}
			} catch (IOException | RuntimeException err) {
				TalkingMobs.LOG.warn("{} is unreadable, starting it over", file.getFileName(), err);
			}
		}
		return empty.get();
	}

	public static void save(Path file, Object value) {
		try {
			Path parent = file.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			Files.writeString(file, GSON.toJson(value), StandardCharsets.UTF_8);
		} catch (IOException err) {
			throw new RuntimeException("Could not write " + file, err);
		}
	}
}
