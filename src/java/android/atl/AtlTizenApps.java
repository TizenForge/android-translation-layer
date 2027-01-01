package android.atl;

import android.app.Application;
import android.app.ContextImpl;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageParser;
import android.content.pm.ResolveInfo;
import android.content.pm.Signature;
import android.content.res.ApkAssets;
import android.content.res.AssetFileDescriptor;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.media.tv.TvContract;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.Base64;
import android.util.Slog;
import android.widget.Toast;
import com.android.internal.os.BackgroundThread;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.xmlpull.v1.XmlPullParserException;

/**
 * Shows the Tizen apps of the TV as Android packages to an app whose manifest asks for the launcher activities.
 * The package name is the Tizen application ID. tizen-app.apk gives the manifest and the resource table of each package.
 * An Android app of ATL has its own APK, so the package has the name, the version and the signature of that APK.
 * The app can see and start these apps, but it cannot call their services, providers or receivers. docs/architecture.md has the
 * reason in "Other apps of the TV".
 */
public final class AtlTizenApps {
	private static final String TAG = "AtlTizenApps";
	private static final String SETTINGS = "org.tizen.menu";
	// The network setup of the TV starts alone, with the choice of WiFi or cable. The other pages of the settings cannot.
	private static final String NETWORK_SETTINGS = "org.tizen.NetworkSetting-Tizen";
	private static final String SAMSUNG_HOME = "com.samsung.tv.csfs";
	private static final String SCREEN_SAVER = "com.samsung.tv.glscreensaver-launcher";
	// Launchers start the dream of Android with this activity of the system.
	private static final ComponentName DREAM = new ComponentName("com.android.systemui", "com.android.systemui.Somnambulator");
	private static final float BANNER_RATIO = 1.5f;
	private static final int BANNER_WIDTH = 640;
	private static final int BANNER_HEIGHT = 360;

	public interface Listener {
		void onPackageEvent(String action, String packageName);
	}

	private static final class Entry {
		final String line;
		final String[] fields;
		final String tizenId;
		final String packageName;
		/** An Android app has its own APK. The package of a native app is made at its first use. */
		final boolean android;
		private AtlLoadedApp app;

		Entry(String line, String[] fields) {
			this.line = line;
			this.fields = fields;
			tizenId = fields[0];
			if (!fields[4].isEmpty()) {
				try {
					app = AtlLoadedApp.loadForeign(fields[4]);
				} catch (IOException e) {
					Slog.w(TAG, "the APK of " + tizenId + " is not readable: " + e.getMessage());
				}
			}
			android = app != null;
			packageName = android ? app.pkg.packageName : tizenId;
		}

		synchronized AtlLoadedApp app() {
			if (app == null) {
				try {
					app = createApp(tizenId, fields[1], fields[2], fields[3].equals("1"));
				} catch (IOException e) {
					throw new IllegalStateException("no package for " + tizenId, e);
				}
			}
			return app;
		}
	}

	private static final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
	/** The apps that this process reports. */
	private static Map<String, Entry> entries;
	/** The newest list. It becomes the reported list on the main thread. */
	private static volatile Map<String, Entry> latest;
	private static final Object reading = new Object();

	private AtlTizenApps() {}

	public static boolean visible() {
		PackageParser.Package pkg = AtlLoadedApp.getPrimaryApplication().pkg;
		return pkg.queriesLauncherActivities || pkg.requestedPermissions.contains("android.permission.QUERY_ALL_PACKAGES");
	}

	public static boolean isLauncher() {
		for (PackageParser.Activity activity : AtlLoadedApp.getPrimaryApplication().pkg.activities) {
			for (PackageParser.ActivityIntentInfo filter : activity.intents) {
				if (filter.hasCategory(Intent.CATEGORY_HOME))
					return true;
			}
		}
		return false;
	}

	/** All apps of the TV. An app that does not see the launcher activities needs only the Android apps. */
	private static synchronized Map<String, Entry> all() {
		if (entries == null) {
			native_watch();
			latest = load(Collections.emptyMap());
			entries = latest;
		}
		return entries;
	}

	/** Makes the packages of all apps beside the start of a launcher. Another app reads the list when it asks for an app. */
	public static void preload() {
		if (!isLauncher())
			return;
		new Thread(() -> {
			for (Entry entry : all().values())
				entry.app();
		}, "TizenApps").start();
	}

	/** The apps that this app can see. */
	private static Map<String, Entry> entries() {
		if (visible())
			return all();
		PackageParser.Package pkg = AtlLoadedApp.getPrimaryApplication().pkg;
		// Android filters the packages only for an app that targets Android 11 or later.
		if (pkg.applicationInfo.targetSdkVersion < Build.VERSION_CODES.R)
			return all();
		if (!pkg.hasQueries())
			return Collections.emptyMap();
		LinkedHashMap<String, Entry> seen = new LinkedHashMap<>();
		for (Map.Entry<String, Entry> entry : all().entrySet()) {
			if (pkg.queries(entry.getValue().app().pkg))
				seen.put(entry.getKey(), entry.getValue());
		}
		return seen;
	}

	private static Map<String, Entry> load(Map<String, Entry> known) {
		long start = SystemClock.uptimeMillis();
		LinkedHashMap<String, Entry> loaded = new LinkedHashMap<>();
		HashMap<String, Entry> knownLines = new HashMap<>();
		boolean onlyAndroid = !visible();
		for (Entry entry : known.values())
			knownLines.put(entry.line, entry);
		for (String line : native_list(isLauncher()).split("\n")) {
			String[] fields = line.split("\t", -1);
			if (fields.length != 6 || (onlyAndroid && fields[4].isEmpty()))
				continue;
			Entry entry = knownLines.get(line);
			if (entry == null)
				entry = new Entry(line, fields);
			loaded.put(entry.packageName, entry);
		}
		Slog.i(TAG, loaded.size() + " Tizen apps in " + (SystemClock.uptimeMillis() - start) + " ms");
		return Collections.unmodifiableMap(loaded);
	}

	private static String templatePath() {
		return new File(AtlPaths.framework_jar.getParentFile(), "tizen-app.apk").getPath();
	}

	/** Opens an XML resource of tizen-app.apk. */
	public static XmlResourceParser openTemplateXml(String name) {
		try {
			AssetManager assets = new AssetManager.Builder().addApkAssets(ApkAssets.loadFromPath(templatePath())).build();
			return assets.openXmlResourceParser(assets.getApkAssets().length, name);
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	private static AtlLoadedApp createApp(String id, String label, String givenIcon, boolean preload) throws IOException {
		boolean drawn = !hasImage(givenIcon);
		String template = templatePath();
		ApkAssets apk = ApkAssets.loadFromPath(template, 0, new android.content.res.loader.AssetsProvider() {
			private String icon;

			@Override
			public synchronized AssetFileDescriptor loadAssetFd(String path, int accessMode) {
				if (!path.startsWith("res/"))
					return null;
				try {
					if (icon == null)
						icon = drawn ? drawBanner(id, label) : givenIcon;
					ParcelFileDescriptor file = ParcelFileDescriptor.open(new File(icon), ParcelFileDescriptor.MODE_READ_ONLY);
					return new AssetFileDescriptor(file, 0, AssetFileDescriptor.UNKNOWN_LENGTH);
				} catch (IOException e) {
					Slog.w(TAG, "no icon of " + id + ": " + e.getMessage());
					return null;
				}
			}
		});
		Resources resources = AtlLoadedApp.openResources(apk);
		AssetManager assets = resources.getAssets();

		String[] error = new String[1];
		PackageParser.Package pkg;
		try {
			pkg = new PackageParser(template).parsePackage(resources, assets.openXmlResourceParser(assets.getApkAssets().length, "AndroidManifest.xml"), 0, error);
		} catch (XmlPullParserException e) {
			throw new IOException(error[0], e);
		}
		if (pkg == null)
			throw new IOException(error[0]);

		int image = resources.getIdentifier("icon", "drawable", pkg.packageName);
		int banner = drawn || isBanner(givenIcon) ? image : 0;
		pkg.setPackageName(id);
		ApplicationInfo info = pkg.applicationInfo;
		info.processName = id;
		info.taskAffinity = id;
		info.nonLocalizedLabel = label;
		info.icon = image;
		info.banner = banner;
		info.sourceDir = template;
		info.publicSourceDir = template;
		info.uid = Process.myUid();
		// Android apps expect a signer for each package; a Tizen package has the X509 certificate of its author.
		String signer = native_signer(id);
		pkg.mSigningDetails = signer.isEmpty() ? PackageParser.SigningDetails.UNKNOWN
		                                       : new PackageParser.SigningDetails(new Signature[] {new Signature(Base64.decode(signer, Base64.DEFAULT))}, null);
		if (preload)
			info.flags |= ApplicationInfo.FLAG_SYSTEM;
		for (PackageParser.Activity activity : pkg.activities) {
			activity.info.processName = id;
			activity.info.taskAffinity = id;
			activity.info.nonLocalizedLabel = label;
			activity.info.icon = image;
			activity.info.banner = banner;
		}
		return new AtlLoadedApp(resources, AtlTizenApps.class.getClassLoader(), pkg);
	}

	/** Makes the image of an app without an icon: its name on a color. */
	private static String drawBanner(String id, String label) throws IOException {
		Bitmap image = Bitmap.createBitmap(BANNER_WIDTH, BANNER_HEIGHT, Bitmap.Config.ARGB_8888);
		Canvas canvas = new Canvas(image);
		canvas.drawColor(Color.HSVToColor(new float[] {(id.hashCode() & 0xffff) % 360, 0.55f, 0.45f}));
		TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
		paint.setColor(Color.WHITE);
		paint.setTextSize(BANNER_HEIGHT / 5f);
		int width = BANNER_WIDTH * 7 / 8;
		StaticLayout text = StaticLayout.Builder.obtain(label, 0, label.length(), paint, width)
			.setAlignment(Layout.Alignment.ALIGN_CENTER)
			.setEllipsize(TextUtils.TruncateAt.END)
			.setMaxLines(3)
			.build();
		canvas.translate((BANNER_WIDTH - width) / 2f, (BANNER_HEIGHT - text.getHeight()) / 2f);
		text.draw(canvas);
		File folder = new File(AtlLoadedApp.getPrimaryApplication().pkg.applicationInfo.dataDir, "cache/atl-banners");
		folder.mkdirs();
		File file = new File(folder, id.replace('/', '_') + ".png");
		try (FileOutputStream out = new FileOutputStream(file)) {
			image.compress(Bitmap.CompressFormat.PNG, 100, out);
		}
		return file.getPath();
	}

	private static boolean hasImage(String icon) {
		return !icon.isEmpty() && new File(icon).canRead();
	}

	private static boolean isBanner(String icon) {
		BitmapFactory.Options size = new BitmapFactory.Options();
		size.inJustDecodeBounds = true;
		BitmapFactory.decodeFile(icon, size);
		return size.outHeight > 0 && size.outWidth >= size.outHeight * BANNER_RATIO;
	}

	/** The Tizen application ID of a package, also when the launcher activities are not visible to this app. */
	public static String tizenId(String packageName) {
		Entry entry = all().get(packageName);
		return entry == null ? null : entry.tizenId;
	}

	/** The Android apps that this app can see. */
	public static List<PackageParser.Package> androidPackages() {
		ArrayList<PackageParser.Package> packages = new ArrayList<>();
		for (Entry entry : entries().values()) {
			if (entry.android)
				packages.add(entry.app().pkg);
		}
		return packages;
	}

	/** A site configuration made the wrapper of the package. Only a wrapper of the installer on the TV has apk.json. */
	public static boolean isFixed(String packageName) {
		Entry entry = all().get(packageName);
		return entry != null && !(entry.android && new File(new File(entry.fields[4]).getParentFile(), "apk.json").exists());
	}

	/** Reads the list again before the TV reports the change. */
	public static void refresh() {
		read();
		publish();
	}

	/** Reads the list again on this thread. The main thread then reports the changes. */
	public static void refreshLater() {
		read();
		new Handler(Looper.getMainLooper()).post(AtlTizenApps::publish);
	}

	private static void read() {
		synchronized (reading) {
			if (latest != null)
				latest = load(latest);
		}
	}

	/** An app of the TV that this app can see. Its components run in their own process, not here. */
	public static AtlLoadedApp get(String packageName) {
		Entry entry = entries().get(packageName);
		return entry == null ? null : entry.app();
	}

	public static PackageParser.Package getPackage(String packageName) {
		AtlLoadedApp app = get(packageName);
		return app == null ? null : app.pkg;
	}

	public static List<PackageParser.Package> packages() {
		Collection<Entry> all = entries().values();
		ArrayList<PackageParser.Package> packages = new ArrayList<>(all.size());
		for (Entry entry : all)
			packages.add(entry.app().pkg);
		return packages;
	}

	/** Starts the Tizen app, the Android app or the screen saver of the TV that the intent names. Gives false for another intent. */
	public static boolean start(Intent intent) {
		ComponentName component = intent.getComponent();
		if (DREAM.equals(component)) {
			native_launch(SCREEN_SAVER);
			return true;
		}
		String packageName = component != null ? component.getPackageName() : intent.getPackage();
		if (packageName == null)
			return startImplicit(intent);
		if (packageName.equals(AtlLoadedApp.getPrimaryApplication().pkg.packageName))
			return false;
		Entry entry = all().get(packageName);
		if (entry == null)
			return false;
		PackageParser.Package pkg = entry.app().pkg;
		if (entry.android && !isLaunch(pkg, intent)) {
			send(entry.tizenId, pkg, intent);
			return true;
		}
		if (component == null && !Intent.ACTION_MAIN.equals(intent.getAction()))
			return false;
		if (component != null && !pkg.hasComponentClassName(component.getClassName()))
			return false;
		Slog.i(TAG, "start " + packageName);
		native_launch(entry.tizenId);
		return true;
	}

	/**
	 * Starts the best activity of another installed Android app for an implicit intent. This app and the pages of ATL keep the
	 * intents that they take, the caller resolves the intent of this app. A share is for the other apps, as on Android.
	 */
	private static boolean startImplicit(Intent intent) {
		if (Intent.ACTION_MAIN.equals(intent.getAction()) || ContextImpl.isWebIntent(intent))
			return false;
		if (AtlSystemActivities.resolve(intent, PackageManager.MATCH_DEFAULT_ONLY) != null)
			return false;
		if (!Intent.ACTION_SEND.equals(intent.getAction())
		    && !PackageManager.activities(Collections.singletonList(AtlLoadedApp.getPrimaryApplication().pkg), intent, PackageManager.MATCH_DEFAULT_ONLY).isEmpty())
			return false;
		ArrayList<PackageParser.Package> packages = new ArrayList<>();
		for (Entry entry : all().values()) {
			if (entry.android)
				packages.add(entry.app().pkg);
		}
		List<ResolveInfo> matches = PackageManager.activities(packages, intent, PackageManager.MATCH_DEFAULT_ONLY);
		if (matches.isEmpty())
			return false;
		Entry entry = all().get(matches.get(0).activityInfo.packageName);
		if (entry == null || !entry.android)
			return false;
		send(entry.tizenId, entry.app().pkg, intent);
		return true;
	}

	/** Sends the intent as one text in an AppControl. The text has the URI, the MIME type and the simple extras. */
	private static void send(String tizenId, PackageParser.Package pkg, Intent intent) {
		List<ResolveInfo> matches = PackageManager.activities(Collections.singletonList(pkg), intent, PackageManager.MATCH_DEFAULT_ONLY);
		if (matches.isEmpty())
			throw new ActivityNotFoundException("No Activity found to handle " + intent);
		ActivityInfo activity = matches.get(0).activityInfo;
		ComponentName component = new ComponentName(pkg.packageName, activity.name);
		if (!activity.exported || activity.permission != null)
			throw new SecurityException("Permission Denial: starting " + component.toShortString() + " of another app");
		String unsupported = unsupported(intent);
		if (unsupported != null)
			throw new ActivityNotFoundException("No Activity found in another app, which cannot receive " + unsupported);
		Intent explicit = new Intent(intent).setComponent(component);
		explicit.setSelector(null);
		Slog.i(TAG, "start " + component.toShortString());
		if (!native_start(tizenId, explicit.toUri(Intent.URI_INTENT_SCHEME)))
			throw new ActivityNotFoundException("The TV did not start " + component.toShortString());
	}

	/** The part of the intent that does not reach another app, or null. */
	private static String unsupported(Intent intent) {
		Uri data = intent.getData();
		// Each app has the TV database in its own process, so its URIs are good in all apps.
		if (data != null && ContentResolver.SCHEME_CONTENT.equals(data.getScheme()) && !TvContract.AUTHORITY.equals(data.getAuthority()))
			return "a content URI";
		if (intent.getClipData() != null)
			return "a ClipData";
		Bundle extras = intent.getExtras();
		if (extras == null)
			return null;
		for (String key : extras.keySet()) {
			Object value = extras.get(key);
			if (value != null && !(value instanceof String || value instanceof Boolean || value instanceof Character || value instanceof Byte || value instanceof Short
			                       || value instanceof Integer || value instanceof Long || value instanceof Float || value instanceof Double))
				return "the extra " + key;
		}
		return null;
	}

	/** Reads the intent that another app sent. Only an exported activity without a permission starts, because the sender is not known. */
	public static Intent receivedIntent(String text) {
		if (text == null)
			return null;
		Intent intent;
		try {
			intent = Intent.parseUri(text, Intent.URI_INTENT_SCHEME);
		} catch (URISyntaxException | IllegalArgumentException e) {
			Slog.w(TAG, "refused an unreadable intent of another app");
			return null;
		}
		PackageParser.Package pkg = AtlLoadedApp.getPrimaryApplication().pkg;
		// A launcher that is not an Android app sends a link as it is, because it cannot read the intent filters.
		if (intent.getComponent() == null && (intent.getPackage() == null || intent.getPackage().equals(pkg.packageName))) {
			List<ResolveInfo> matches = PackageManager.activities(Collections.singletonList(pkg), intent, PackageManager.MATCH_DEFAULT_ONLY);
			if (!matches.isEmpty())
				intent.setComponent(new ComponentName(pkg.packageName, matches.get(0).activityInfo.name));
		}
		for (PackageParser.Activity activity : pkg.activities) {
			if (activity.getComponentName().equals(intent.getComponent()) && activity.isEnabled(0) && activity.info.exported && activity.info.permission == null)
				return intent;
		}
		Slog.w(TAG, "refused an intent of another app for " + intent.getComponent());
		return null;
	}

	/** The intent only opens the app, as a launcher does. */
	private static boolean isLaunch(PackageParser.Package pkg, Intent intent) {
		if (intent.getData() != null || intent.getExtras() != null && !intent.getExtras().isEmpty())
			return false;
		if (intent.getComponent() == null)
			return Intent.ACTION_MAIN.equals(intent.getAction());
		for (PackageParser.Activity activity : pkg.activities) {
			if (!activity.className.equals(intent.getComponent().getClassName()))
				continue;
			for (PackageParser.ActivityIntentInfo filter : activity.intents) {
				if (filter.hasCategory(Intent.CATEGORY_LAUNCHER) || filter.hasCategory(Intent.CATEGORY_LEANBACK_LAUNCHER))
					return true;
			}
		}
		return false;
	}

	/** Samsung Home is the Home app. When it is not, the Home app can also be a launcher that is not this app. */
	public static boolean isSamsungHome() {
		return native_home().startsWith(SAMSUNG_HOME + "\t");
	}

	/** The name of the Home app. */
	public static String homeLabel() {
		String[] home = native_home().split("\t", 3);
		return home.length < 2 || home[1].isEmpty() ? home[0] : home[1];
	}

	/** The TV did not answer the last `selectHome` yet. It asks the user, so this can take a minute. */
	public static boolean isHomeChanging() {
		return native_home().endsWith("\t1");
	}

	/** Opens the page of the System service that has the Home app. Gives false when the TV does not have this page. */
	public static boolean openHomePage() {
		return native_open_home_page();
	}

	/** Asks for this app or Samsung Home as the Home app. The change comes later. */
	public static void selectHome(boolean own) {
		native_select_home(own);
	}

	public static void openSettings(Intent intent) {
		String target = isNetworkSettings(intent) ? NETWORK_SETTINGS : SETTINGS;
		Slog.i(TAG, "open " + target + " for " + intent);
		native_launch(target);
	}

	private static boolean isNetworkSettings(Intent intent) {
		String action = intent.getAction();
		return android.provider.Settings.ACTION_WIFI_SETTINGS.equals(action)
		    || android.provider.Settings.ACTION_WIFI_IP_SETTINGS.equals(action)
		    || android.provider.Settings.ACTION_WIRELESS_SETTINGS.equals(action);
	}

	public static void addListener(Listener listener) {
		entries();
		listeners.add(listener);
	}

	public static void removeListener(Listener listener) {
		listeners.remove(listener);
	}

	// Called on the main thread after the TV installed, updated or removed a package.
	private static void onAppsChanged() {
		BackgroundThread.getHandler().post(AtlTizenApps::refreshLater);
	}

	private static void publish() {
		Map<String, Entry> before;
		Map<String, Entry> after;
		synchronized (AtlTizenApps.class) {
			if (entries == null)
				return;
			before = entries;
			after = latest;
			entries = after;
		}
		for (String id : before.keySet()) {
			if (!after.containsKey(id))
				notifyChange(Intent.ACTION_PACKAGE_REMOVED, id);
		}
		for (Map.Entry<String, Entry> entry : after.entrySet()) {
			Entry old = before.get(entry.getKey());
			if (old == null)
				notifyChange(Intent.ACTION_PACKAGE_ADDED, entry.getKey());
			else if (old != entry.getValue() && entry.getValue().android)
				notifyChange(Intent.ACTION_PACKAGE_REPLACED, entry.getKey());
			else if (old != entry.getValue())
				notifyChange(Intent.ACTION_PACKAGE_CHANGED, entry.getKey());
		}
	}

	private static void onMessage(String text) {
		Toast.makeText(AtlLoadedApp.getPrimaryApplication().getApplication(), text, Toast.LENGTH_LONG).show();
	}

	private static void notifyChange(String action, String id) {
		if (!Intent.ACTION_PACKAGE_REMOVED.equals(action) && !entries().containsKey(id))
			return;
		Slog.i(TAG, action + " " + id);
		for (Listener listener : listeners)
			listener.onPackageEvent(action, id);
		Application application = AtlLoadedApp.getPrimaryApplication().getApplication();
		Intent intent = new Intent(action, Uri.fromParts("package", id, null)).putExtra(Intent.EXTRA_UID, Process.myUid());
		if (Intent.ACTION_PACKAGE_REPLACED.equals(action)) {
			intent.putExtra(Intent.EXTRA_REPLACING, true);
			application.sendBroadcast(new Intent(intent).setAction(Intent.ACTION_PACKAGE_REMOVED));
			application.sendBroadcast(new Intent(intent).setAction(Intent.ACTION_PACKAGE_ADDED));
		} else if (Intent.ACTION_PACKAGE_REMOVED.equals(action)) {
			intent.putExtra(Intent.EXTRA_DATA_REMOVED, true);
		}
		application.sendBroadcast(intent);
		if (Intent.ACTION_PACKAGE_REMOVED.equals(action))
			application.sendBroadcast(new Intent(intent).setAction(Intent.ACTION_PACKAGE_FULLY_REMOVED));
	}

	private static native String native_list(boolean launcher);
	private static native String native_home();
	private static native String native_signer(String id);
	private static native boolean native_watch();
	private static native void native_launch(String id);
	private static native boolean native_open_home_page();
	private static native void native_select_home(boolean own);
	private static native boolean native_start(String id, String intent);
	static native boolean native_restart(String intent);
}
