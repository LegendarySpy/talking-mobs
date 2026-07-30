package com.glimpse.talkingmobs.entity;

import com.glimpse.talkingmobs.util.JsonStore;
import com.glimpse.talkingmobs.util.SavedFile;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class GossipStore extends SavedFile {
	private static final long REMEMBER_MILLIS = 20 * 60 * 1000L;
	private static final double EARSHOT = 64.0;
	private static final int MAX_ENTRIES = 200;
	private static final int MAX_QUOTED = 3;

	public static class Entry {
		public String source;
		public String about;
		public double x;
		public double y;
		public double z;
		public long at;

		Entry() {
		}

		Entry(String source, String about, double x, double y, double z, long at) {
			this.source = source;
			this.about = about;
			this.x = x;
			this.y = y;
			this.z = z;
			this.at = at;
		}
	}

	public List<Entry> entries = new ArrayList<>();

	public static GossipStore load(Path file) {
		GossipStore store = JsonStore.load(file, GossipStore.class, GossipStore::new);
		if (store.entries == null) {
			store.entries = new ArrayList<>();
		}
		store.boundTo(file);
		store.prune();
		return store;
	}

	public synchronized void record(UUID source, String about, double x, double y, double z) {
		entries.add(new Entry(source.toString(), about, x, y, z, System.currentTimeMillis()));
		prune();
		save();
	}

	public synchronized void describe(EntityContext context, double x, double y, double z) {
		long cutoff = System.currentTimeMillis() - REMEMBER_MILLIS;
		List<String> heard = new ArrayList<>();

		for (int index = entries.size() - 1; index >= 0 && heard.size() < MAX_QUOTED; index--) {
			Entry entry = entries.get(index);
			if (entry.at < cutoff || entry.source.equals(context.uuid.toString())) {
				continue;
			}
			double dx = entry.x - x;
			double dy = entry.y - y;
			double dz = entry.z - z;
			if (dx * dx + dy * dy + dz * dz > EARSHOT * EARSHOT) {
				continue;
			}
			if (!heard.contains(entry.about)) {
				heard.add(entry.about);
			}
		}

		if (!heard.isEmpty()) {
			context.put("word going around", String.join("; ", heard));
		}
	}

	public void overheard(UUID speaker, String listenerKind, String said, double x, double y, double z) {
		if (said == null || said.isBlank()) {
			return;
		}
		String quote = said.length() > 90 ? said.substring(0, 90).trim() + "..." : said.trim();
		record(speaker, "you heard this player say to a " + listenerKind + ": \"" + quote + "\"", x, y, z);
	}

	public synchronized String recent(UUID self, double x, double y, double z) {
		EntityContext scratch = new EntityContext();
		scratch.uuid = self;
		describe(scratch, x, y, z);
		String heard = scratch.facts.get("word going around");
		return heard == null ? "nothing worth repeating" : heard;
	}

	public synchronized int size() {
		return entries.size();
	}

	public synchronized void clear() {
		entries.clear();
		save();
	}

	private synchronized void prune() {
		long cutoff = System.currentTimeMillis() - REMEMBER_MILLIS;
		entries.removeIf(entry -> entry.at < cutoff);
		while (entries.size() > MAX_ENTRIES) {
			entries.remove(0);
		}
	}
}
