package com.glimpse.talkingmobs.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

// A record of what a mob heard, thought and did, written where it can be found and
// sent on. Off unless asked for: it holds everything you said out loud.
public final class Trace {
	private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");
	private static final long MAX_BYTES = 4_000_000;
	private static final int SNIP = 500;

	private static Path file;
	private static volatile boolean enabled;

	private Trace() {
	}

	public static void to(Path path) {
		file = path;
	}

	public static Path where() {
		return file;
	}

	public static void enabled(boolean on) {
		enabled = on;
	}

	public static boolean on() {
		return file != null && enabled;
	}

	public static void say(String line) {
		if (on()) {
			write(line);
		}
	}

	public static void say(String label, String body) {
		if (on()) {
			write(label + ": " + snip(body));
		}
	}

	private static String snip(String text) {
		if (text == null) {
			return "(nothing)";
		}
		String flat = text.replace("\n", "\\n");
		return flat.length() <= SNIP ? flat : flat.substring(0, SNIP) + "...[" + flat.length() + "]";
	}

	private static synchronized void write(String line) {
		try {
			Path parent = file.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			if (Files.exists(file) && Files.size(file) > MAX_BYTES) {
				Files.writeString(file, "", StandardCharsets.UTF_8,
						StandardOpenOption.TRUNCATE_EXISTING);
			}
			Files.writeString(file, LocalTime.now().format(CLOCK) + "  " + line + "\n",
					StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		} catch (IOException err) {
			// a broken log must never break a conversation
		}
	}
}
