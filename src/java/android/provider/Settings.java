package android.provider;

import android.atl.AtlExternalStorageProvider;
import android.atl.AtlServiceAccess;
import java.util.Map;
import java.util.List;
import java.util.HashMap;
import java.util.Collections;
import android.annotation.IntDef;
import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.util.AndroidException;
import android.util.Log;
import java.io.File;
import com.android.server.AtlUiModeManagerService;
import java.io.FileWriter;
import java.io.IOException;
import libcore.io.IoUtils;

public class Settings {
	public static final String AUTHORITY = "settings";
	public static final String ACTION_ACCESSIBILITY_SETTINGS = "android.settings.ACCESSIBILITY_SETTINGS";
	public static final String ACTION_ADD_ACCOUNT = "android.settings.ADD_ACCOUNT_SETTINGS";
	public static final String ACTION_AIRPLANE_MODE_SETTINGS = "android.settings.AIRPLANE_MODE_SETTINGS";
	public static final String ACTION_APN_SETTINGS = "android.settings.APN_SETTINGS";
	public static final String ACTION_APPLICATION_DETAILS_SETTINGS = "android.settings.APPLICATION_DETAILS_SETTINGS";
	public static final String ACTION_APPLICATION_DEVELOPMENT_SETTINGS = "android.settings.APPLICATION_DEVELOPMENT_SETTINGS";
	public static final String ACTION_APPLICATION_SETTINGS = "android.settings.APPLICATION_SETTINGS";
	public static final String ACTION_BLUETOOTH_SETTINGS = "android.settings.BLUETOOTH_SETTINGS";
	public static final String ACTION_DATA_ROAMING_SETTINGS = "android.settings.DATA_ROAMING_SETTINGS";
	public static final String ACTION_DATE_SETTINGS = "android.settings.DATE_SETTINGS";
	public static final String ACTION_DEVICE_INFO_SETTINGS = "android.settings.DEVICE_INFO_SETTINGS";
	public static final String ACTION_DISPLAY_SETTINGS = "android.settings.DISPLAY_SETTINGS";
	public static final String ACTION_INPUT_METHOD_SETTINGS = "android.settings.INPUT_METHOD_SETTINGS";
	public static final String ACTION_INPUT_METHOD_SUBTYPE_SETTINGS = "android.settings.INPUT_METHOD_SUBTYPE_SETTINGS";
	public static final String ACTION_INTERNAL_STORAGE_SETTINGS = "android.settings.INTERNAL_STORAGE_SETTINGS";
	public static final String ACTION_LOCALE_SETTINGS = "android.settings.LOCALE_SETTINGS";
	public static final String ACTION_LOCATION_SOURCE_SETTINGS = "android.settings.LOCATION_SOURCE_SETTINGS";
	public static final String ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS = "android.settings.MANAGE_ALL_APPLICATIONS_SETTINGS";
	public static final String ACTION_MANAGE_APPLICATIONS_SETTINGS = "android.settings.MANAGE_APPLICATIONS_SETTINGS";
	public static final String ACTION_MEMORY_CARD_SETTINGS = "android.settings.MEMORY_CARD_SETTINGS";
	public static final String ACTION_NETWORK_OPERATOR_SETTINGS = "android.settings.NETWORK_OPERATOR_SETTINGS";
	public static final String ACTION_NFCSHARING_SETTINGS = "android.settings.NFCSHARING_SETTINGS";
	public static final String ACTION_PRIVACY_SETTINGS = "android.settings.PRIVACY_SETTINGS";
	public static final String ACTION_QUICK_LAUNCH_SETTINGS = "android.settings.QUICK_LAUNCH_SETTINGS";
	public static final String ACTION_SEARCH_SETTINGS = "android.settings.SEARCH_SETTINGS";
	public static final String ACTION_SECURITY_SETTINGS = "android.settings.SECURITY_SETTINGS";
	public static final String ACTION_SETTINGS = "android.settings.SETTINGS";
	public static final String ACTION_SOUND_SETTINGS = "android.settings.SOUND_SETTINGS";
	public static final String ACTION_SYNC_SETTINGS = "android.settings.SYNC_SETTINGS";
	public static final String ACTION_USER_DICTIONARY_SETTINGS = "android.settings.USER_DICTIONARY_SETTINGS";
	public static final String ACTION_WIFI_IP_SETTINGS = "android.settings.WIFI_IP_SETTINGS";
	public static final String ACTION_WIFI_SETTINGS = "android.settings.WIFI_SETTINGS";
	public static final String ACTION_WIRELESS_SETTINGS = "android.settings.WIRELESS_SETTINGS";
	public static final String ACTION_NFC_SETTINGS = "android.settings.NFC_SETTINGS";
	public static final String ACTION_DREAM_SETTINGS = "android.settings.DREAM_SETTINGS";
	public static final String ACTION_CAPTIONING_SETTINGS = "android.settings.CAPTIONING_SETTINGS";
	public static final String ACTION_NFC_PAYMENT_SETTINGS = "android.settings.NFC_PAYMENT_SETTINGS";
	public static final String ACTION_PRINT_SETTINGS = "android.settings.PRINT_SETTINGS";
	public static final String ACTION_CAST_SETTINGS = "android.settings.CAST_SETTINGS";
	public static final String ACTION_HOME_SETTINGS = "android.settings.HOME_SETTINGS";
	public static final String ACTION_SHOW_REGULATORY_INFO = "android.settings.SHOW_REGULATORY_INFO";
	public static final String ACTION_USAGE_ACCESS_SETTINGS = "android.settings.USAGE_ACCESS_SETTINGS";
	public static final String ACTION_VOICE_INPUT_SETTINGS = "android.settings.VOICE_INPUT_SETTINGS";
	public static class NameValueTable implements BaseColumns {
		public static final String NAME = "name";
		public static final String VALUE = "value";

		public static Uri getUriFor(Uri uri, String name) {
			return Uri.withAppendedPath(uri, name);
		}
	}

	// The choices of the user in AtlServiceAccess stay after a restart of the app. The TV owns the other values.
	private static final java.util.List<String> USER_CHOICES = java.util.Arrays.asList("accessibility_enabled",
			AtlServiceAccess.ACCESSIBILITY_SERVICES, AtlServiceAccess.NOTIFICATION_LISTENERS,
			"ui_night_mode", "ui_night_mode_custom_start_time", "ui_night_mode_custom_end_time", "ui_night_mode_override_on", "ui_night_mode_override_off",
			AtlUiModeManagerService.APPLICATION_NIGHT_MODE);

	private static File choiceFile(String name) {
		return new File(Environment.getExternalStorageDirectory(), AtlExternalStorageProvider.ATL_PRIVATE_DIR + "/" + name);
	}

	/** @hide */
	public static String readChoice(String name) {
		File file = choiceFile(name);
		try {
			return file.exists() ? IoUtils.readFileAsString(file.getPath()) : null;
		} catch (IOException e) {
			Log.w("Settings", "Cannot read " + name, e);
			return null;
		}
	}

	private static void writeChoice(String name, String value) {
		File file = choiceFile(name);
		File next = new File(file.getPath() + ".new");
		file.getParentFile().mkdirs();
		try {
			try (FileWriter writer = new FileWriter(next)) {
				writer.write(value == null ? "" : value);
			}
			if (!next.renameTo(file))
				throw new IOException("Cannot rename " + next);
		} catch (IOException e) {
			Log.w("Settings", "Cannot save " + name, e);
		}
	}

	// There is no settings provider, so each table holds its defaults and the values that this process sets.
	private static final class Table {
		private final Uri uri;
		private final HashMap<String, String> values = new HashMap<>();

		Table(Uri uri, String... defaults) {
			this.uri = uri;
			for (int i = 0; i < defaults.length; i += 2)
				values.put(defaults[i], defaults[i + 1]);
		}

		synchronized String get(String name) {
			return values.get(name);
		}

		boolean put(ContentResolver resolver, String name, String value) {
			synchronized (this) {
				values.put(name, value);
			}
			if (USER_CHOICES.contains(name))
				writeChoice(name, value);
			resolver.notifyChange(Uri.withAppendedPath(uri, name), null);
			return true;
		}
	}

	// The kernel gives a new boot_id at each start of the TV, so the app counts the IDs that it sees.
	private static String bootCount() {
		File file = new File(Environment.getExternalStorageDirectory(), AtlExternalStorageProvider.ATL_PRIVATE_DIR + "/boot_count");
		try {
			String bootId = IoUtils.readFileAsString("/proc/sys/kernel/random/boot_id").trim();
			int count = 1;
			if (file.exists()) {
				String[] last = IoUtils.readFileAsString(file.getPath()).split(" ");
				count = Integer.parseInt(last[1]);
				if (last[0].equals(bootId))
					return last[1];
				count++;
			}
			file.getParentFile().mkdirs();
			try (FileWriter writer = new FileWriter(file)) {
				writer.write(bootId + " " + count);
			}
			return Integer.toString(count);
		} catch (IOException | RuntimeException e) {
			Log.w("Settings", "Cannot count the boots", e);
			return "1";
		}
	}

	private static String sAndroidId;

	/* Android 8 gives each app its own 64-bit ID that stays the same on the device. This hashes the Tizen device ID,
	   or the machine ID of a desktop, with the package name. */
	private static synchronized String androidId() {
		if (sAndroidId != null)
			return sAndroidId;
		String device = android.os.SystemProperties.tizenInfo("http://tizen.org/system/tizenid");
		if (device == null || device.isEmpty()) {
			try {
				device = IoUtils.readFileAsString("/etc/machine-id").trim();
			} catch (IOException e) {
				device = "atl";
			}
		}
		android.atl.AtlLoadedApp app = android.atl.AtlLoadedApp.getPrimaryApplication();
		String pkg = app != null ? app.pkg.packageName : "";
		try {
			byte[] hash = java.security.MessageDigest.getInstance("SHA-256").digest((device + "/" + pkg).getBytes(java.nio.charset.StandardCharsets.UTF_8));
			StringBuilder id = new StringBuilder();
			for (int i = 0; i < 8; i++)
				id.append(String.format("%02x", hash[i]));
			sAndroidId = id.toString();
		} catch (java.security.NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
		return sAndroidId;
	}

	public static final class Secure extends NameValueTable {
		public static final String SYNC_PARENT_SOUNDS = "sync_parent_sounds";
		public static final String SHOW_IME_WITH_HARD_KEYBOARD = "show_ime_with_hard_keyboard";
		public static final String ANDROID_ID = "android_id";
		public static final String TV_INPUT_HIDDEN_INPUTS = "tv_input_hidden_inputs";
		public static final String TV_INPUT_CUSTOM_LABELS = "tv_input_custom_labels";

		public static final Uri CONTENT_URI = Uri.parse("content://settings/secure");
		private static final Table table = new Table(CONTENT_URI,
				"advertising_id", "",
				"limit_ad_tracking", "1",
				"user_setup_complete", "1",
				"tv_user_setup_complete", "1",
				"notification_bubbles", "0",
				"accessibility_enabled", readChoice("accessibility_enabled"),
				AtlServiceAccess.ACCESSIBILITY_SERVICES, readChoice(AtlServiceAccess.ACCESSIBILITY_SERVICES),
				AtlServiceAccess.NOTIFICATION_LISTENERS, readChoice(AtlServiceAccess.NOTIFICATION_LISTENERS),
				"ui_night_mode", readChoice("ui_night_mode"),
				"ui_night_mode_custom_start_time", readChoice("ui_night_mode_custom_start_time"),
				"ui_night_mode_custom_end_time", readChoice("ui_night_mode_custom_end_time"),
				"ui_night_mode_override_on", readChoice("ui_night_mode_override_on"),
				"ui_night_mode_override_off", readChoice("ui_night_mode_override_off"),
				"accessibility_captioning_enabled", android.os.SystemProperties.native_setting(android.os.SystemProperties.SETTING_CAPTIONS));

		public static Uri getUriFor(String name) {
			return getUriFor(CONTENT_URI, name);
		}

		public static String getString(ContentResolver resolver, String name) {
			if (ANDROID_ID.equals(name))
				return androidId();
			return table.get(name);
		}

		public static String getStringForUser(ContentResolver resolver, String name, int userHandle) {
			return getString(resolver, name);
		}

		public static boolean putString(ContentResolver resolver, String name, String value) {
			return table.put(resolver, name, value);
		}

		public static boolean putStringForUser(ContentResolver resolver, String name, String value, int userHandle) {
			return putString(resolver, name, value);
		}

		public static int getInt(ContentResolver resolver, String name, int def) {
			String value = getString(resolver, name);
			try {
				return value != null ? Integer.parseInt(value) : def;
			} catch (NumberFormatException e) {
				return def;
			}
		}

		public static int getInt(ContentResolver resolver, String name) throws SettingNotFoundException {
			String value = getString(resolver, name);
			if (value == null)
				throw new SettingNotFoundException(name);
			try {
				return Integer.parseInt(value);
			} catch (NumberFormatException e) {
				throw new SettingNotFoundException(name);
			}
		}

		public static boolean putInt(ContentResolver resolver, String name, int value) {
			return putString(resolver, name, Integer.toString(value));
		}

		public static long getLong(ContentResolver resolver, String name, long def) {
			String value = getString(resolver, name);
			try {
				return value != null ? Long.parseLong(value) : def;
			} catch (NumberFormatException e) {
				return def;
			}
		}

		public static long getLong(ContentResolver resolver, String name) throws SettingNotFoundException {
			String value = getString(resolver, name);
			if (value == null)
				throw new SettingNotFoundException(name);
			try {
				return Long.parseLong(value);
			} catch (NumberFormatException e) {
				throw new SettingNotFoundException(name);
			}
		}

		public static boolean putLong(ContentResolver resolver, String name, long value) {
			return putString(resolver, name, Long.toString(value));
		}

		public static float getFloat(ContentResolver resolver, String name, float def) {
			String value = getString(resolver, name);
			try {
				return value != null ? Float.parseFloat(value) : def;
			} catch (NumberFormatException e) {
				return def;
			}
		}

		public static float getFloat(ContentResolver resolver, String name) throws SettingNotFoundException {
			String value = getString(resolver, name);
			if (value == null)
				throw new SettingNotFoundException(name);
			try {
				return Float.parseFloat(value);
			} catch (NumberFormatException e) {
				throw new SettingNotFoundException(name);
			}
		}

		public static boolean putFloat(ContentResolver resolver, String name, float value) {
			return putString(resolver, name, Float.toString(value));
		}

		public static int getIntForUser(ContentResolver resolver, String name, int def, int userHandle) {
			return getInt(resolver, name, def);
		}

		public static boolean putIntForUser(ContentResolver resolver, String name, int value, int userHandle) {
			return putInt(resolver, name, value);
		}

		public static final String DEFAULT_INPUT_METHOD = "default_input_method";
		public static final String SELECTED_INPUT_METHOD_SUBTYPE =
				"selected_input_method_subtype";
		public static final String AUTOFILL_USER_DATA_MAX_USER_DATA_SIZE =
				"autofill_user_data_max_user_data_size";
		public static final String AUTOFILL_USER_DATA_MAX_FIELD_CLASSIFICATION_IDS_SIZE =
				"autofill_user_data_max_field_classification_size";
		public static final String AUTOFILL_USER_DATA_MAX_CATEGORY_COUNT =
				"autofill_user_data_max_category_count";
		public static final String AUTOFILL_USER_DATA_MAX_VALUE_LENGTH =
				"autofill_user_data_max_value_length";
		public static final String AUTOFILL_USER_DATA_MIN_VALUE_LENGTH =
				"autofill_user_data_min_value_length";
		public static final String USER_SETUP_COMPLETE = "user_setup_complete";
		public static final String TV_USER_SETUP_COMPLETE = "tv_user_setup_complete";
		public static final String ACCESSIBILITY_CAPTIONING_ENABLED =
				"accessibility_captioning_enabled";
		public static final String ACCESSIBILITY_CAPTIONING_LOCALE =
				"accessibility_captioning_locale";
		public static final String ACCESSIBILITY_CAPTIONING_PRESET =
				"accessibility_captioning_preset";
		public static final String ACCESSIBILITY_CAPTIONING_BACKGROUND_COLOR =
				"accessibility_captioning_background_color";
		public static final String ACCESSIBILITY_CAPTIONING_FOREGROUND_COLOR =
				"accessibility_captioning_foreground_color";
		public static final String ACCESSIBILITY_CAPTIONING_EDGE_TYPE =
				"accessibility_captioning_edge_type";
		public static final String ACCESSIBILITY_CAPTIONING_EDGE_COLOR =
				"accessibility_captioning_edge_color";
		public static final String ACCESSIBILITY_CAPTIONING_WINDOW_COLOR =
				"accessibility_captioning_window_color";
		public static final String ACCESSIBILITY_CAPTIONING_TYPEFACE =
				"accessibility_captioning_typeface";
		public static final String ACCESSIBILITY_CAPTIONING_FONT_SCALE =
				"accessibility_captioning_font_scale";
		public static final String LONG_PRESS_TIMEOUT = "long_press_timeout";
		public static final String MULTI_PRESS_TIMEOUT = "multi_press_timeout";
	}

	public static final class System extends NameValueTable {
		public static final Uri CONTENT_URI = Uri.parse("content://settings/system");
		private static final Table table = new Table(CONTENT_URI,
				"accelerometer_rotation", "0",
				"always_finish_activities", "0",
				"font_scale", "1.0",
				"time_12_24", android.os.SystemProperties.native_setting(android.os.SystemProperties.SETTING_TIME_24_HOUR));

		public static final String RINGTONE = "ringtone";
		public static final Uri DEFAULT_RINGTONE_URI = getUriFor(RINGTONE);
		public static final String RINGTONE_CACHE = "ringtone_cache";
		public static final Uri RINGTONE_CACHE_URI = getUriFor(RINGTONE_CACHE);
		public static final String NOTIFICATION_SOUND = "notification_sound";
		public static final Uri DEFAULT_NOTIFICATION_URI = getUriFor(NOTIFICATION_SOUND);
		public static final String NOTIFICATION_SOUND_CACHE = "notification_sound_cache";
		public static final Uri NOTIFICATION_SOUND_CACHE_URI = getUriFor(NOTIFICATION_SOUND_CACHE);
		public static final String ALARM_ALERT = "alarm_alert";
		public static final Uri DEFAULT_ALARM_ALERT_URI = getUriFor(ALARM_ALERT);
		public static final String ALARM_ALERT_CACHE = "alarm_alert_cache";
		public static final Uri ALARM_ALERT_CACHE_URI = getUriFor(ALARM_ALERT_CACHE);

		public static final String HAPTIC_FEEDBACK_ENABLED = "haptic_feedback_enabled";
		public static final String TIME_12_24 = "time_12_24";
		public static final String FONT_SCALE = "font_scale";

		public static boolean canWrite(Context context) {
			return false;
		}

		public static Uri getUriFor(String name) {
			return getUriFor(CONTENT_URI, name);
		}

		public static String getString(ContentResolver resolver, String name) {
			return table.get(name);
		}

		public static String getStringForUser(ContentResolver resolver, String name, int userHandle) {
			return getString(resolver, name);
		}

		public static boolean putString(ContentResolver resolver, String name, String value) {
			return table.put(resolver, name, value);
		}

		public static boolean putStringForUser(ContentResolver resolver, String name, String value, int userHandle) {
			return putString(resolver, name, value);
		}

		public static int getInt(ContentResolver resolver, String name, int def) {
			String value = getString(resolver, name);
			try {
				return value != null ? Integer.parseInt(value) : def;
			} catch (NumberFormatException e) {
				return def;
			}
		}

		public static int getInt(ContentResolver resolver, String name) throws SettingNotFoundException {
			String value = getString(resolver, name);
			if (value == null)
				throw new SettingNotFoundException(name);
			try {
				return Integer.parseInt(value);
			} catch (NumberFormatException e) {
				throw new SettingNotFoundException(name);
			}
		}

		public static boolean putInt(ContentResolver resolver, String name, int value) {
			return putString(resolver, name, Integer.toString(value));
		}

		public static long getLong(ContentResolver resolver, String name, long def) {
			String value = getString(resolver, name);
			try {
				return value != null ? Long.parseLong(value) : def;
			} catch (NumberFormatException e) {
				return def;
			}
		}

		public static long getLong(ContentResolver resolver, String name) throws SettingNotFoundException {
			String value = getString(resolver, name);
			if (value == null)
				throw new SettingNotFoundException(name);
			try {
				return Long.parseLong(value);
			} catch (NumberFormatException e) {
				throw new SettingNotFoundException(name);
			}
		}

		public static boolean putLong(ContentResolver resolver, String name, long value) {
			return putString(resolver, name, Long.toString(value));
		}

		public static float getFloat(ContentResolver resolver, String name, float def) {
			String value = getString(resolver, name);
			try {
				return value != null ? Float.parseFloat(value) : def;
			} catch (NumberFormatException e) {
				return def;
			}
		}

		public static float getFloat(ContentResolver resolver, String name) throws SettingNotFoundException {
			String value = getString(resolver, name);
			if (value == null)
				throw new SettingNotFoundException(name);
			try {
				return Float.parseFloat(value);
			} catch (NumberFormatException e) {
				throw new SettingNotFoundException(name);
			}
		}

		public static boolean putFloat(ContentResolver resolver, String name, float value) {
			return putString(resolver, name, Float.toString(value));
		}

		public static int getIntForUser(ContentResolver resolver, String name, int def, int userHandle) {
			return getInt(resolver, name, def);
		}

		public static boolean putIntForUser(ContentResolver resolver, String name, int value, int userHandle) {
			return putInt(resolver, name, value);
		}

		public static final String TEXT_AUTO_REPLACE = "auto_replace";
		public static final String TEXT_AUTO_CAPS = "auto_caps";
		public static final String TEXT_AUTO_PUNCTUATE = "auto_punctuate";
		public static final String TEXT_SHOW_PASSWORD = "show_password";
	}

	public static final class Global extends NameValueTable {
		public static final String BOOT_COUNT = "boot_count";
		/** @hide */
		public static final String ZEN_MODE = "zen_mode";
		/** @hide */
		public static final int ZEN_MODE_OFF = 0;
		/** @hide */
		public static final int ZEN_MODE_IMPORTANT_INTERRUPTIONS = 1;
		/** @hide */
		public static final int ZEN_MODE_NO_INTERRUPTIONS = 2;
		/** @hide */
		public static final int ZEN_MODE_ALARMS = 3;
		/** @hide */
		public static final String SQLITE_COMPATIBILITY_WAL_FLAGS = "sqlite_compatibility_wal_flags";
		/** @hide */
		public static final String SEND_ACTION_APP_ERROR = "send_action_app_error";
		/** @hide */
		public static final String CHAINED_BATTERY_ATTRIBUTION_ENABLED = "chained_battery_attribution_enabled";

		public static final Uri CONTENT_URI = Uri.parse("content://settings/global");
		private static final Table table = new Table(CONTENT_URI,
				BOOT_COUNT, bootCount(),
				"animator_duration_scale", "1.0",
				"device_name", android.os.SystemProperties.native_setting(android.os.SystemProperties.SETTING_DEVICE_NAME));

		public static Uri getUriFor(String name) {
			return getUriFor(CONTENT_URI, name);
		}

		public static String getString(ContentResolver resolver, String name) {
			return table.get(name);
		}

		public static String getStringForUser(ContentResolver resolver, String name, int userHandle) {
			return getString(resolver, name);
		}

		public static boolean putString(ContentResolver resolver, String name, String value) {
			return table.put(resolver, name, value);
		}

		public static boolean putStringForUser(ContentResolver resolver, String name, String value, int userHandle) {
			return putString(resolver, name, value);
		}

		public static int getInt(ContentResolver resolver, String name, int def) {
			String value = getString(resolver, name);
			try {
				return value != null ? Integer.parseInt(value) : def;
			} catch (NumberFormatException e) {
				return def;
			}
		}

		public static int getInt(ContentResolver resolver, String name) throws SettingNotFoundException {
			String value = getString(resolver, name);
			if (value == null)
				throw new SettingNotFoundException(name);
			try {
				return Integer.parseInt(value);
			} catch (NumberFormatException e) {
				throw new SettingNotFoundException(name);
			}
		}

		public static boolean putInt(ContentResolver resolver, String name, int value) {
			return putString(resolver, name, Integer.toString(value));
		}

		public static long getLong(ContentResolver resolver, String name, long def) {
			String value = getString(resolver, name);
			try {
				return value != null ? Long.parseLong(value) : def;
			} catch (NumberFormatException e) {
				return def;
			}
		}

		public static long getLong(ContentResolver resolver, String name) throws SettingNotFoundException {
			String value = getString(resolver, name);
			if (value == null)
				throw new SettingNotFoundException(name);
			try {
				return Long.parseLong(value);
			} catch (NumberFormatException e) {
				throw new SettingNotFoundException(name);
			}
		}

		public static boolean putLong(ContentResolver resolver, String name, long value) {
			return putString(resolver, name, Long.toString(value));
		}

		public static float getFloat(ContentResolver resolver, String name, float def) {
			String value = getString(resolver, name);
			try {
				return value != null ? Float.parseFloat(value) : def;
			} catch (NumberFormatException e) {
				return def;
			}
		}

		public static float getFloat(ContentResolver resolver, String name) throws SettingNotFoundException {
			String value = getString(resolver, name);
			if (value == null)
				throw new SettingNotFoundException(name);
			try {
				return Float.parseFloat(value);
			} catch (NumberFormatException e) {
				throw new SettingNotFoundException(name);
			}
		}

		public static boolean putFloat(ContentResolver resolver, String name, float value) {
			return putString(resolver, name, Float.toString(value));
		}

		public static int getIntForUser(ContentResolver resolver, String name, int def, int userHandle) {
			return getInt(resolver, name, def);
		}

		public static boolean putIntForUser(ContentResolver resolver, String name, int value, int userHandle) {
			return putInt(resolver, name, value);
		}

		public static final String DEVELOPMENT_FORCE_RESIZABLE_ACTIVITIES
				= "force_resizable_activities";
		public static final String DEVELOPMENT_RENDER_SHADOWS_IN_COMPOSITOR =
				"render_shadows_in_compositor";
		public static final String DEVELOPMENT_USE_BLAST_ADAPTER_SV =
				"use_blast_adapter_sv";
		public static final String DEBUG_VIEW_ATTRIBUTES_APPLICATION_PACKAGE = "debug_view_attributes_application_package";
		public static final String DEVICE_PROVISIONED = "device_provisioned";

		/** @hide */
		public static String zenModeToString(int mode) {
			if (mode == ZEN_MODE_IMPORTANT_INTERRUPTIONS)
				return "ZEN_MODE_IMPORTANT_INTERRUPTIONS";
			if (mode == ZEN_MODE_ALARMS)
				return "ZEN_MODE_ALARMS";
			if (mode == ZEN_MODE_NO_INTERRUPTIONS)
				return "ZEN_MODE_NO_INTERRUPTIONS";
			return "ZEN_MODE_OFF";
		}

		/** @hide */
		public static boolean isValidZenMode(int value) {
			return value >= ZEN_MODE_OFF && value <= ZEN_MODE_ALARMS;
		}
	}

	public static class SettingNotFoundException extends AndroidException {
		public SettingNotFoundException(String msg) {
			super(msg);
		}
	}

	public static boolean canDrawOverlays(Context context) {
		return true;
	}

	public static final String ACTION_USER_DICTIONARY_INSERT =
			"com.android.settings.USER_DICTIONARY_INSERT";

	@IntDef({})
	public @interface ResetMode {}

	// The device configuration has no server, so it holds only the values that this process sets.
	public static final class Config extends NameValueTable {
		@IntDef({})
		public @interface SyncDisabledMode {}

		private static final HashMap<String, String> values = new HashMap<>();

		public static synchronized Map<String, String> getStrings(ContentResolver resolver, String namespace, List<String> names) {
			HashMap<String, String> result = new HashMap<>();
			for (Map.Entry<String, String> entry : values.entrySet()) {
				if (!entry.getKey().startsWith(namespace + "/"))
					continue;
				String name = entry.getKey().substring(namespace.length() + 1);
				if (names.isEmpty() || names.contains(name))
					result.put(name, entry.getValue());
			}
			return result;
		}

		public static synchronized boolean putString(ContentResolver resolver, String namespace, String name, String value, boolean makeDefault) {
			values.put(namespace + "/" + name, value);
			return true;
		}

		public static synchronized boolean setStrings(ContentResolver resolver, String namespace, Map<String, String> keyValues) {
			values.keySet().removeIf(new java.util.function.Predicate<String>() {
				@Override
				public boolean test(String key) {
					return key.startsWith(namespace + "/");
				}
			});
			for (Map.Entry<String, String> entry : keyValues.entrySet())
				values.put(namespace + "/" + entry.getKey(), entry.getValue());
			return true;
		}

		public static synchronized void resetToDefaults(ContentResolver resolver, int resetMode, String namespace) {
			setStrings(resolver, namespace, Collections.<String, String>emptyMap());
		}

		public static void setSyncDisabled(ContentResolver resolver, int disableSyncMode) {}

		public static boolean isSyncDisabled(ContentResolver resolver) {
			return false;
		}
	}
}
