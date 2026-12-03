package com.glimpse.talkingmobs.harness;

import com.glimpse.talkingmobs.entity.EntityContext;
import com.glimpse.talkingmobs.llm.AgentLoop;
import com.glimpse.talkingmobs.llm.Dialogue;
import com.glimpse.talkingmobs.llm.LlmClient;
import com.glimpse.talkingmobs.llm.PromptBuilder;
import com.google.gson.Gson;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

public class Scenario {
	public String name;
	public String note = "";
	public Mob mob = new Mob();
	public Abilities can = new Abilities();
	public List<String> places = new ArrayList<>();
	public List<Line> history = new ArrayList<>();
	public World world = new World();
	public String say;
	public Expect expect = new Expect();

	public static class Mob {
		public String typeId = "minecraft:villager";
		public String typeName = "villager";
		public String customName;
		public String seedName = "Ambrose";
		public Map<String, String> facts = new LinkedHashMap<>();
	}

	public static class Abilities {
		public boolean see = false;
		public boolean sense = true;
		public boolean act = true;
		public boolean trade = false;
	}

	public record Line(String role, String content) {
	}

	public static class World {
		public String scan = "nothing much, just the player";
		public String listen = "nothing worth repeating";
		public String wares = "you have nothing to trade";
		public String places = "you know of nowhere in particular";
		public Map<String, String> recall = new LinkedHashMap<>();
		public Map<String, String> inspect = new LinkedHashMap<>();
		public Map<String, String> refuse = new LinkedHashMap<>();
	}

	public static class Expect {
		public List<String> lookups = new ArrayList<>();
		public List<String> actions = new ArrayList<>();
		public List<String> forbidActions = new ArrayList<>();
		public List<String> mentions = new ArrayList<>();
		public List<String> forbid = new ArrayList<>();
	}

	public static List<Scenario> loadAll(Path dir) throws IOException {
		Gson gson = new Gson();
		List<Scenario> found = new ArrayList<>();
		try (Stream<Path> files = Files.list(dir)) {
			for (Path file : files.filter(f -> f.toString().endsWith(".json")).sorted().toList()) {
				Scenario scenario = gson.fromJson(Files.readString(file), Scenario.class);
				if (scenario.name == null) {
					scenario.name = file.getFileName().toString().replace(".json", "");
				}
				found.add(scenario);
			}
		}
		return found;
	}

	public EntityContext context() {
		EntityContext context = new EntityContext();
		context.uuid = UUID.nameUUIDFromBytes(name.getBytes());
		context.typeId = mob.typeId;
		context.typeName = mob.typeName;
		context.customName = mob.customName;
		context.seedName = mob.seedName;
		mob.facts.forEach(context::put);
		return context;
	}

	public String systemPrompt() {
		return PromptBuilder.system(context(),
				new PromptBuilder.Abilities(can.see, can.sense, can.act, can.trade), places);
	}

	public List<LlmClient.Turn> turns() {
		return history.stream().map(line -> new LlmClient.Turn(line.role(), line.content())).toList();
	}

	public Tools tools() {
		return new Tools(world);
	}

	public static class Tools implements AgentLoop.ToolBox {
		private final World world;
		final List<String> looked = new ArrayList<>();
		final List<Dialogue.Act> did = new ArrayList<>();

		Tools(World world) {
			this.world = world;
		}

		private static String lookup(Map<String, String> table, String key, String otherwise) {
			String lower = key == null ? "" : key.toLowerCase();
			for (Map.Entry<String, String> entry : table.entrySet()) {
				if (lower.contains(entry.getKey().toLowerCase())) {
					return entry.getValue();
				}
			}
			return table.getOrDefault("*", otherwise);
		}

		@Override
		public String see() {
			looked.add("see");
			return null;
		}

		@Override
		public String scan() {
			looked.add("scan");
			return world.scan;
		}

		@Override
		public String recall(String topic) {
			looked.add("recall");
			return lookup(world.recall, topic, "nothing comes to mind");
		}

		@Override
		public String listen() {
			looked.add("listen");
			return world.listen;
		}

		@Override
		public String inspect(String who) {
			looked.add("inspect");
			return lookup(world.inspect, who, "you cannot make them out");
		}

		@Override
		public String wares() {
			looked.add("wares");
			return world.wares;
		}

		@Override
		public String places() {
			looked.add("places");
			return world.places;
		}

		@Override
		public String act(List<Dialogue.Act> actions) {
			did.addAll(actions);
			StringBuilder went = new StringBuilder();
			for (Dialogue.Act act : actions) {
				String refusal = world.refuse.get(act.verb());
				if (refusal != null) {
					went.append(refusal).append("\n");
				}
			}
			return went.toString();
		}
	}
}
