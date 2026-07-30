package com.glimpse.talkingmobs.util;

import com.glimpse.talkingmobs.TalkingMobs;

import java.nio.file.Path;

public abstract class SavedFile {
	private transient Path file;

	protected void boundTo(Path file) {
		this.file = file;
	}

	protected void save() {
		if (file == null) {
			return;
		}
		try {
			JsonStore.save(file, this);
		} catch (RuntimeException err) {
			TalkingMobs.LOG.warn("Talking Mobs could not write {}", file.getFileName(), err);
		}
	}
}
