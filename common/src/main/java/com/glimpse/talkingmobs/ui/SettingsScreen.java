package com.glimpse.talkingmobs.ui;

import com.glimpse.talkingmobs.TalkingMobs;
import com.glimpse.talkingmobs.config.Settings;
import com.glimpse.talkingmobs.net.Diagnostics;
import com.glimpse.talkingmobs.net.GlimpseCli;
import com.glimpse.talkingmobs.net.ModelCatalog;
import com.glimpse.talkingmobs.net.Providers;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

public class SettingsScreen extends Screen {
	private static final int ROW = 20;
	private static final int LABEL_WIDTH = 70;
	private static final int FIELD_WIDTH = 172;
	private static final int STEP_WIDTH = 20;
	private static final int PANEL_WIDTH = LABEL_WIDTH + FIELD_WIDTH + 4 + STEP_WIDTH;
	private static final int LINE = 10;

	private static final int NOTE_ROW = 16;
	private static final int SECTION_GAP = 14;
	private static final int HEADING = 0xFFFFFFFF;
	private static final int FIELD = 0xFFA0A0A0;
	private static final int NOTE = 0xFF808080;

	// dy: 6 centres text against a 20px widget, 4 sits a note on its own short row.
	private record Label(String text, int x, int y, int dy, int colour) {
	}

	private EditBox speechEndpoint;
	private EditBox speechKey;
	private EditBox speechModel;
	private EditBox llmEndpoint;
	private EditBox llmKey;
	private EditBox llmModel;

	private final List<Label> labels = new ArrayList<>();
	private final List<Component> report = new ArrayList<>();
	private volatile boolean testing;
	private Button testButton;
	private int panelLeft;
	private int reportTop;
	private int reportRoom;

	public SettingsScreen() {
		super(Component.literal("Talking Mobs"));
	}

	private static Settings settings() {
		return TalkingMobs.config;
	}

	@Override
	protected void init() {
		labels.clear();
		Settings settings = settings();
		panelLeft = width / 2 - PANEL_WIDTH / 2;
		int fieldX = panelLeft + LABEL_WIDTH;
		int y = 28;

		labels.add(new Label("Listening", panelLeft, y, 6, HEADING));
		addRenderableWidget(CycleButton
				.builder((String id) -> Component.literal(Providers.label(id)),
						offered(Providers.speechIds(), settings.speechProvider))
				.withValues(Providers.speechIds())
				.displayOnlyValue()
				.create(fieldX, y, FIELD_WIDTH, 20, Component.literal("Listening"),
						(button, id) -> chooseSpeech(id)));
		y += ROW;
		if (settings.usesGlimpseCli()) {
			speechEndpoint = null;
			speechKey = null;
			labels.add(new Label("Uses local Glimpse app", fieldX, y, 4, NOTE));
			y += NOTE_ROW;
		} else {
			speechEndpoint = field("Endpoint", fieldX, y, settings.speechEndpoint,
					"http://127.0.0.1:11435");
			y += ROW;
			if (Providers.wantsKey(settings.speechProvider)) {
				speechKey = secret("API key", fieldX, y, settings.speechKeySource());
				forgetKey(fieldX, y, true);
				y += ROW;
			} else {
				speechKey = null;
				labels.add(new Label("No key needed", fieldX, y, 4, NOTE));
				y += NOTE_ROW;
			}
		}
		speechModel = field("Model", fieldX, y, settings.speechModel, "server default");
		stepper(fieldX, y, true);
		y += ROW + SECTION_GAP;

		labels.add(new Label("Replies", panelLeft, y, 6, HEADING));
		addRenderableWidget(CycleButton
				.builder((String id) -> Component.literal(Providers.label(id)),
						offered(Providers.chatIds(), settings.llmProvider))
				.withValues(Providers.chatIds())
				.displayOnlyValue()
				.create(fieldX, y, FIELD_WIDTH, 20, Component.literal("Replies"),
						(button, id) -> chooseLlm(id)));
		y += ROW;
		llmEndpoint = field("Endpoint", fieldX, y, settings.llmEndpoint, "http://127.0.0.1:1234");
		y += ROW;
		if (Providers.wantsKey(settings.llmProvider)) {
			llmKey = secret("API key", fieldX, y, settings.llmKeySource());
			forgetKey(fieldX, y, false);
			y += ROW;
		} else {
			llmKey = null;
			labels.add(new Label("No key needed", fieldX, y, 4, NOTE));
			y += NOTE_ROW;
		}
		llmModel = field("Model", fieldX, y, settings.llmModel, "server default");
		stepper(fieldX, y, false);
		y += ROW;

		int buttonY = Math.max(y + 20, height - 28);
		reportTop = y + 6;
		reportRoom = Math.max(0, (buttonY - 6 - reportTop) / LINE);

		testButton = addRenderableWidget(
				Button.builder(Component.literal(testing ? "Testing..." : "Test"), button -> test())
						.bounds(panelLeft, buttonY, 100, 20)
						.build());
		addRenderableWidget(Button.builder(Component.literal("Done"), button -> onClose())
				.bounds(panelLeft + PANEL_WIDTH - 100, buttonY, 100, 20)
				.build());

		warmModels();
	}

	private static String offered(List<String> among, String chosen) {
		return among.contains(chosen) ? chosen : "custom";
	}

	private void forgetKey(int fieldX, int y, boolean speech) {
		addRenderableWidget(Button.builder(Component.literal("x"), button -> {
			Settings settings = settings();
			String provider = speech ? settings.speechProvider : settings.llmProvider;
			settings.saveKey(provider, null);
			EditBox box = speech ? speechKey : llmKey;
			box.setValue("");
			String source = speech ? settings.speechKeySource() : settings.llmKeySource();
			box.setHint(Component.literal(source));
			TalkingMobs.saveConfig();
			say(Component.literal("Key for " + Providers.label(provider) + " forgotten. Now using: "
					+ source).withStyle(ChatFormatting.GRAY));
		}).bounds(fieldX + FIELD_WIDTH + 4, y, STEP_WIDTH, 20).build());
	}

	private void stepper(int fieldX, int y, boolean speech) {
		addRenderableWidget(Button.builder(Component.literal(">"), button -> nextModel(speech))
				.bounds(fieldX + FIELD_WIDTH + 4, y, STEP_WIDTH, 20)
				.build());
	}

	private EditBox field(String label, int x, int y, String value, String hint) {
		labels.add(new Label(label, panelLeft, y, 6, FIELD));
		EditBox box = new EditBox(font, x, y, FIELD_WIDTH, 20, Component.literal(label));
		box.setMaxLength(512);
		box.setValue(value == null ? "" : value);
		box.setHint(Component.literal(hint));
		return addRenderableWidget(box);
	}

	private EditBox secret(String label, int x, int y, String source) {
		labels.add(new Label(label, panelLeft, y, 6, FIELD));
		EditBox box = new EditBox(font, x, y, FIELD_WIDTH, 20, Component.literal(label));
		box.setMaxLength(512);
		box.setHint(Component.literal(source));
		box.addFormatter((text, offset) ->
				FormattedCharSequence.forward("*".repeat(text.length()), Style.EMPTY));
		return addRenderableWidget(box);
	}

	private void chooseSpeech(String id) {
		apply();
		Providers.Provider provider = Providers.byId(id);
		Settings settings = settings();
		settings.speechProvider = id;
		if (provider != null && !provider.endpoint().isBlank()) {
			settings.speechEndpoint = provider.endpoint();
		}
		rebuildWidgets();
		warmModels();
	}

	private void chooseLlm(String id) {
		apply();
		Providers.Provider provider = Providers.byId(id);
		Settings settings = settings();
		settings.llmProvider = id;
		if (provider != null && !provider.endpoint().isBlank()) {
			settings.llmEndpoint = provider.endpoint();
		}
		rebuildWidgets();
		warmModels();
	}

	private void warmModels() {
		Settings settings = settings();
		if (settings.isGlimpse()) {
			GlimpseCli.warm();
		} else {
			ModelCatalog.warm(settings.speechEndpoint, settings.speechKey());
		}
		ModelCatalog.warm(settings.llmEndpoint, settings.llmKey());
	}

	private void nextModel(boolean speech) {
		apply();
		Settings settings = settings();
		List<String> available = speech
				? (settings.isGlimpse()
						? GlimpseCli.cached()
						: ModelCatalog.suggestions(settings.speechEndpoint, settings.speechKey(), true))
				: ModelCatalog.suggestions(settings.llmEndpoint, settings.llmKey(), false);
		if (available.isEmpty()) {
			warmModels();
			say(Component.literal("nothing listed. hit Test").withStyle(ChatFormatting.YELLOW));
			return;
		}
		EditBox box = speech ? speechModel : llmModel;
		int next = (available.indexOf(box.getValue()) + 1) % available.size();
		box.setValue(available.get(next));
		say(Component.literal((next + 1) + " of " + available.size() + " available")
				.withStyle(ChatFormatting.GRAY));
	}

	private void say(Component line) {
		report.clear();
		report.add(line);
	}

	private void test() {
		if (testing) {
			return;
		}
		apply();
		testing = true;
		testButton.setMessage(Component.literal("Testing..."));
		say(Component.literal("testing...").withStyle(ChatFormatting.GRAY));
		Settings settings = settings();
		TalkingMobs.chore(() -> {
			List<Component> lines = new ArrayList<>();
			try {
				for (Diagnostics.Check check : Diagnostics.run(settings)) {
					ChatFormatting colour = switch (check.result()) {
						case PASS -> ChatFormatting.GREEN;
						case WARN -> ChatFormatting.YELLOW;
						case FAIL -> ChatFormatting.RED;
					};
					lines.add(Component.literal(check.name() + ": ").withStyle(colour)
							.append(Component.literal(check.detail()).withStyle(ChatFormatting.GRAY)));
				}
			} catch (Exception err) {
				lines.add(Component.literal("Could not finish: " + err).withStyle(ChatFormatting.RED));
			}
			TalkingMobs.onClient(() -> finished(lines));
		});
	}

	private void finished(List<Component> lines) {
		testing = false;
		report.clear();
		report.addAll(lines);
		if (testButton != null) {
			testButton.setMessage(Component.literal("Test"));
		}
		if (reportRoom < lines.size() && minecraft != null && minecraft.player != null) {
			for (Component line : lines) {
				minecraft.player.sendSystemMessage(line);
			}
		}
	}

	private void apply() {
		Settings settings = settings();
		if (speechEndpoint != null) {
			settings.speechEndpoint = speechEndpoint.getValue().trim();
		}
		settings.speechModel = speechModel.getValue().trim();
		settings.llmEndpoint = llmEndpoint.getValue().trim();
		settings.llmModel = llmModel.getValue().trim();

		String typedSpeech = speechKey == null ? "" : speechKey.getValue().trim();
		if (!typedSpeech.isEmpty()) {
			settings.saveKey(settings.speechProvider, typedSpeech);
			speechKey.setValue("");
			speechKey.setHint(Component.literal(settings.speechKeySource()));
		}
		String typedLlm = llmKey == null ? "" : llmKey.getValue().trim();
		if (!typedLlm.isEmpty()) {
			settings.saveKey(settings.llmProvider, typedLlm);
			llmKey.setValue("");
			llmKey.setHint(Component.literal(settings.llmKeySource()));
		}
		TalkingMobs.saveConfig();
	}

	@Override
	public void resize(int toWidth, int toHeight) {
		apply();
		List<Component> kept = new ArrayList<>(report);
		super.resize(toWidth, toHeight);
		report.clear();
		report.addAll(kept);
	}

	@Override
	public void onClose() {
		apply();
		super.onClose();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY,
			float partialTick) {
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);

		String heading = title.getString();
		graphics.text(font, heading, width / 2 - font.width(heading) / 2, 12, 0xFFFFFFFF);

		for (Label label : labels) {
			graphics.text(font, label.text(), label.x(), label.y() + label.dy(), label.colour());
		}

		int line = reportTop;
		int shown = 0;
		for (Component entry : report) {
			if (shown >= reportRoom) {
				break;
			}
			graphics.text(font, entry, panelLeft, line, 0xFFFFFFFF);
			line += LINE;
			shown++;
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
