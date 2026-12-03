package com.glimpse.talkingmobs.entity;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public class EntityContext {
	public UUID uuid;
	public String typeId = "unknown";
	public String typeName = "creature";
	public String customName;
	public String seedName;

	public final Map<String, String> facts = new LinkedHashMap<>();

	public void put(String key, String value) {
		if (value != null && !value.isBlank()) {
			facts.put(key, value);
		}
	}

	public String displayName() {
		if (customName != null && !customName.isBlank()) {
			return customName;
		}
		return typeName;
	}
}
