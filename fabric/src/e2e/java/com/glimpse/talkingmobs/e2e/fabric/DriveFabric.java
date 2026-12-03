package com.glimpse.talkingmobs.e2e.fabric;

import com.glimpse.talkingmobs.e2e.Drive;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

public class DriveFabric implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientTickEvents.END_CLIENT_TICK.register(Drive::tick);
	}
}
