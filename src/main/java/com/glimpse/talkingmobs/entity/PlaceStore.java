package com.glimpse.talkingmobs.entity;

import com.glimpse.talkingmobs.util.JsonStore;
import com.glimpse.talkingmobs.util.SavedFile;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

public class PlaceStore extends SavedFile {
	private static final int MAX_PLACES = 32;

	public static class Place {
		public double x;
		public double y;
		public double z;

		Place() {
		}

		Place(double x, double y, double z) {
			this.x = x;
			this.y = y;
			this.z = z;
		}
	}

	public Map<String, Place> places = new LinkedHashMap<>();

	public static PlaceStore load(Path file) {
		PlaceStore store = JsonStore.load(file, PlaceStore.class, PlaceStore::new);
		if (store.places == null) {
			store.places = new LinkedHashMap<>();
		}
		store.boundTo(file);
		return store;
	}

	public synchronized void remember(String name, double x, double y, double z) {
		String key = normalise(name);
		if (key.isEmpty()) {
			return;
		}
		places.put(key, new Place(x, y, z));
		while (places.size() > MAX_PLACES) {
			String oldest = places.keySet().iterator().next();
			places.remove(oldest);
		}
		save();
	}

	public synchronized Place find(String name) {
		String key = normalise(name);
		if (key.isEmpty()) {
			return null;
		}
		Place exact = places.get(key);
		if (exact != null) {
			return exact;
		}

		for (Map.Entry<String, Place> entry : places.entrySet()) {
			if (entry.getKey().contains(key) || key.contains(entry.getKey())) {
				return entry.getValue();
			}
		}
		return null;
	}

	public synchronized Set<String> names() {
		return new LinkedHashSet<>(places.keySet());
	}

	public synchronized void clear() {
		places.clear();
		save();
	}

	private static String normalise(String name) {
		return name == null ? "" : name.trim().toLowerCase().replaceAll("^(the|a)\\s+", "");
	}
}
