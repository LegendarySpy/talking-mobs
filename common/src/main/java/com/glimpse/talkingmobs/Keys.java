package com.glimpse.talkingmobs;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;

public final class Keys {
	public static final KeyMapping TALK = new KeyMapping(
			"key.talkingmobs.talk",
			InputConstants.KEY_V,
			KeyMapping.Category.GAMEPLAY);
	public static final KeyMapping SETTINGS = new KeyMapping(
			"key.talkingmobs.settings",
			InputConstants.UNKNOWN.getValue(),
			KeyMapping.Category.MISC);

	private Keys() {
	}
}
