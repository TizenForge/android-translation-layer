package com.android.server.power;

import android.atl.AtlPower;
import android.os.BatterySaverPolicyConfig;
import android.os.Binder;
import android.os.IBinder;
import android.os.IPowerManager;
import android.os.PowerManager;
import android.os.PowerSaveState;
import android.os.WorkSource;
import java.util.HashSet;

/** The TV does not sleep while the app runs, so only a screen wake lock does something: it holds off the screen saver. */
public final class AtlPowerManagerService extends IPowerManager.Default {
	private final Binder binder = new Binder();
	private final HashSet<IBinder> screenLocks = new HashSet<>();

	public AtlPowerManagerService() {
		binder.attachInterface(this, IPowerManager.Stub.DESCRIPTOR);
	}

	@Override
	public IBinder asBinder() {
		return binder;
	}

	private static SecurityException denied(String permission) {
		return new SecurityException("Neither user " + Binder.getCallingUid() + " nor current process has android.permission." + permission + ".");
	}

	@Override
	public void acquireWakeLock(IBinder lock, int flags, String tag, String packageName, WorkSource ws, String historyTag, int displayId) {
		int level = flags & PowerManager.WAKE_LOCK_LEVEL_MASK;
		if (level != PowerManager.FULL_WAKE_LOCK && level != PowerManager.SCREEN_BRIGHT_WAKE_LOCK && level != PowerManager.SCREEN_DIM_WAKE_LOCK)
			return;
		synchronized (screenLocks) {
			if (screenLocks.add(lock) && screenLocks.size() == 1)
				nativeScreenWakeLock(true);
		}
	}

	@Override
	public void releaseWakeLock(IBinder lock, int flags) {
		synchronized (screenLocks) {
			if (screenLocks.remove(lock) && screenLocks.isEmpty())
				nativeScreenWakeLock(false);
		}
	}

	private static native void nativeScreenWakeLock(boolean on);

	@Override
	public boolean isWakeLockLevelSupported(int level) {
		return level == PowerManager.PARTIAL_WAKE_LOCK || level == PowerManager.SCREEN_DIM_WAKE_LOCK
			|| level == PowerManager.SCREEN_BRIGHT_WAKE_LOCK || level == PowerManager.FULL_WAKE_LOCK;
	}

	@Override
	public void userActivity(int displayId, long time, int event, int flags) {
		AtlPower.userActivity();
	}

	@Override
	public boolean isInteractive() {
		return AtlPower.isInteractive();
	}

	@Override
	public float getBrightnessConstraint(int constraint) {
		switch (constraint) {
			case PowerManager.BRIGHTNESS_CONSTRAINT_TYPE_MINIMUM:
				return PowerManager.BRIGHTNESS_MIN;
			case PowerManager.BRIGHTNESS_CONSTRAINT_TYPE_MAXIMUM:
			case PowerManager.BRIGHTNESS_CONSTRAINT_TYPE_DEFAULT:
				return PowerManager.BRIGHTNESS_MAX;
			default:
				return PowerManager.BRIGHTNESS_INVALID_FLOAT;
		}
	}

	@Override
	public PowerSaveState getPowerSaveState(int serviceType) {
		return new PowerSaveState.Builder().setGlobalBatterySaverEnabled(false).setBatterySaverEnabled(false).build();
	}

	// The last sleep or shutdown has no known reason.
	@Override
	public int getLastShutdownReason() {
		return PowerManager.SHUTDOWN_REASON_UNKNOWN;
	}

	@Override
	public void wakeUp(long time, int reason, String details, String opPackageName) {
		throw denied("DEVICE_POWER");
	}

	@Override
	public void goToSleep(long time, int reason, int flags) {
		throw denied("DEVICE_POWER");
	}

	@Override
	public void nap(long time) {
		throw denied("DEVICE_POWER");
	}

	@Override
	public void boostScreenBrightness(long time) {
		throw denied("DEVICE_POWER");
	}

	@Override
	public boolean forceSuspend() {
		throw denied("DEVICE_POWER");
	}

	@Override
	public void reboot(boolean confirm, String reason, boolean wait) {
		throw denied("REBOOT");
	}

	@Override
	public void rebootSafeMode(boolean confirm, boolean wait) {
		throw denied("REBOOT");
	}

	@Override
	public void shutdown(boolean confirm, String reason, boolean wait) {
		throw denied("REBOOT");
	}

	@Override
	public boolean setPowerSaveModeEnabled(boolean mode) {
		throw denied("POWER_SAVER");
	}

	@Override
	public boolean setFullPowerSavePolicy(BatterySaverPolicyConfig config) {
		throw denied("POWER_SAVER");
	}

	@Override
	public boolean setDynamicPowerSaveHint(boolean powerSaveHint, int disableThreshold) {
		throw denied("POWER_SAVER");
	}

	@Override
	public boolean setAdaptivePowerSavePolicy(BatterySaverPolicyConfig config) {
		throw denied("POWER_SAVER");
	}

	@Override
	public boolean setAdaptivePowerSaveEnabled(boolean enabled) {
		throw denied("POWER_SAVER");
	}

	@Override
	public int getPowerSaveModeTrigger() {
		throw denied("POWER_SAVER");
	}
}
