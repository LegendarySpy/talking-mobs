package com.glimpse.talkingmobs.llm;

import com.glimpse.talkingmobs.util.JsonStore;
import com.glimpse.talkingmobs.util.SavedFile;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

public class TokenLedger extends SavedFile {
	public static class Totals {
		public long prompt;
		public long completion;
		public long calls;

		public long total() {
			return prompt + completion;
		}

		void add(long promptTokens, long completionTokens) {
			prompt += promptTokens;
			completion += completionTokens;
			calls++;
		}
	}

	public Map<String, Totals> worlds = new HashMap<>();

	private transient Totals session = new Totals();

	public Totals session() {
		if (session == null) {
			session = new Totals();
		}
		return session;
	}

	public Totals world(String worldId) {
		return worlds.computeIfAbsent(worldId, key -> new Totals());
	}

	public Totals allTime() {
		Totals all = new Totals();
		for (Totals totals : worlds.values()) {
			all.prompt += totals.prompt;
			all.completion += totals.completion;
			all.calls += totals.calls;
		}
		return all;
	}

	public void record(String worldId, long promptTokens, long completionTokens) {
		session().add(promptTokens, completionTokens);
		world(worldId).add(promptTokens, completionTokens);
		save();
	}

	public static TokenLedger load(Path file) {
		TokenLedger store = JsonStore.load(file, TokenLedger.class, TokenLedger::new);
		if (store.worlds == null) {
			store.worlds = new HashMap<>();
		}
		store.boundTo(file);
		return store;
	}
}
