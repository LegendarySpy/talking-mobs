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
			return new Check(Result.WARN, "Glimpse", "not installed. tryglimpse.cc");
		}
		List<String> models = GlimpseCli.models();
		// Remote first. Those users have no local model and never see the check below.
		if (GlimpseCli.sendsAudioAway()) {
			return new Check(Result.WARN, "Glimpse",
					"set to a remote model, so your voice leaves this machine. "
							+ "Pick a local one in Glimpse");
		}
		if (models.isEmpty()) {
			return new Check(Result.WARN, "Glimpse", path + ", no speech model installed");
		}
		return new Check(Result.PASS, "Glimpse",
				models.size() + " speech model" + (models.size() == 1 ? "" : "s")
						+ " installed, running on-device");
	}

	private static void speech(Settings settings, List<Check> checks) {
		String where = settings.usesGlimpseCli()
				? "Glimpse on this machine"
				: Providers.label(settings.speechProvider) + " at "
						+ Http.base(settings.speechEndpoint);

		if (settings.speechModel.isBlank() && !settings.isGlimpse()) {
			checks.add(new Check(Result.WARN, "Speech", "no model set"));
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
			checks.add(new Check(Result.FAIL, "Speech", "test blew up: " + err));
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
			checks.add(new Check(Result.WARN, "Model list", where + " lists no models"));
		} else if (settings.llmModel.isBlank()) {
			checks.add(new Check(Result.WARN, "Model",
					"none set, server picks (" + available.size() + " available)"));
		} else if (available.contains(settings.llmModel)) {
			checks.add(new Check(Result.PASS, "Model", settings.llmModel));
		} else {
			checks.add(new Check(Result.FAIL, "Model",
					"\"" + settings.llmModel + "\" isn't in this provider's list"));
		}

		try {
			long started = System.currentTimeMillis();
			LlmClient.Completion reply = LlmClient.complete(settings, "Reply with the word ready.");
			long took = System.currentTimeMillis() - started;
			if (reply.text().isBlank()) {
				checks.add(new Check(Result.FAIL, "Reply",
						"burned the whole " + settings.llmMaxTokens + " token budget on thinking"));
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
