package com.glimpse.talkingmobs.entity;

import com.glimpse.talkingmobs.llm.LlmClient;
import com.glimpse.talkingmobs.util.JsonStore;
import com.glimpse.talkingmobs.util.SavedFile;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

public class MemoryStore extends SavedFile {
	private static final String[] NAMES = {
			"John", "Marta", "Bram", "Elsie", "Tobias", "Nell", "Hank", "Ingrid",
			"Otto", "Prudence", "Silas", "Wren", "Cordelia", "Gus", "Hazel", "Bartholomew",
			"Ivy", "Rufus", "Agnes", "Mortimer", "June", "Clive", "Winnifred", "Dorian",
			"Peg", "Alfie", "Ruth", "Cyrus", "Nora", "Edwin", "Greta", "Lionel",
			"Maud", "Percy", "Verity", "Ambrose", "Sybil", "Horace", "Delia", "Barnaby",
			"Iris", "Fergus", "Opal", "Reginald", "Beatrix", "Jasper", "Willa", "Osric",
			"Constance", "Merle", "Tibby", "Roland", "Esme", "Wilbur", "Fenn", "Marigold",
			"Crispin", "Lettie", "Abel", "Rosalind", "Hollis", "Dot", "Ned", "Philippa"
	};

	public static class Conversation {
		public List<StoredTurn> turns = new ArrayList<>();
		public List<StoredTurn> archive = new ArrayList<>();
		public int exchanges;
		public int grievances;
	}

	public static class StoredTurn {
		public String role;
		public String content;

		public StoredTurn() {
		}

		public StoredTurn(String role, String content) {
			this.role = role;
			this.content = content;
		}
	}

	private static final int ARCHIVE_LIMIT = 200;

	private Map<String, Conversation> conversations = new ConcurrentHashMap<>();

	public static String seedName(UUID uuid) {
		Random random = new Random(uuid.getMostSignificantBits() ^ uuid.getLeastSignificantBits());
		return NAMES[random.nextInt(NAMES.length)];
	}

	public synchronized List<LlmClient.Turn> history(UUID uuid) {
		Conversation conversation = conversations.get(uuid.toString());
		if (conversation == null) {
			return List.of();
		}
		List<LlmClient.Turn> turns = new ArrayList<>(conversation.turns.size());
		for (StoredTurn stored : conversation.turns) {
			turns.add(new LlmClient.Turn(stored.role, stored.content));
		}
		return turns;
	}

	public void applyRelationship(EntityContext context) {
		Conversation conversation = conversations.get(context.uuid.toString());
		if (conversation == null) {
			context.put("acquaintance", "you have never met this player before");
			return;
		}
		if (conversation.exchanges == 1) {
			context.put("acquaintance", "you have spoken with this player once before");
		} else if (conversation.exchanges > 1) {
			context.put("acquaintance",
					"you have spoken with this player " + conversation.exchanges + " times before");
		}
		if (conversation.grievances == 1) {
			context.put("history of harm", "this player has struck you before");
		} else if (conversation.grievances > 1) {
			context.put("history of harm",
					"this player has struck you on " + conversation.grievances + " separate occasions");
		}
	}

	public synchronized void noteGrievance(UUID uuid) {
		conversations.computeIfAbsent(uuid.toString(), key -> new Conversation()).grievances++;
		save();
	}

	public synchronized void record(UUID uuid, String userMessage, String reply, int maxTurns) {
		Conversation conversation = conversations.computeIfAbsent(uuid.toString(), key -> new Conversation());
		conversation.exchanges++;
		if (conversation.archive == null) {
			conversation.archive = new ArrayList<>();
		}
		conversation.archive.add(new StoredTurn("user", userMessage));
		conversation.archive.add(new StoredTurn("assistant", reply));
		while (conversation.archive.size() > ARCHIVE_LIMIT) {
			conversation.archive.remove(0);
		}
		conversation.turns.add(new StoredTurn("user", userMessage));
		conversation.turns.add(new StoredTurn("assistant", reply));

		while (conversation.turns.size() > maxTurns * 2) {
			conversation.turns.remove(0);
		}
		save();
	}

	public synchronized String recall(UUID uuid, String topic) {
		Conversation conversation = conversations.get(uuid.toString());
		if (conversation == null || conversation.archive == null || conversation.archive.isEmpty()) {
			return "nothing at all; this is the first you have spoken";
		}
		String needle = topic == null ? "" : topic.toLowerCase().trim();
		List<String> hits = new ArrayList<>();
		for (int index = conversation.archive.size() - 1; index >= 0 && hits.size() < 4; index--) {
			StoredTurn turn = conversation.archive.get(index);
			if (turn.content == null || (!needle.isEmpty() && !turn.content.toLowerCase().contains(needle))) {
				continue;
			}
			hits.add(("user".equals(turn.role) ? "they said: " : "you said: ") + turn.content);
		}
		if (hits.isEmpty()) {
			return "nothing about that comes to mind";
		}
		java.util.Collections.reverse(hits);
		return String.join("; ", hits);
	}

	public boolean knows(UUID uuid) {
		Conversation conversation = conversations.get(uuid.toString());
		return conversation != null && conversation.exchanges > 0;
	}

	public synchronized void forget(UUID uuid) {
		conversations.remove(uuid.toString());
		save();
	}

	public synchronized void forgetAll() {
		conversations.clear();
		save();
	}

	public int knownEntities() {
		return conversations.size();
	}

	public static MemoryStore load(Path file) {
		MemoryStore store = JsonStore.load(file, MemoryStore.class, MemoryStore::new);
		if (store.conversations == null) {
			store.conversations = new ConcurrentHashMap<>();
		}
		store.boundTo(file);
		return store;
	}
}
