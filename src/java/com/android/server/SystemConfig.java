package com.android.server;

import android.util.ArraySet;

public class SystemConfig {
	private static final SystemConfig instance = new SystemConfig();

	public static SystemConfig getInstance() {
		return instance;
	}

	public ArraySet<String> getHiddenApiWhitelistedApps() {
		return new ArraySet<>();
	}
}
