package com.glimpse.talkingmobs.util;

import com.glimpse.talkingmobs.TalkingMobs;

import java.nio.file.Path;
import java.util.function.Supplier;

public abstract class SavedFile {
	private transient Path file;

	protected static <T extends SavedFile> T open(Path file, Class<T> type, Supplier<T> empty) {
		T store = JsonStore.load(file, type, empty);
		SavedFile bound = store;
		bound.file = file;
		return store;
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
