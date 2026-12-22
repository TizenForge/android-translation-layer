/* Copyright (C) 2021 The Android Open Source Project */
package android.hardware;

import android.os.BatteryManager;

public abstract class BatteryState {
	public static final int STATUS_UNKNOWN = BatteryManager.BATTERY_STATUS_UNKNOWN;
	public static final int STATUS_CHARGING = BatteryManager.BATTERY_STATUS_CHARGING;
	public static final int STATUS_DISCHARGING = BatteryManager.BATTERY_STATUS_DISCHARGING;
	public static final int STATUS_NOT_CHARGING = BatteryManager.BATTERY_STATUS_NOT_CHARGING;
	public static final int STATUS_FULL = BatteryManager.BATTERY_STATUS_FULL;

	public abstract boolean isPresent();

	public abstract int getStatus();

	public abstract float getCapacity();
}
