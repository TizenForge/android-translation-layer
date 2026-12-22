package android.atl;

import android.content.ComponentName;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.Slog;
import java.util.ArrayList;

/**
 * The restart of an app by a component in another process, as ProcessPhoenix does it: the component ends the main process,
 * starts the first activity of the new process and ends its own process. All components run in one process, so the app
 * ends, and the app manager of the TV starts it again with the intent of the last activity.
 */
public final class AtlRestart {
	private static final String TAG = "AtlRestart";
	// The component ends its process right after the starts. Without that, the restart happens anyway.
	private static final long EXIT_TIMEOUT_MILLIS = 2000;

	private static ArrayList<Intent> intents;

	private AtlRestart() {}

	/** Called for Process.killProcess(Process.myPid()). True when the process does not end yet, because a restart begins. */
	public static synchronized boolean begin() {
		if (intents != null)
			return true;
		AtlLoadedApp app = AtlLoadedApp.getPrimaryApplication();
		String processName = app.pkg.applicationInfo.processName;
		boolean main = Looper.myLooper() == Looper.getMainLooper();
		if (!(main && android.app.ActivityThread.hasActivityOfOtherProcess(processName)) && !app.hasServiceOfOtherProcess())
			return false;
		Slog.i(TAG, "a component of another process ends the app");
		intents = new ArrayList<>();
		Runtime.getRuntime().addShutdownHook(new Thread(AtlRestart::send));
		new Handler(Looper.getMainLooper()).postDelayed(AtlRestart::end, EXIT_TIMEOUT_MILLIS);
		return true;
	}

	/** Keeps an activity start for the new process while a restart begins. True when the start is kept. */
	public static synchronized boolean keep(Intent intent, String className) {
		if (intents == null)
			return false;
		Intent kept = new Intent(intent);
		if (className != null)
			kept.setComponent(new ComponentName(AtlLoadedApp.getPrimaryApplication().pkg.packageName, className));
		intents.add(kept);
		return true;
	}

	private static void end() {
		boolean restart;
		synchronized (AtlRestart.class) {
			restart = !intents.isEmpty();
		}
		if (restart)
			System.exit(0);
		else
			Process.sendSignal(Process.myPid(), Process.SIGNAL_KILL);
	}

	/** On the end of the process: the app starts again only when the component started an activity. */
	private static synchronized void send() {
		if (intents.isEmpty())
			return;
		// The activities below the last one get no intent, as a new start of the app shows only the top one.
		Intent top = intents.get(intents.size() - 1);
		if (!AtlTizenApps.native_restart(top.toUri(Intent.URI_INTENT_SCHEME)))
			Slog.w(TAG, "the app does not start again");
	}
}
