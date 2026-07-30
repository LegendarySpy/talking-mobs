package com.glimpse.talkingmobs.net;

import com.glimpse.talkingmobs.audio.MicRecorder;
import com.glimpse.talkingmobs.config.Settings;
import com.glimpse.talkingmobs.llm.LlmClient;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class Diagnostics {
	public enum Result {
		PASS, WARN, FAIL
	}

	public record Check(Result result, String name, String detail) {
	}

	private Diagnostics() {
	}

	public static List<Check> run(Settings settings) {
		List<Check> checks = new ArrayList<>();
		checks.add(microphone());
		if (settings.isGlimpse()) {
			checks.add(glimpseInstalled());
		}
		speech(settings, checks);
		model(settings, checks);
		return checks;
	}

	private static Check microphone() {
		return MicRecorder.isSupported()
				? new Check(Result.PASS, "Microphone", "ready at 16 kHz mono")
				: new Check(Result.FAIL, "Microphone",
						"no capture device; the game needs microphone permission");
	}

	private static Check glimpseInstalled() {
		String path = GlimpseCli.path();
		if (path == null) {
			return new Check(Result.WARN, "Glimpse",
					"not installed, so your voice has nowhere on-device to go. "
							+ "Get it from tryglimpse.cc");
		}
		List<String> models = GlimpseCli.models();
		return models.isEmpty()
				? new Check(Result.WARN, "Glimpse",
						path + ", but no speech model is installed yet. Add one in Glimpse.")
				: new Check(Result.PASS, "Glimpse",
						models.size() + " speech model" + (models.size() == 1 ? "" : "s")
								+ " installed, running on-device");
	}

	private static void speech(Settings settings, List<Check> checks) {
		String where = settings.usesGlimpseCli()
				? "Glimpse on this machine"
				: Providers.label(settings.speechProvider) + " at "
						+ Http.base(settings.speechEndpoint);

		if (settings.speechModel.isBlank() && !settings.isGlimpse()) {
			checks.add(new Check(Result.WARN, "Speech",
					"no model set, which most providers reject. Try /tm speech model"));
		}

		Path wav = null;
		try {
			wav = MicRecorder.silence(0.4);
			long started = System.currentTimeMillis();
			SpeechClient.transcribe(settings, wav);
			long took = System.currentTimeMillis() - started;
			checks.add(new Check(Result.PASS, "Speech", where + " answered in " + took + " ms"));
		} catch (SpeechClient.SpeechException err) {
			checks.add(new Check(Result.FAIL, "Speech", err.getMessage()));
		} catch (Exception err) {
			checks.add(new Check(Result.FAIL, "Speech", "could not be tested: " + err));
		} finally {
			if (wav != null) {
				try {
					Files.deleteIfExists(wav);
				} catch (Exception ignored) {
				}
			}
		}
	}

	private static void model(Settings settings, List<Check> checks) {
		String where = Providers.label(settings.llmProvider) + " at "
				+ Http.base(settings.llmEndpoint);

		List<String> available = ModelCatalog.fetch(settings.llmEndpoint, settings.llmKey());
		if (available.isEmpty()) {
			checks.add(new Check(Result.WARN, "Model list",
					where + " did not list any models, so there is nothing to autocomplete"));
		} else if (settings.llmModel.isBlank()) {
			checks.add(new Check(Result.WARN, "Model",
					"none chosen, so the server picks. " + available.size()
							+ " available; see /tm models"));
		} else if (available.contains(settings.llmModel)) {
			checks.add(new Check(Result.PASS, "Model", settings.llmModel));
		} else {
			checks.add(new Check(Result.FAIL, "Model",
					"\"" + settings.llmModel + "\" is not one of the "
							+ available.size() + " this provider offers; see /tm models"));
		}

		try {
			long started = System.currentTimeMillis();
			LlmClient.Completion reply = LlmClient.complete(settings, "Reply with the word ready.");
			long took = System.currentTimeMillis() - started;
			if (reply.text().isBlank()) {
				checks.add(new Check(Result.FAIL, "Reply",
						"the model spent its whole " + settings.llmMaxTokens
								+ " token budget thinking and never spoke. Raise it with /tm set "
								+ "tokens, or pick a model without reasoning"));
				return;
			}
			checks.add(new Check(Result.PASS, "Reply",
					where + " replied in " + took + " ms"
							+ (reply.promptTokens() > 0
									? " (" + reply.promptTokens() + " in, "
											+ reply.completionTokens() + " out)"
									: "")));
		} catch (LlmClient.LlmException err) {
			checks.add(new Check(Result.FAIL, "Reply", err.getMessage()));
		} catch (Exception err) {
			checks.add(new Check(Result.FAIL, "Reply", "could not be tested: " + err));
		}
	}
}
