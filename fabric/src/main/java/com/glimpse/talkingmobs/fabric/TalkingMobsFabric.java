package com.glimpse.talkingmobs.fabric;

import com.glimpse.talkingmobs.Keys;
import com.glimpse.talkingmobs.TalkingMobs;
import com.glimpse.talkingmobs.command.Commands;
import com.glimpse.talkingmobs.render.BubbleRenderer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.loader.api.FabricLoader;

public class TalkingMobsFabric implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		TalkingMobs.init(FabricLoader.getInstance().getConfigDir());
		KeyMappingHelper.registerKeyMapping(Keys.TALK);
		KeyMappingHelper.registerKeyMapping(Keys.SETTINGS);
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> Commands.register(dispatcher));
		HudElementRegistry.addLast(BubbleRenderer.ID, BubbleRenderer::draw);
		ClientTickEvents.END_CLIENT_TICK.register(TalkingMobs::tick);
	}
}
