package com.glimpse.talkingmobs.llm;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Dialogue {
	private static final java.util.Set<String> TOOLS = java.util.Set.of("see", "scan", "recall", "listen", "inspect", "wares");

	public static final String VERBS =
			"follow|stay|approach|flee|look|emote|name|attack|sit|stand|jump|befriend|goto|remember"
					+ "|see|scan|recall|listen|inspect|wares";

	public static boolean isTool(String verb) {
		return TOOLS.contains(verb);
	}

	private static final Pattern SAY =
			Pattern.compile("<say>(.*?)(?:</say>|$)", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

	private static final Pattern ACTION = Pattern.compile(
			"<(" + VERBS + ")\\s*/?>(?:\\s*([^<]*?)\\s*</\\1\\s*>)?",
			Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

	private static final Pattern ANY_TAG = Pattern.compile("<[^>]*>");
	private static final Pattern PARTIAL_TAG = Pattern.compile("<[^>]*$");

	public record Act(String verb, String value) {
	}

	public record Reply(String speech, List<Act> acts) {
	}

	public static Reply parse(String raw) {
		if (raw == null || raw.isBlank()) {
			return new Reply("", List.of());
		}

		List<Act> acts = new ArrayList<>();
		Matcher action = ACTION.matcher(raw);
		while (action.find()) {
			String value = action.group(2) == null ? "" : action.group(2).trim();
			acts.add(new Act(action.group(1).toLowerCase(), value));
		}

		String speech;
		Matcher say = SAY.matcher(raw);
		if (say.find()) {
			speech = say.group(1);
		} else {
			speech = ACTION.matcher(raw).replaceAll(" ");
		}
		return new Reply(clean(speech), List.copyOf(acts));
	}

	public static String streaming(String partial) {
		if (partial == null || partial.isBlank()) {
			return "";
		}
		Matcher say = SAY.matcher(partial);
		if (say.find()) {
			return clean(say.group(1));
		}
		int firstTag = partial.indexOf('<');
		return clean(firstTag >= 0 ? partial.substring(0, firstTag) : partial);
	}

	private static String clean(String text) {
		String cleaned = PARTIAL_TAG.matcher(text).replaceAll("");
		cleaned = ANY_TAG.matcher(cleaned).replaceAll("");
		cleaned = cleaned.replaceAll("\\s*\\R\\s*", " ").trim();
		if (cleaned.length() > 1 && cleaned.startsWith("\"") && cleaned.endsWith("\"")) {
			cleaned = cleaned.substring(1, cleaned.length() - 1).trim();
		}
		return cleaned;
	}
}
