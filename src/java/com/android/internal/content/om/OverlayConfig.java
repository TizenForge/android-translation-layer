package com.android.internal.content.om;

public final class OverlayConfig {
	private static final OverlayConfig instance = new OverlayConfig();

	public static OverlayConfig getZygoteInstance() {
		return instance;
	}

	public String[] createImmutableFrameworkIdmapsInZygote() {
		return new String[0];
	}
}
