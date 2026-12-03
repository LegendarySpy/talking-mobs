package com.glimpse.talkingmobs.entity;

import com.glimpse.talkingmobs.util.SavedFile;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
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
		PlaceStore store = open(file, PlaceStore.class, PlaceStore::new);
		if (store.places == null) {
			store.places = new LinkedHashMap<>();
		}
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

		// Score every name and take the best, so "the old farmhouse" still finds
		// "farmhouse" without anyone hardcoding a synonym.
		Place best = null;
		int bestScore = 0;
		for (Map.Entry<String, Place> entry : places.entrySet()) {
			int score = overlap(key, entry.getKey());
			if (score > bestScore) {
				bestScore = score;
				best = entry.getValue();
			}
		}
		return best;
	}

	private static int overlap(String asked, String known) {
		if (asked.contains(known) || known.contains(asked)) {
			return 100 + Math.min(asked.length(), known.length());
		}
		int shared = 0;
		for (String word : asked.split(" ")) {
			if (word.length() > 2 && known.contains(word)) {
				shared++;
			}
		}
		return shared * 10;
	}

	public synchronized Set<String> names() {
		return new LinkedHashSet<>(places.keySet());
	}

	public synchronized void clear() {
		places.clear();
		save();
	}

	// "your house", "my house" and "the house" are all the house.
	private static String normalise(String name) {
		if (name == null) {
			return "";
		}
		return name.trim().toLowerCase()
				.replaceAll("^(the|a|an|my|your|our|his|her|its)\\s+", "")
				.replaceAll("[^a-z0-9 ]", "")
				.replaceAll("\\s+", " ")
				.trim();
	}

	// What a mob gets back when it asks what it knows, so it can pick a real name
	// rather than guess at one.
	public synchronized String describe(double fromX, double fromZ) {
		if (places.isEmpty()) {
			return "nowhere yet; no one has named a place to you";
		}
		List<String> told = new ArrayList<>();
		for (Map.Entry<String, Place> entry : places.entrySet()) {
			Place place = entry.getValue();
			double dx = place.x - fromX;
			double dz = place.z - fromZ;
			long paces = Math.round(Math.sqrt(dx * dx + dz * dz));
			told.add(entry.getKey() + ", " + paces + " blocks " + bearing(dx, dz));
		}
		return String.join("; ", told);
	}

	public static String wayTo(Place place, double fromX, double fromZ) {
		double dx = place.x - fromX;
		double dz = place.z - fromZ;
		long paces = Math.round(Math.sqrt(dx * dx + dz * dz));
		return paces + " blocks " + bearing(dx, dz);
	}

	private static String bearing(double dx, double dz) {
		String[] points = {"east", "south east", "south", "south west",
				"west", "north west", "north", "north east"};
		double degrees = Math.toDegrees(Math.atan2(dz, dx));
		int index = (int) Math.round(((degrees % 360) + 360) % 360 / 45.0) % 8;
		return points[index];
	}
}
