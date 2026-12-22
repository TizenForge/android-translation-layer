package android.atl;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Slog;
import java.io.File;
import java.io.IOException;

/** The power of the TV and the state of its panel. */
public final class AtlPower {
	public static final int OFF = 0;
	public static final int RESTART = 1;
	public static final int SCREEN_OFF = 2;

	private static final String TAG = "AtlPower";
	/** The receivers of the app and of its services register in this time after the first activity. */
	private static final long RESUME_DELAY = 1000;

	private static volatile boolean interactive = true;

	private AtlPower() {}

	public static boolean isInteractive() {
		return interactive;
	}

	public static boolean run(int action) {
		return native_run(action);
	}

	/** Brings the app in front of the other apps of the TV. */
	public static boolean raise() {
		return native_raise();
	}

	/** Restarts the timer of the screen saver. */
	public static void userActivity() {
		native_userActivity();
	}

	/** Watches the panel. The TV can end the app in standby, so the next start tells the app that the screen is on again. */
	public static void start(Application application) {
		native_watch();
		if (!marker(application).delete())
			return;
		application.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
			@Override
			public void onActivityResumed(Activity activity) {
				application.unregisterActivityLifecycleCallbacks(this);
				new Handler(Looper.getMainLooper()).postDelayed(() -> send(application, true), RESUME_DELAY);
			}

			@Override
			public void onActivityCreated(Activity activity, Bundle state) {}
			@Override
			public void onActivityStarted(Activity activity) {}
			@Override
			public void onActivityPaused(Activity activity) {}
			@Override
			public void onActivityStopped(Activity activity) {}
			@Override
			public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
			@Override
			public void onActivityDestroyed(Activity activity) {}
		});
	}

	private static File marker(Context context) {
		return new File(context.getDataDir(), "atl-screen-off");
	}

	// Called on the main thread.
	private static void onDisplayChanged(boolean on) {
		if (interactive == on)
			return;
		interactive = on;
		Application application = AtlLoadedApp.getPrimaryApplication().getApplication();
		File marker = marker(application);
		try {
			if (on)
				marker.delete();
			else
				marker.createNewFile();
		} catch (IOException e) {
			Slog.w(TAG, "no marker of the standby", e);
		}
		send(application, on);
	}

	private static void send(Application application, boolean on) {
		Slog.i(TAG, "the screen is " + (on ? "on" : "off"));
		Intent intent = new Intent(on ? Intent.ACTION_SCREEN_ON : Intent.ACTION_SCREEN_OFF);
		application.sendBroadcast(intent.addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY | Intent.FLAG_RECEIVER_FOREGROUND));
	}

	private static native boolean native_run(int action);
	private static native void native_userActivity();
	private static native boolean native_watch();
	private static native boolean native_raise();
}
