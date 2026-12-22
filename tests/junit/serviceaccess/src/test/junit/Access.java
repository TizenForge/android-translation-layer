package test.junit;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.Settings;
import java.io.FileInputStream;
import java.io.IOException;

/** Sets the choice of the user. Android needs the shell for it, and ATL lets the app set its own value. */
final class Access {
	private static final long TIMEOUT = 5000;

	interface Condition {
		boolean met();
	}

	private Access() {}

	static void set(Instrumentation instrumentation, String setting, Class<?> service) {
		String value = service == null ? "" : new ComponentName(instrumentation.getContext(), service).flattenToString();
		ContentResolver resolver = instrumentation.getContext().getContentResolver();
		try {
			Settings.Secure.putString(resolver, setting, value);
		} catch (SecurityException e) {
			shell(instrumentation, value.isEmpty() ? "settings delete secure " + setting : "settings put secure " + setting + " " + value);
		}
	}

	static void allowListener(Instrumentation instrumentation, Class<?> service, boolean allow) {
		String value = new ComponentName(instrumentation.getContext(), service).flattenToString();
		try {
			Settings.Secure.putString(instrumentation.getContext().getContentResolver(), "enabled_notification_listeners", allow ? value : "");
		} catch (SecurityException e) {
			shell(instrumentation, "cmd notification " + (allow ? "allow_listener " : "disallow_listener ") + value);
		}
	}

	private static void shell(Instrumentation instrumentation, String command) {
		UiAutomation automation = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
		try (ParcelFileDescriptor output = automation.executeShellCommand(command); FileInputStream in = new FileInputStream(output.getFileDescriptor())) {
			while (in.read() >= 0)
				;
		} catch (IOException e) {
			throw new IllegalStateException(command, e);
		}
	}

	static boolean waitFor(Condition condition) {
		long end = SystemClock.uptimeMillis() + TIMEOUT;
		while (!condition.met()) {
			if (SystemClock.uptimeMillis() > end)
				return false;
			SystemClock.sleep(20);
		}
		return true;
	}
}
