package com.glimpse.talkingmobs.llm;

import com.glimpse.talkingmobs.config.Settings;
import com.glimpse.talkingmobs.util.Trace;
import com.google.gson.JsonArray;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public class AgentLoop {
	public interface ToolBox {
		String see();

		String scan();

		String recall(String topic);

		String listen();

		String inspect(String who);

		String wares();

		String places();

		String act(List<Dialogue.Act> actions);
	}

	public record Outcome(String speech, List<Dialogue.Act> actions,
			long promptTokens, long completionTokens) {
	}

	public static Outcome run(Settings config, JsonArray conversation, ToolBox tools,
			Consumer<String> onPartial) {
		long promptTokens = 0;
		long completionTokens = 0;
		int maxSteps = Math.max(1, config.agentSteps);

		for (int step = 1; step <= maxSteps; step++) {
			boolean last = step == maxSteps;
			if (last && step > 1) {
				LlmClient.urge(conversation,
						"There is no more time to look about or think. Answer them now, in words.");
			}
			LlmClient.Completion completion = LlmClient.replyStreaming(config, conversation, onPartial);
			promptTokens += completion.promptTokens();
			completionTokens += completion.completionTokens();

			Trace.say("step " + step + " raw", completion.text());
			Dialogue.Reply reply = Dialogue.parse(completion.text());
			List<Dialogue.Act> lookups = new ArrayList<>();
			List<Dialogue.Act> actions = new ArrayList<>();
			for (Dialogue.Act act : reply.acts()) {
				if (Dialogue.isTool(act.verb())) {
					lookups.add(act);
				} else {
					actions.add(act);
				}
			}

			if (lookups.isEmpty() || last) {
				// This is the answer, so carry out what it decided and see how it went.
				String went = actions.isEmpty() ? "" : tools.act(actions);
				if (!actions.isEmpty()) {
					Trace.say("did " + actions + (went.isBlank() ? "" : " -> " + went));
				}
				if (went.isBlank() || last) {
					return new Outcome(reply.speech(), actions, promptTokens, completionTokens);
				}
				LlmClient.addAssistant(conversation, completion.text());
				LlmClient.addToolResult(conversation, went
						+ "Tell them the truth about that now, in one short line.", null);
				onPartial.accept("");
				continue;
			}

			LlmClient.addAssistant(conversation, completion.text());
			String image = null;
			boolean askedPlaces = false;
			StringBuilder found = new StringBuilder();
			for (Dialogue.Act lookup : lookups) {
				switch (lookup.verb()) {
					case "see" -> {
						image = tools.see();
						found.append(image == null
								? "You try to look, but your eyes will not focus.\n"
								: "This is what you see before you.\n");
					}
					case "scan" -> found.append("Looking about, you make out: ")
							.append(tools.scan()).append("\n");
					case "recall" -> found.append("Thinking back, you remember: ")
							.append(tools.recall(lookup.value())).append("\n");
					case "listen" -> found.append("What you have heard lately: ")
							.append(tools.listen()).append("\n");
					case "inspect" -> found.append("Looking closer, you notice: ")
							.append(tools.inspect(lookup.value())).append("\n");
					case "wares" -> found.append("What you have to trade: ")
							.append(tools.wares()).append("\n");
					case "places" -> {
						askedPlaces = true;
						found.append("Places you know, and where they lie: ")
								.append(tools.places()).append("\n");
					}
					default -> {
					}
				}
			}
			Trace.say("looked up " + lookups + ", found", found.toString());
			found.append(askedPlaces
					? "Now either <goto> one of those, spelled exactly as it is written above, "
							+ "or tell them plainly that you know nowhere like the place they "
							+ "asked for. Say it in the same reply."
					: "Now answer them.");
			LlmClient.addToolResult(conversation, found.toString(), image);

			onPartial.accept("");
		}

		throw new IllegalStateException("agent loop ended without an answer");
	}
}
