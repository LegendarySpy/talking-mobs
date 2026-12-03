package com.glimpse.talkingmobs.e2e.neoforge;

import com.glimpse.talkingmobs.e2e.Drive;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = "talkingmobs_e2e", dist = Dist.CLIENT)
public class DriveNeoForge {
	public DriveNeoForge() {
		NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, event -> Drive.tick(Minecraft.getInstance()));
	}
}
