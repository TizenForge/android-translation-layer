package com.android.internal.os;

import android.os.SystemProperties;

public class RoSystemProperties {
	public static final boolean DEBUGGABLE = SystemProperties.getInt("ro.debuggable", 0) == 1;
}
