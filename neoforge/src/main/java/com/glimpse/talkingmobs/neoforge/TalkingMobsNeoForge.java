package com.glimpse.talkingmobs.neoforge;

import com.glimpse.talkingmobs.Keys;
import com.glimpse.talkingmobs.TalkingMobs;
import com.glimpse.talkingmobs.command.Commands;
import com.glimpse.talkingmobs.render.BubbleRenderer;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = TalkingMobs.MOD_ID, dist = Dist.CLIENT)
public class TalkingMobsNeoForge {
	public TalkingMobsNeoForge(IEventBus modBus) {
		TalkingMobs.init(FMLPaths.CONFIGDIR.get());
		modBus.addListener(RegisterKeyMappingsEvent.class, event -> {
			event.register(Keys.TALK);
			event.register(Keys.SETTINGS);
		});
		modBus.addListener(RegisterGuiLayersEvent.class,
				event -> event.registerAboveAll(BubbleRenderer.ID, BubbleRenderer::draw));
		NeoForge.EVENT_BUS.addListener(RegisterClientCommandsEvent.class,
				event -> Commands.register(event.getDispatcher()));
		NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class,
				event -> TalkingMobs.tick(Minecraft.getInstance()));
	}
}
