package android.os;

import java.util.ArrayList;
import java.util.Properties;

public class SystemProperties {
	private static final Properties properties = new Properties();

	static {
		// A session of PackageInstaller then writes to a plain file descriptor and needs no FileBridge thread.
		properties.put("fw.revocable_fd", "true");
		properties.put("ro.product.brand", "google");
		properties.put("ro.build.tags", "release-keys");
		properties.put("ro.build.type", "user");
		properties.put("ro.product.first_api_level", "31");
		properties.put("ro.sf.lcd_density", "320");
		// 0 is the HDMI-CEC address type of a TV. Apps take a device without this value for a playback box with an external screen.
		if (System.getenv("ATL_IS_TELEVISION") != null)
			properties.put("ro.hdmi.device_type", "0");
		String arch = System.getProperty("os.arch");
		if (arch.equals("x86_64")) {
			properties.put("ro.product.cpu.abi", "x86_64");
			properties.put("ro.product.cpu.abi2", "x86");
			properties.put("ro.product.cpu.abilist", "x86_64,x86");
			properties.put("ro.product.cpu.abilist64", "x86_64");
			properties.put("ro.product.cpu.abilist32", "x86");
		} else if (arch.equals("aarch64")) {
			properties.put("ro.product.cpu.abi", "arm64-v8a");
			properties.put("ro.product.cpu.abilist", "arm64-v8a");
			properties.put("ro.product.cpu.abilist64", "arm64-v8a");
		} else if (arch.startsWith("arm")) {
			properties.put("ro.product.cpu.abi", "armeabi-v7a");
			properties.put("ro.product.cpu.abi2", "armeabi");
			properties.put("ro.product.cpu.abilist", "armeabi-v7a,armeabi");
			properties.put("ro.product.cpu.abilist32", "armeabi-v7a,armeabi");
			properties.put("ro.product.cpu.abilist64", "");
		}
		// the date of android-12.0.0_r16, because apps parse it as a date
		properties.put("ro.build.version.security_patch", "2021-12-05");
		properties.put("ro.build.date.utc", "1638662400");
		putTizen("ro.product.manufacturer", "http://tizen.org/system/manufacturer");
		putTizen("ro.product.model", "http://tizen.org/system/model_name");
		putTizen("ro.hardware", "http://tizen.org/system/platform.processor");
		putTizen("ro.soc.model", "http://tizen.org/system/platform.processor");
		putTizen("ro.build.id", "http://tizen.org/system/build.id");
		putTizen("ro.build.display.id", "http://tizen.org/system/build.string");
		// Samsung devices report the lower-case company name, and apps compare against it
		String manufacturer = properties.getProperty("ro.product.manufacturer");
		if (manufacturer != null && manufacturer.toLowerCase().startsWith("samsung")) {
			properties.put("ro.product.manufacturer", "samsung");
			properties.put("ro.product.brand", "samsung");
		}
		// the newer OpenGL ES version of the driver and of the Tizen feature keys, in the 0xMMMMmmmm form of ConfigurationInfo
		int gles = native_gles_version();
		String[][] keys = {{"3_2", "196610"}, {"3_1", "196609"}, {"3_0", "196608"}, {"2_0", "131072"}};
		for (String[] version : keys) {
			if ("true".equals(native_tizen("http://tizen.org/feature/opengles.version." + version[0]))) {
				gles = Math.max(gles, Integer.parseInt(version[1]));
				break;
			}
		}
		if (gles > 0)
			properties.put("ro.opengles.version", Integer.toString(gles));
		String model = properties.getProperty("ro.product.model");
		if (model != null) {
			properties.put("ro.product.name", model);
			properties.put("ro.product.device", model);
		}
	}

	private static void putTizen(String property, String key) {
		String value = native_tizen(key);
		if (value != null && !value.isEmpty())
			properties.put(property, value);
	}

	/* the value of a Tizen system information key as text, or null when the TV or the desktop does not have it */
	private static native String native_tizen(String key);

	private static native int native_gles_version();

	/** @hide */
	public static final int SETTING_DEVICE_NAME = 0;
	/** @hide */
	public static final int SETTING_COUNTRY = 1;
	/** @hide */
	public static final int SETTING_TIME_24_HOUR = 2;
	/** @hide */
	public static final int SETTING_PROXY = 3;
	/** @hide */
	public static final int SETTING_CAPTIONS = 4;
	/** @hide */
	public static final int SETTING_VOICE_GUIDE = 5;

	/** @hide the TV setting as text, or null when the TV or the desktop does not give it */
	public static native String native_setting(int which);

	/** @hide */
	public static String tizenInfo(String key) {
		return native_tizen(key);
	}

	/** @hide */
	public static boolean tizenFeature(String key) {
		return "true".equals(native_tizen(key));
	}

	private static native String native_get(String key, String def);

	private static String value(String prop) {
		String val = properties.getProperty(prop);
		return val != null ? val : native_get(prop, null);
	}

	public static String get(String prop) {
		return get(prop, "");
	}

	public static String get(String prop, String def) {
		String val = value(prop);
		return val != null && !val.isEmpty() ? val : def;
	}

	public static boolean getBoolean(String prop, boolean def) {
		switch (get(prop)) {
			case "1":
			case "y":
			case "yes":
			case "on":
			case "true":
				return true;
			case "0":
			case "n":
			case "no":
			case "off":
			case "false":
				return false;
			default:
				return def;
		}
	}

	public static int getInt(String prop, int def) {
		String val = value(prop);
		try {
			return val == null || val.isEmpty() ? def : Integer.decode(val).intValue();
		} catch (NumberFormatException e) {
			return def;
		}
	}

	public static long getLong(String prop, long def) {
		String val = value(prop);
		try {
			return val == null || val.isEmpty() ? def : Long.decode(val).longValue();
		} catch (NumberFormatException e) {
			return def;
		}
	}

	private static final ArrayList<Runnable> changeCallbacks = new ArrayList<>();

	public static void addChangeCallback(Runnable callback) {
		synchronized (changeCallbacks) {
			changeCallbacks.add(callback);
		}
	}

	public static void set(String key, String val) {
		if (val == null)
			properties.remove(key);
		else
			properties.put(key, val);
		ArrayList<Runnable> callbacks;
		synchronized (changeCallbacks) {
			callbacks = new ArrayList<>(changeCallbacks);
		}
		for (Runnable callback : callbacks)
			callback.run();
	}

	public static Handle find(String name) {
		return value(name) != null ? new Handle(name) : null;
	}

	public static final class Handle {
		private final String name;

		private Handle(String name) {
			this.name = name;
		}

		public String get() {
			return SystemProperties.get(name);
		}

		public int getInt(int def) {
			return SystemProperties.getInt(name, def);
		}

		public long getLong(long def) {
			return SystemProperties.getLong(name, def);
		}

		public boolean getBoolean(boolean def) {
			return SystemProperties.getBoolean(name, def);
		}
	}
}
