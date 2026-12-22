package com.android.server;

import static android.app.UiModeManager.MODE_NIGHT_AUTO;
import static android.app.UiModeManager.MODE_NIGHT_CUSTOM;
import static android.app.UiModeManager.MODE_NIGHT_NO;
import static android.app.UiModeManager.MODE_NIGHT_YES;

import android.Manifest;
import android.app.ActivityThread;
import android.app.Application;
import android.app.IOnProjectionStateChangedListener;
import android.app.IUiModeManager;
import android.app.UiModeManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Binder;
import android.os.IBinder;
import android.os.RemoteException;
import android.provider.Settings;
import android.util.ArrayMap;
import android.util.Slog;
import android.util.TimeUtils;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The UI mode of this app. The type is always television, as on an Android TV. */
public final class AtlUiModeManagerService extends IUiModeManager.Default {
	private static final String TAG = "UiModeManager";
	public static final String APPLICATION_NIGHT_MODE = "application_night_mode";

	private static AtlUiModeManagerService instance;

	private static final class Listener {
		final IOnProjectionStateChangedListener callback;
		final int types;

		Listener(IOnProjectionStateChangedListener callback, int types) {
			this.callback = callback;
			this.types = types;
		}
	}

	private final Binder binder = new Binder();
	private final ArrayMap<Integer, String> carModePackages = new ArrayMap<>();
	private final ArrayMap<Integer, String> projections = new ArrayMap<>();
	private final ArrayList<Listener> listeners = new ArrayList<>();
	private int nightMode;
	private int applicationNightMode;
	private int override;
	private boolean computedNight;
	private LocalTime customStart;
	private LocalTime customEnd;

	private AtlUiModeManagerService(Configuration config) {
		binder.attachInterface(this, IUiModeManager.Stub.DESCRIPTOR);
		computedNight = config.isNightModeActive();
		applicationNightMode = saved(APPLICATION_NIGHT_MODE, Configuration.UI_MODE_NIGHT_UNDEFINED);
		customStart = savedTime("ui_night_mode_custom_start_time", LocalTime.of(22, 0));
		customEnd = savedTime("ui_night_mode_custom_end_time", LocalTime.of(6, 0));
		readNightMode();
	}

	/** Puts the saved night mode in the first configuration of the process. */
	public static synchronized void restore(Configuration config) {
		instance = new AtlUiModeManagerService(config);
		config.uiMode = config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK | instance.configurationNight();
	}

	public static synchronized AtlUiModeManagerService getInstance() {
		return instance;
	}

	@Override
	public IBinder asBinder() {
		return binder;
	}

	private static int saved(String name, int value) {
		String text = Settings.readChoice(name);
		try {
			return text == null ? value : Integer.parseInt(text);
		} catch (NumberFormatException e) {
			return value;
		}
	}

	private static LocalTime savedTime(String name, LocalTime value) {
		String text = Settings.readChoice(name);
		try {
			return text == null ? value : LocalTime.ofNanoOfDay(Long.parseLong(text) * 1000);
		} catch (RuntimeException e) {
			return value;
		}
	}

	private static void save(String name, String value) {
		Settings.Secure.putString(ActivityThread.currentApplication().getContentResolver(), name, value);
	}

	private static long micros(LocalTime time) {
		return time.toNanoOfDay() / 1000;
	}

	private void readNightMode() {
		nightMode = saved("ui_night_mode", computedNight ? MODE_NIGHT_YES : MODE_NIGHT_NO);
		override = saved("ui_night_mode_override_on", 0) != 0 ? MODE_NIGHT_YES : saved("ui_night_mode_override_off", 0) != 0 ? MODE_NIGHT_NO : 0;
	}

	private boolean automatic() {
		return nightMode == MODE_NIGHT_AUTO || nightMode == MODE_NIGHT_CUSTOM;
	}

	private int configurationNight() {
		if (nightMode == MODE_NIGHT_CUSTOM)
			computedNight = TimeUtils.isTimeBetween(LocalTime.now(), customStart, customEnd);
		// The TV gives no sunrise time, so the automatic mode keeps the last value, as Android does without a location.
		else if (nightMode != MODE_NIGHT_AUTO)
			computedNight = nightMode == MODE_NIGHT_YES;
		if (automatic() && override != 0)
			computedNight = override == MODE_NIGHT_YES;
		if (applicationNightMode != Configuration.UI_MODE_NIGHT_UNDEFINED)
			return applicationNightMode;
		return computedNight ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO;
	}

	private void apply() {
		final int night = configurationNight();
		ActivityThread.currentActivityThread().getHandler().post(() -> ActivityThread.setNightMode(night));
	}

	private static void checkMode(int mode) {
		if (mode < MODE_NIGHT_AUTO || mode > MODE_NIGHT_CUSTOM)
			throw new IllegalArgumentException("Unknown mode: " + mode);
	}

	// In the car mode a change of the night mode stays only until the car mode ends.
	private void saveNightMode() {
		if (!carModePackages.isEmpty())
			return;
		save("ui_night_mode", Integer.toString(nightMode));
		save("ui_night_mode_override_on", override == MODE_NIGHT_YES ? "1" : "0");
		save("ui_night_mode_override_off", override == MODE_NIGHT_NO ? "1" : "0");
	}

	@Override
	public synchronized int getCurrentModeType() {
		return ActivityThread.currentActivityThread().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK;
	}

	@Override
	public synchronized int getNightMode() {
		return nightMode;
	}

	@Override
	public synchronized void setNightMode(int mode) {
		checkMode(mode);
		if (mode == nightMode)
			return;
		nightMode = mode;
		override = 0;
		saveNightMode();
		// Android changes the automatic modes only when the screen goes off.
		if (!automatic() || !carModePackages.isEmpty())
			apply();
	}

	@Override
	public synchronized boolean setNightModeActivated(boolean active) {
		int mode = active ? MODE_NIGHT_YES : MODE_NIGHT_NO;
		if (automatic())
			override = mode;
		else
			nightMode = mode;
		apply();
		saveNightMode();
		return true;
	}

	@Override
	public synchronized void setApplicationNightMode(int mode) {
		checkMode(mode);
		applicationNightMode = mode == MODE_NIGHT_YES ? Configuration.UI_MODE_NIGHT_YES
				: mode == MODE_NIGHT_NO ? Configuration.UI_MODE_NIGHT_NO : Configuration.UI_MODE_NIGHT_UNDEFINED;
		save(APPLICATION_NIGHT_MODE, Integer.toString(applicationNightMode));
		apply();
	}

	@Override
	public synchronized long getCustomNightModeStart() {
		return micros(customStart);
	}

	@Override
	public synchronized void setCustomNightModeStart(long time) {
		customStart = LocalTime.ofNanoOfDay(time * 1000);
		save("ui_night_mode_custom_start_time", Long.toString(time));
	}

	@Override
	public synchronized long getCustomNightModeEnd() {
		return micros(customEnd);
	}

	@Override
	public synchronized void setCustomNightModeEnd(long time) {
		customEnd = LocalTime.ofNanoOfDay(time * 1000);
		save("ui_night_mode_custom_end_time", Long.toString(time));
	}

	@Override
	public void enableCarMode(int flags, int priority, String callingPackage) {
		Application application = ActivityThread.currentApplication();
		if (priority != UiModeManager.DEFAULT_PRIORITY
				&& application.checkCallingOrSelfPermission(Manifest.permission.ENTER_CAR_MODE_PRIORITIZED) != PackageManager.PERMISSION_GRANTED)
			throw new SecurityException("Enabling car mode with a priority requires permission ENTER_CAR_MODE_PRIORITIZED");
		synchronized (this) {
			if (carModePackages.containsKey(priority) || priority != UiModeManager.DEFAULT_PRIORITY && carModePackages.containsValue(callingPackage))
				return;
			boolean first = carModePackages.isEmpty();
			carModePackages.put(priority, callingPackage);
			if (!first)
				return;
			apply();
		}
		sendCarMode(UiModeManager.ACTION_ENTER_CAR_MODE, "enableFlags", flags);
	}

	@Override
	public void disableCarMode(int flags) {
		disableCarModeByCallingPackage(flags, null);
	}

	@Override
	public void disableCarModeByCallingPackage(int flags, String callingPackage) {
		synchronized (this) {
			int priority = UiModeManager.DEFAULT_PRIORITY;
			for (Map.Entry<Integer, String> entry : carModePackages.entrySet()) {
				if (entry.getValue().equals(callingPackage)) {
					priority = entry.getKey();
					break;
				}
			}
			if (carModePackages.remove(priority) == null || !carModePackages.isEmpty())
				return;
			readNightMode();
			apply();
		}
		sendCarMode(UiModeManager.ACTION_EXIT_CAR_MODE, "disableFlags", flags);
	}

	private static void sendCarMode(String action, String extra, int flags) {
		ActivityThread.currentApplication().sendOrderedBroadcast(new Intent(action).putExtra(extra, flags)
				.addFlags(Intent.FLAG_RECEIVER_FOREGROUND), null);
	}

	@Override
	public boolean isUiModeLocked() {
		return false;
	}

	@Override
	public boolean isNightModeLocked() {
		return false;
	}

	private static void checkProjectionType(int type) {
		if (type == 0 || (type & type - 1) != 0)
			throw new IllegalArgumentException("Must specify exactly one projection type.");
	}

	private int collect(int types, List<String> packages) {
		int active = 0;
		for (Map.Entry<Integer, String> entry : projections.entrySet()) {
			if ((types & entry.getKey()) != 0) {
				active |= entry.getKey();
				packages.add(entry.getValue());
			}
		}
		return active;
	}

	private void report(Listener listener) {
		ArrayList<String> packages = new ArrayList<>();
		int active = collect(listener.types, packages);
		try {
			listener.callback.onProjectionStateChanged(active, packages);
		} catch (RemoteException e) {
			Slog.w(TAG, "A listener does not accept the projection state", e);
		}
	}

	private void projectionChanged(int type) {
		for (Listener listener : new ArrayList<>(listeners)) {
			if ((listener.types & type) != 0)
				report(listener);
		}
	}

	// There is one app in the process, so it is the only holder of a projection.
	@Override
	public synchronized boolean requestProjection(IBinder token, int type, String callingPackage) {
		checkProjectionType(type);
		if (projections.put(type, callingPackage) == null)
			projectionChanged(type);
		return true;
	}

	@Override
	public synchronized boolean releaseProjection(int type, String callingPackage) {
		checkProjectionType(type);
		if (projections.remove(type) == null)
			return false;
		projectionChanged(type);
		return true;
	}

	@Override
	public synchronized int getActiveProjectionTypes() {
		return collect(UiModeManager.PROJECTION_TYPE_ALL, new ArrayList<>());
	}

	@Override
	public synchronized List<String> getProjectingPackages(int types) {
		ArrayList<String> packages = new ArrayList<>();
		collect(types, packages);
		return packages;
	}

	@Override
	public synchronized void addOnProjectionStateChangedListener(IOnProjectionStateChangedListener callback, int types) {
		if (types == UiModeManager.PROJECTION_TYPE_NONE)
			return;
		Listener listener = new Listener(callback, types);
		listeners.add(listener);
		if (collect(types, new ArrayList<>()) != 0)
			report(listener);
	}

	@Override
	public synchronized void removeOnProjectionStateChangedListener(IOnProjectionStateChangedListener callback) {
		listeners.removeIf(listener -> listener.callback.asBinder() == callback.asBinder());
	}
}
