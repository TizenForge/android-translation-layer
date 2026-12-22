package android.app;

import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.res.Configuration;
import android.database.Cursor;
import android.net.Uri;
import android.media.session.MediaSessionManager;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManagerGlobal;
import com.android.server.AtlUiModeManagerService;
import com.android.server.notification.AtlNotificationManagerService;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The commands of the Android shell that have a meaning in one process. All others give an empty output. */
final class ShellCommand {
	// The index is the UiModeManager.MODE_NIGHT_* value.
	private static final List<String> NIGHT_MODES = Arrays.asList("auto", "no", "yes", "custom");

	private ShellCommand() {}

	static String run(Instrumentation instrumentation, String commandLine) {
		String command = commandLine.trim();
		String[] words = command.replaceFirst("^settings --user \\S+ ", "settings ").replaceFirst("^(settings \\S+) --user \\S+ ", "$1 ").split("\\s+");
		if (words.length >= 4 && words[0].equals("settings"))
			return settings(instrumentation, words);
		if (words.length >= 3 && words[0].equals("appops"))
			return appOps(words);
		if (command.startsWith("cmd uimode night"))
			return night(instrumentation, words.length > 3 ? words[3] : null);
		if (words.length >= 4 && words[0].equals("content") && words[1].equals("query"))
			return query(words);
		if (command.startsWith("cmd activity fgs-notification-rate-limit "))
			ActiveServices.setFgsDeferralRateLimited(words[3].equals("enable"));
		if (words.length == 5 && command.startsWith("cmd uimode time "))
			nightTime(words[3], words[4]);
		if (command.startsWith("cmd notification allow_dnd") || command.startsWith("cmd notification disallow_dnd"))
			AtlNotificationManagerService.getInstance().setPolicyAccess(words[2].equals("allow_dnd"));
		if (words.length >= 4 && (command.startsWith("cmd notification allow_listener") || command.startsWith("cmd notification disallow_listener")))
			AtlNotificationManagerService.getInstance().setNotificationListenerAccessGranted(ComponentName.unflattenFromString(words[3]), words[2].equals("allow_listener"), false);
		if (words.length >= 3 && words[0].equals("input") && words[1].equals("keyevent"))
			key(instrumentation, words);
		return "";
	}

	private static String settings(Instrumentation instrumentation, String[] words) {
		ContentResolver resolver = ActivityThread.currentApplication().getContentResolver();
		String name = words[3];
		boolean get = words[1].equals("get");
		String value = words[1].equals("put") && words.length > 4 ? words[4] : null;
		String result;
		switch (words[2]) {
			case "system":
				result = get ? Settings.System.getString(resolver, name) : Boolean.toString(Settings.System.putString(resolver, name, value));
				break;
			case "secure":
				result = get ? Settings.Secure.getString(resolver, name) : Boolean.toString(Settings.Secure.putString(resolver, name, value));
				break;
			default:
				result = get ? Settings.Global.getString(resolver, name) : Boolean.toString(Settings.Global.putString(resolver, name, value));
				break;
		}
		if (!get && name.equals(Settings.Global.DEBUG_VIEW_ATTRIBUTES_APPLICATION_PACKAGE))
			View.sDebugViewAttributes = ActivityThread.currentPackageName().equals(value);
		if (!get && words[2].equals("system") && name.equals(Settings.System.FONT_SCALE))
			fontScale(instrumentation, value);
		return get ? result + "\n" : "";
	}

	private static String query(String[] words) {
		Uri uri = null;
		String[] projection = null;
		for (int i = 2; i + 1 < words.length; i += 2) {
			if (words[i].equals("--uri"))
				uri = Uri.parse(words[i + 1]);
			else if (words[i].equals("--projection"))
				projection = words[i + 1].split(":");
		}
		try (Cursor cursor = ActivityThread.currentApplication().getContentResolver().query(uri, projection, null, null)) {
			if (cursor == null || !cursor.moveToFirst())
				return "No result found.\n";
			StringBuilder result = new StringBuilder();
			do {
				result.append("Row: ").append(cursor.getPosition()).append(' ');
				for (int i = 0; i < cursor.getColumnCount(); i++) {
					String value = cursor.getType(i) == Cursor.FIELD_TYPE_BLOB ? "BLOB" : cursor.getString(i);
					result.append(i == 0 ? "" : ", ").append(cursor.getColumnName(i)).append('=').append(value == null ? "NULL" : value);
				}
				result.append('\n');
			} while (cursor.moveToNext());
			return result.toString();
		}
	}

	private static String appOps(String[] words) {
		ArrayList<String> args = new ArrayList<>();
		for (int i = 2; i < words.length; i++) {
			if (words[i].equals("--user"))
				i++;
			else if (!words[i].equals("--uid"))
				args.add(words[i]);
		}
		AppOpsManager manager = ActivityThread.currentApplication().getSystemService(AppOpsManager.class);
		int uid = Process.myUid();
		switch (words[1]) {
			case "set":
				if (args.size() >= 3)
					manager.setMode(op(args.get(1)), uid, args.get(0), Arrays.asList(AppOpsManager.MODE_NAMES).indexOf(args.get(2)));
				return "";
			case "get": {
				if (args.size() < 2)
					return "No operations.\n";
				int op = op(args.get(1));
				return AppOpsManager.opToName(op) + ": " + AppOpsManager.modeToName(manager.unsafeCheckOpRawNoThrow(op, uid, args.get(0))) + "\n";
			}
			case "reset":
				manager.resetAllModes();
				return "Reset all modes for: current user, all packages\n";
			default:
				return "";
		}
	}

	private static int op(String name) {
		return name.startsWith("android:") ? AppOpsManager.strOpToOp(name) : AppOpsManager.strDebugOpToOp(name);
	}

	private static String night(Instrumentation instrumentation, String mode) {
		AtlUiModeManagerService service = AtlUiModeManagerService.getInstance();
		if (mode != null) {
			int value = NIGHT_MODES.indexOf(mode);
			if (value < 0)
				return "Error: mode must be 'yes', 'no', or 'auto', or 'custom'\n";
			service.setNightMode(value);
			waitForMainThread(instrumentation);
		}
		return "Night mode: " + NIGHT_MODES.get(service.getNightMode()) + "\n";
	}

	private static void nightTime(String end, String time) {
		long micros = LocalTime.parse(time).toNanoOfDay() / 1000;
		if (end.equals("start"))
			AtlUiModeManagerService.getInstance().setCustomNightModeStart(micros);
		else
			AtlUiModeManagerService.getInstance().setCustomNightModeEnd(micros);
	}

	private static void waitForMainThread(Instrumentation instrumentation) {
		instrumentation.runOnMainSync(new Runnable() {
			@Override
			public void run() {}
		});
	}

	private static void fontScale(Instrumentation instrumentation, String value) {
		final float scale;
		try {
			scale = value == null ? 1 : Float.parseFloat(value);
		} catch (NumberFormatException e) {
			return;
		}
		instrumentation.runOnMainSync(new Runnable() {
			@Override
			public void run() {
				Configuration config = new Configuration(ContextImpl.sys_config);
				config.fontScale = scale;
				ActivityThread.handleSystemConfigurationChanged(config);
			}
		});
	}


	private static void key(Instrumentation instrumentation, String[] words) {
		boolean longPress = words[2].equals("--longpress");
		String name = words[words.length - 1];
		int code = KeyEvent.keyCodeFromString(name);
		long now = SystemClock.uptimeMillis();
		for (int repeat = 0; repeat <= (longPress ? 1 : 0); repeat++)
			key(instrumentation, new KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, repeat, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, repeat > 0 ? KeyEvent.FLAG_LONG_PRESS : 0, InputDevice.SOURCE_KEYBOARD));
		key(instrumentation, new KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD));
	}

	// Without a window of the app the system gives a media key to the media session.
	private static void key(Instrumentation instrumentation, KeyEvent event) {
		if (KeyEvent.isMediaSessionKey(event.getKeyCode()) && WindowManagerGlobal.getInstance().getViewRootNames().length == 0)
			ActivityThread.currentApplication().getSystemService(MediaSessionManager.class).dispatchMediaKeyEventAsSystemService(event);
		else
			instrumentation.injectTrustedInputEvent(event);
	}

}
