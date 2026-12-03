package com.glimpse.talkingmobs.llm;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Dialogue {
	private static final java.util.Set<String> TOOLS = java.util.Set.of("see", "scan", "recall", "listen", "inspect", "wares", "places");

	// Words models reach for that are not in the list they were given. <stop/> in
	// particular: told to leave off an attack they announce it and invent the tag.
	private static final java.util.Map<String, String> ALIASES = java.util.Map.of(
			"stop", "stay",
			"halt", "stay",
			"cease", "stay",
			"calm", "stay",
			"wait", "stay",
			"come", "approach",
			"leave", "flee",
			"listen_to", "listen",
			"remember", "mark");

	public static final String VERBS =
			"follow|stay|approach|flee|look|emote|name|attack|sit|stand|jump|befriend|goto|remember|mark"
					+ "|see|scan|recall|listen|inspect|wares|places"
					+ "|stop|halt|cease|calm|wait|come|leave";

	public static boolean isTool(String verb) {
		return TOOLS.contains(verb);
	}

	private static String canonical(String verb) {
		String lower = verb.toLowerCase();
		return ALIASES.getOrDefault(lower, lower);
	}

	private static final Pattern SAY =
			Pattern.compile("<say>(.*?)(?:</say>|$)", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

	private static final Pattern ACTION = Pattern.compile(
			"<(" + VERBS + ")\\s*/?>(?:\\s*([^<]*?)\\s*</\\1\\s*>)?",
			Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

	private static final Pattern TOOL_CALL = Pattern.compile(
			"<function=(" + VERBS + ")>\\s*(?:<parameter=[^>]*>\\s*([^<]*?)\\s*</parameter>)?",
			Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
	private static final Pattern TOOL_CALL_BLOCK = Pattern.compile(
			"<tool_call>.*?(?:</tool_call>|$)", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

	private static final Pattern ANY_TAG = Pattern.compile("<[^>]*>");
	private static final Pattern PARTIAL_TAG = Pattern.compile("<[^>]*$");

	private static final String CARRIES_VALUE = "emote|name|attack|recall|inspect|remember|mark|goto";

	// These hold a value. Close one sloppily and "<emote>surprised happy" gets spoken.
	private static final Pattern VALUE_ELEMENT = Pattern.compile(
			"<(" + CARRIES_VALUE + ")\\s*>.*?(?:</\\s*\\1\\s*>|(?=<))",
			Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

	private static final Pattern UNKNOWN_ELEMENT = Pattern.compile(
			"<(?!say\\b)([a-z_][a-z0-9_]*)\\s*>.*?</\\s*\\1\\s*>",
			Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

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
			acts.add(new Act(canonical(action.group(1)), value));
		}
		Matcher call = TOOL_CALL.matcher(raw);
		while (call.find()) {
			String value = call.group(2) == null ? "" : call.group(2).trim();
			acts.add(new Act(canonical(call.group(1)), value));
		}

		String speech;
		Matcher say = SAY.matcher(raw);
		if (say.find()) {
			speech = say.group(1);
		} else {
			speech = TOOL_CALL_BLOCK.matcher(raw).replaceAll(" ");
			speech = VALUE_ELEMENT.matcher(speech).replaceAll(" ");
			speech = UNKNOWN_ELEMENT.matcher(speech).replaceAll(" ");
			speech = ACTION.matcher(speech).replaceAll(" ");
		}
		return new Reply(clean(speech), acts.stream().distinct().toList());
	}

	public static String withoutSelfName(String reply, String name) {
		if (reply == null || name == null || name.isBlank()
				|| !reply.regionMatches(true, 0, name, 0, name.length())) {
			return reply;
		}
		int after = name.length();
		while (after < reply.length() && Character.isWhitespace(reply.charAt(after))) {
			after++;
		}
		if (after >= reply.length() || reply.charAt(after) != ':') {
			return reply;
		}
		String rest = reply.substring(after + 1).trim();
		return rest.isEmpty() ? reply : rest;
	}

	// Models ramble however firmly the prompt tells them not to, and a bubble only
	// holds so much. Cut at a sentence end rather than mid-word.
	public static String clip(String speech, int sentences) {
		if (speech == null || speech.isBlank() || sentences <= 0) {
			return speech;
		}
		int spoken = 0;
		for (int i = 0; i < speech.length(); i++) {
			if (".!?".indexOf(speech.charAt(i)) < 0) {
				continue;
			}
			while (i + 1 < speech.length() && ".!?".indexOf(speech.charAt(i + 1)) >= 0) {
				i++;
			}
			if (i + 1 < speech.length() && !Character.isWhitespace(speech.charAt(i + 1))) {
				continue;
			}
			spoken++;
			if (spoken >= sentences) {
				return speech.substring(0, i + 1).trim();
			}
		}
		return speech;
	}

	// Runs on every delta, so cut at the first '<' instead of waiting for a close.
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
