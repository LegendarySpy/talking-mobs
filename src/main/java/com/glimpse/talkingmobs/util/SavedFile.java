package com.glimpse.talkingmobs.util;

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
		}
	}
}
