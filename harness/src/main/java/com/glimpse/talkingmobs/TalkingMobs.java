package com.glimpse.talkingmobs;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class TalkingMobs {
	public static final Logger LOG = LoggerFactory.getLogger("talkingmobs");

	public static void chore(Runnable work) {
		Thread.ofVirtual().start(work);
	}
}
