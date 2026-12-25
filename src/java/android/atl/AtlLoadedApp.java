package android.atl;

import android.content.res.CompatibilityInfo;
import android.app.ResourcesManager;
import android.annotation.NonNull;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.ActiveServices;
import android.app.Application;
import android.app.ContextImpl;
import android.app.QueuedWork;
import android.app.Service;
import android.content.*;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageParser;
import android.content.res.ApkAssets;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.renderscript.RenderScriptCacheDir;
import android.security.keystore.AndroidKeyStore;
import android.security.net.config.NetworkSecurityConfigProvider;
import android.util.DisplayMetrics;
import android.util.Slog;
import com.android.internal.os.RuntimeInit;
import dalvik.system.BaseDexClassLoader;
import dalvik.system.PathClassLoader;
import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import libcore.net.NetworkSecurityPolicy;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

/**
 * Hold ATL Specific application data to load apps
 */
public final class AtlLoadedApp {
	private final static String TAG = "AtlLoadedApp";
	private static AtlLoadedApp system_application;
	private static AtlLoadedApp primary_application;
	public volatile Resources default_resources;
	private String resource_dir;
	private String[] split_resource_dirs;
	public final ClassLoader class_loader;
	public final PackageParser.Package pkg;
	public final int effective_sdk_compat;
	private final Object init_lock;
	private final ConcurrentHashMap<String, Service> running_services;
	private final HashMap<String, Long> service_active_since = new HashMap<>();
	private final Set<String> started_services = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
	private final HashMap<String, Integer> last_start_ids = new HashMap<>();
	private static final HashMap<ServiceConnection, ArrayList<Binding>> service_bindings = new HashMap<>();
	private final HashMap<String, HashMap<Intent.FilterComparison, IntentBind>> service_intents = new HashMap<>();
	private Application application;
	private Resources.Theme default_theme;

	static {
		RuntimeInit.commonInit();
	}

	public ArrayList<Service> getRunningServices() {
		return new ArrayList<>(running_services.values());
	}

	AtlLoadedApp(Resources resources, ClassLoader classLoader,
	             PackageParser.Package pkg) {
		this.default_resources = resources;
		this.class_loader = classLoader;
		this.pkg = pkg;
		this.effective_sdk_compat = Math.min(pkg.applicationInfo.targetSdkVersion, Build.VERSION.SDK_INT);
		this.init_lock = new Object();
		this.running_services = new ConcurrentHashMap<>();
	}

	@NonNull
	public static AtlLoadedApp getSystemApplication() {
		if (system_application != null) {
			return system_application;
		}
		PackageParser packageParser = new PackageParser(null);
		Resources resources = Resources.getSystem();
		String[] outError = new String[1];
		PackageParser.Package pkg;
		try {
			pkg = packageParser.parsePackage(resources,
			                                 resources.getAssets().openXmlResourceParser(1, "AndroidManifest.xml"),
			                                 PackageParser.PARSE_IS_SYSTEM, outError);
		} catch (XmlPullParserException | IOException e) {
			throw new RuntimeException(outError[0], e);
		}
		if (pkg == null)
			throw new IllegalStateException("The manifest of the framework is not valid: " + outError[0]);
		return system_application = new AtlLoadedApp(resources,
		                                             AtlLoadedApp.class.getClassLoader(), pkg);
	}

	/** Returns null while the primary application still loads. */
	public static String getPrimaryPackageName() {
		AtlLoadedApp app = primary_application;
		return app != null ? app.pkg.packageName : null;
	}

	@NonNull
	public static synchronized AtlLoadedApp getPrimaryApplication() {
		if (primary_application != null) {
			return primary_application;
		}
		final String classLoaderPath = System.getProperty("atl.app.class.path");
		final String nativePath = System.getProperty("atl.app.library.path");
		if (classLoaderPath == null && nativePath == null) {
			// Allow ATL test runner to not fail when no primary application is present
			Slog.w(TAG, "No primary application defined, using framework-res.apk as fallback");
			return primary_application = getSystemApplication();
		}
		final int pathsIndex = classLoaderPath.indexOf(':');
		try {
			return primary_application = loadFromPath(
				   pathsIndex == -1 ? classLoaderPath : classLoaderPath.substring(0, pathsIndex),
				   nativePath, classLoaderPath);
		} catch (IOException e) {
			// Failing to get the primary application should always be an error
			throw new Error("Failed to parse primary application", e);
		}
	}

	@NonNull
	public static AtlLoadedApp loadFromPath(String mainApk, String nativePath, String classLoaderPath) throws IOException {
		BaseDexClassLoader classLoader = new PathClassLoader(
		    classLoaderPath, nativePath, ClassLoader.getSystemClassLoader());
		return load(mainApk, splitResourceDirs(mainApk, classLoaderPath), classLoader);
	}

	/** Reads the package of another installed app. Its code does not run in this process. */
	@NonNull
	public static AtlLoadedApp loadForeign(String apk) throws IOException {
		File[] splits = new File(apk).getAbsoluteFile().getParentFile().listFiles((dir, name) -> name.startsWith("split_") && name.endsWith(".apk"));
		String[] paths = new String[splits == null ? 0 : splits.length];
		for (int i = 0; i < paths.length; i++)
			paths[i] = splits[i].getPath();
		Arrays.sort(paths);
		return loadForeign(apk, paths);
	}

	@NonNull
	public static AtlLoadedApp loadForeign(String apk, String[] splits) throws IOException {
		// An update keeps the path of the APK, and ResourcesManager would give the resources of the old APK for this path.
		ApkAssets[] assets = new ApkAssets[splits.length + 1];
		assets[0] = ApkAssets.loadFromPath(apk);
		for (int i = 0; i < splits.length; i++)
			assets[i + 1] = ApkAssets.loadFromPath(splits[i]);
		return load(apk, splits, AtlLoadedApp.class.getClassLoader(), openResources(assets));
	}

	/** The attributes of the manifest element that join the APKs of an app. */
	public static final class ApkHeader {
		private static final String ANDROID = "http://schemas.android.com/apk/res/android";
		public final String packageName;
		/** Null for the base APK. */
		public final String splitName;
		public final int versionCode;
		public final int revisionCode;
		public final boolean splitRequired;

		public ApkHeader(String apk) throws IOException {
			ApkAssets assets = ApkAssets.loadFromPath(apk);
			try (XmlResourceParser parser = assets.openXml("AndroidManifest.xml")) {
				int type;
				do {
					type = parser.next();
				} while (type != XmlPullParser.START_TAG && type != XmlPullParser.END_DOCUMENT);
				if (type != XmlPullParser.START_TAG)
					throw new IOException("No start tag found");
				packageName = parser.getAttributeValue(null, "package");
				splitName = parser.getAttributeValue(null, "split");
				versionCode = parser.getAttributeIntValue(ANDROID, "versionCode", 0);
				revisionCode = parser.getAttributeIntValue(ANDROID, "revisionCode", 0);
				splitRequired = parser.getAttributeBooleanValue(ANDROID, "isSplitRequired", false);
			} catch (XmlPullParserException e) {
				throw new IOException(e);
			} finally {
				assets.close();
			}
		}
	}

	/** Reads the package of an instrumentation. Its code runs in this process with the class loader of the target app. */
	@NonNull
	public static AtlLoadedApp loadInstrumentation(String apk, ClassLoader loader) throws IOException {
		return load(apk, null, loader, openResources(ApkAssets.loadFromPath(apk)));
	}

	static Resources openResources(ApkAssets... apks) {
		AssetManager.Builder builder = new AssetManager.Builder();
		for (ApkAssets apk : apks)
			builder.addApkAssets(apk);
		AssetManager assets = builder.build();
		Resources system = Resources.getSystem();
		Resources resources = new Resources(assets, new DisplayMetrics(), new Configuration(system.getConfiguration()));
		resources.updateConfiguration(system.getConfiguration(), system.getDisplayMetrics());
		return resources;
	}

	private static AtlLoadedApp load(String mainApk, String[] splits, ClassLoader classLoader) throws IOException {
		Resources resources = ResourcesManager.getInstance().getResources(null, mainApk, splits, null, null, null, null, null, CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, classLoader, null);
		if (resources == null)
			throw new IOException("Unable to load the resources of " + mainApk);
		return load(mainApk, splits, classLoader, resources);
	}

	private static AtlLoadedApp load(String mainApk, String[] splits, ClassLoader classLoader, Resources resources) throws IOException {
		PackageParser packageParser = new PackageParser(mainApk);
		AssetManager assetManager = resources.getAssets();
		String[] outError = new String[1];
		PackageParser.Package pkg;
		try {
			pkg = packageParser.parsePackage(resources,
			                                 assetManager.openXmlResourceParser(assetManager.findCookieForPath(mainApk), "AndroidManifest.xml"), 0, outError);
		} catch (XmlPullParserException e) {
			throw new IOException(outError[0], e);
		}
		if (packageParser.getParseError() != PackageManager.INSTALL_SUCCEEDED) {
			throw new IOException(outError[0]);
		}
		addSplits(pkg, packageParser, splits, resources);
		pkg.readSignaturesLater(packageParser);
		pkg.applicationInfo.sourceDir = mainApk;
		pkg.applicationInfo.publicSourceDir = mainApk;
		pkg.applicationInfo.uid = Process.myUid();
		AtlLoadedApp app = new AtlLoadedApp(resources, classLoader, pkg);
		app.resource_dir = mainApk;
		app.split_resource_dirs = splits;
		return app;
	}

	/** Adds each APK that is a split of the package. The other APKs have only more resources. */
	private static void addSplits(PackageParser.Package pkg, PackageParser packageParser, String[] paths, Resources resources) throws IOException {
		ArrayList<String> names = new ArrayList<>();
		ArrayList<String> dirs = new ArrayList<>();
		ArrayList<Integer> revisions = new ArrayList<>();
		AssetManager assets = resources.getAssets();
		for (String path : paths == null ? new String[0] : paths) {
			ApkHeader header = new ApkHeader(path);
			if (header.splitName == null || !pkg.packageName.equals(header.packageName))
				continue;
			String[] outError = new String[1];
			try {
				if (!packageParser.parseSplit(pkg, resources, assets.openXmlResourceParser(assets.findCookieForPath(path), "AndroidManifest.xml"), 0, outError))
					throw new IOException(outError[0]);
			} catch (XmlPullParserException e) {
				throw new IOException(outError[0], e);
			}
			names.add(header.splitName);
			dirs.add(path);
			revisions.add(header.revisionCode);
		}
		if (names.isEmpty())
			return;
		ApplicationInfo info = pkg.applicationInfo;
		info.splitNames = names.toArray(new String[0]);
		info.splitSourceDirs = dirs.toArray(new String[0]);
		info.splitPublicSourceDirs = info.splitSourceDirs;
		pkg.splitRevisionCodes = new int[names.size()];
		for (int i = 0; i < names.size(); i++)
			pkg.splitRevisionCodes[i] = revisions.get(i);
	}

	/** The icon of the app, or null. */
	public Drawable loadIcon() {
		int icon = pkg.applicationInfo.icon;
		return icon == 0 ? null : createDefaultResources().getDrawable(icon, null);
	}

	public ContextImpl createContext(int theme) {
		return new ContextImpl(this.createDefaultResources(), this, theme);
	}

	public Resources.Theme getDefaultTheme() {
		if (this.default_theme != null)
			return this.default_theme;
		synchronized (this.init_lock) {
			if (this.default_theme != null)
				return this.default_theme;
			this.default_theme = this.default_resources.newTheme();
			this.default_theme.applyStyle(this.pkg.applicationInfo.theme, true);
		}
		return this.default_theme;
	}

	public Application getApplicationUnsafe() throws ReflectiveOperationException {
		if (this.application != null)
			return application;
		final String applicationClassName = pkg.applicationInfo.className;
		synchronized (this.init_lock) {
			if (application != null)
				return application;
			ContextImpl appContext = new ContextImpl(this.createDefaultResources(), this, 0);
			setupGraphicsSupport(appContext);
			if (this == primary_application) {
				Process.setArgV0(pkg.applicationInfo.processName);
				System.setProperty("java.io.tmpdir", appContext.getCacheDir().getAbsolutePath());
				// The trust anchors of the app apply, but its ban of HTTP does not.
				NetworkSecurityPolicy permissive = NetworkSecurityPolicy.getInstance();
				NetworkSecurityConfigProvider.install(appContext);
				NetworkSecurityPolicy.setInstance(permissive);
				AndroidKeyStore.install();
			}
			if (applicationClassName != null) {
				Class<? extends Application> cls =
				    this.loadClass(pkg.applicationInfo.className)
					.asSubclass(Application.class);
				Constructor<? extends Application> constructor = cls.getConstructor();
				application = constructor.newInstance();
			} else {
				application = new Application();
			}
			application.attach(appContext);
			appContext.setOuterContext(application);
			// HACK: Set WhatsApp's custom logging mechanism to verbose for easier debugging.
			// Should be removed again once WhatsApp is fully supported
			try {
				this.loadClass("com.whatsapp.util.Log").getField("level").setInt(null, 5);
			} catch (Exception ignore) {
			}
		}
		return application;
	}

	private static void setupGraphicsSupport(Context context) {
		final Context deviceContext = context.createDeviceProtectedStorageContext();
		final File codeCacheDir = deviceContext.getCodeCacheDir();
		if (codeCacheDir != null) {
			RenderScriptCacheDir.setupDiskCache(codeCacheDir);
		}
	}

	public Class<?> loadClass(String name) throws ClassNotFoundException {
		return Class.forName(name, false, class_loader);
	}

	public Application getApplication() {
		try {
			return this.getApplicationUnsafe();
		} catch (ReflectiveOperationException e) {
			throw new RuntimeException(e);
		}
	}

	public ComponentName startOrBindService(Intent intent, ServiceConnection serviceConnection, int flags) {
		return startOrBindService(intent, serviceConnection, flags, null);
	}

	public ComponentName startOrBindService(final Intent intent, final ServiceConnection serviceConnection, final int flags, Executor executor) {
		ComponentName component = intent.getComponent();
		if (component == null) {
			int priority = Integer.MIN_VALUE;
			for (PackageParser.Service service : pkg.services) {
				if (service.intents == null || !service.isEnabled(0))
					continue;
				for (PackageParser.IntentInfo intentInfo : service.intents) {
					if (intentInfo.matchAction(intent.getAction()) && intentInfo.priority > priority) {
						component = new ComponentName(pkg.packageName, service.className);
						priority = intentInfo.priority;
						break;
					}
				}
			}
		}
		if (component == null) {
			Slog.w(TAG, "startService: no matching service found for intent: " + intent);
			return null;
		}
		final String className = component.getClassName();
		if (!hasService(className)) {
			Slog.w(TAG, "startService: service not declared in the manifest: " + component);
			return null;
		}
		if (serviceConnection == null) {
			final int startId = nextStartId(className);
			synchronized (service_bindings) {
				started_services.add(className);
			}
			new Handler(Looper.getMainLooper()).post(new Runnable() {
				@Override
				public void run() {
					try {
						getOrCreateService(className).onStartCommand(intent, 0, startId);
						QueuedWork.waitToFinish();
					} catch (ReflectiveOperationException e) {
						Slog.e(TAG, "startService: failed to start service " + className, e);
					}
				}
			});
			return component;
		}

		final Binding binding = addBinding(serviceConnection, className, intent, flags, executor);
		new Handler(Looper.getMainLooper()).post(new Runnable() {
			@Override
			public void run() {
				try {
					bindServiceLocked(binding);
				} catch (ReflectiveOperationException e) {
					Slog.e(TAG, "bindService: failed to start service " + className, e);
				}
			}
		});
		return component;
	}

	private boolean hasService(String className) {
		for (PackageParser.Service service : pkg.services) {
			if (service.className.equals(className))
				return service.isEnabled(0);
		}
		return false;
	}

	private Binding addBinding(ServiceConnection conn, String className, Intent intent, int flags, Executor executor) {
		Intent.FilterComparison filter = new Intent.FilterComparison(new Intent(intent));
		synchronized (service_bindings) {
			ArrayList<Binding> list = service_bindings.get(conn);
			if (list == null) {
				list = new ArrayList<>();
				service_bindings.put(conn, list);
			}
			for (Binding binding : list) {
				if (binding.app == this && !binding.dead && binding.className.equals(className) && binding.filter.equals(filter)) {
					binding.flags |= flags;
					return binding;
				}
			}
			Binding binding = new Binding(this, conn, className, filter, flags, executor);
			list.add(binding);
			return binding;
		}
	}

	/** True when a service that the manifest puts into another process than the app runs. */
	public boolean hasServiceOfOtherProcess() {
		for (PackageParser.Service service : pkg.services) {
			if (running_services.containsKey(service.className) && !pkg.applicationInfo.processName.equals(service.info.processName))
				return true;
		}
		return false;
	}

	private Service getOrCreateService(String className) throws ReflectiveOperationException {
		Service service = running_services.get(className);
		if (service != null)
			return service;
		Class<? extends Service> cls = loadClass(className).asSubclass(Service.class);
		service = cls.getConstructor().newInstance();
		ContextImpl serviceContext = new ContextImpl(createDefaultResources(), this, 0);
		service.attachContext(serviceContext);
		serviceContext.setOuterContext(service);
		running_services.put(className, service);
		service_active_since.put(className, SystemClock.elapsedRealtime());
		ActiveServices.serviceCreated(service);
		service.onCreate();
		HashMap<Intent.FilterComparison, IntentBind> intents = service_intents.get(className);
		if (intents != null) {
			for (IntentBind ib : new ArrayList<>(intents.values()))
				requestServiceBinding(className, service, ib, false);
		}
		return service;
	}

	private void bindServiceLocked(Binding binding) throws ReflectiveOperationException {
		String className = binding.className;
		HashMap<Intent.FilterComparison, IntentBind> intents = service_intents.get(className);
		if (intents == null) {
			intents = new HashMap<>();
			service_intents.put(className, intents);
		}
		IntentBind ib = intents.get(binding.filter);
		if (ib == null) {
			ib = new IntentBind(binding.filter.getIntent());
			intents.put(binding.filter, ib);
		}
		if (!ib.conns.contains(binding))
			ib.conns.add(binding);
		Service service = running_services.get(className);
		if (service == null) {
			if ((binding.flags & Context.BIND_AUTO_CREATE) != 0)
				getOrCreateService(className);
			return;
		}
		if (ib.received) {
			connect(binding, ib.binder);
			if (ib.conns.size() == 1 && ib.doRebind)
				requestServiceBinding(className, service, ib, true);
		} else if (!ib.requested) {
			requestServiceBinding(className, service, ib, false);
		}
	}

	private void requestServiceBinding(final String className, final Service service, final IntentBind ib, boolean rebind) {
		if ((ib.requested && !rebind) || ib.conns.isEmpty())
			return;
		ib.requested = true;
		ib.hasBound = true;
		ib.doRebind = false;
		if (rebind) {
			service.onRebind(ib.intent);
			return;
		}
		final IBinder binder = service.onBind(ib.intent);
		new Handler(Looper.getMainLooper()).post(new Runnable() {
			@Override
			public void run() {
				if (running_services.get(className) != service)
					return;
				ib.binder = binder;
				ib.received = true;
				for (Binding binding : new ArrayList<>(ib.conns))
					connect(binding, binder);
			}
		});
	}

	private void connect(Binding binding, IBinder binder) {
		synchronized (service_bindings) {
			if (binding.forgotten || (binder != null && binding.connected))
				return;
		}
		binding.connected = binder != null;
		ComponentName name = new ComponentName(pkg.packageName, binding.className);
		binding.deliver(() -> {
			if (binder != null)
				binding.conn.onServiceConnected(name, binder);
			else
				binding.conn.onNullBinding(name);
		});
	}

	public boolean stopService(Intent intent) {
		if (intent.getComponent() == null)
			return false;
		final String className = intent.getComponent().getClassName();
		synchronized (service_bindings) {
			if (!started_services.remove(className) && !running_services.containsKey(className))
				return false;
			forgetStartIdsIfNotBound(className);
			if (isServiceBound(className))
				return true;
		}
		postDestroyService(className, null);
		return true;
	}

	private void postDestroyService(final String className, final Service expected) {
		new Handler(Looper.getMainLooper()).post(new Runnable() {
			@Override
			public void run() {
				if (expected == null || running_services.get(className) == expected)
					destroyService(className);
			}
		});
	}

	private int nextStartId(String className) {
		synchronized (last_start_ids) {
			Integer last = last_start_ids.get(className);
			int next = last == null ? 1 : last + 1;
			last_start_ids.put(className, next);
			return next;
		}
	}

	private void forgetStartIdsIfNotBound(String className) {
		synchronized (last_start_ids) {
			if (!isServiceBound(className))
				last_start_ids.remove(className);
		}
	}

	public boolean stopServiceToken(final Service service, int startId) {
		final String className = service.getClass().getName();
		synchronized (service_bindings) {
			if (running_services.get(className) != service)
				return false;
			synchronized (last_start_ids) {
				Integer last = last_start_ids.get(className);
				if (startId >= 0 && (last == null || last != startId))
					return false;
				forgetStartIdsIfNotBound(className);
			}
			started_services.remove(className);
			if (isServiceBound(className))
				return true;
		}
		postDestroyService(className, service);
		return true;
	}
	public List<ActivityManager.RunningServiceInfo> getRunningServiceInfos(int maxNum) {
		List<ActivityManager.RunningServiceInfo> infos = new ArrayList<>();
		for (String className : running_services.keySet()) {
			if (infos.size() >= maxNum)
				break;
			ActivityManager.RunningServiceInfo info = new ActivityManager.RunningServiceInfo();
			info.service = new ComponentName(pkg.packageName, className);
			info.pid = Process.myPid();
			info.uid = Process.myUid();
			info.process = pkg.packageName;
			info.started = started_services.contains(className);
			info.activeSince = service_active_since.get(className);
			infos.add(info);
		}
		return infos;
	}

	private boolean isServiceBound(String className) {
		synchronized (service_bindings) {
			for (ArrayList<Binding> list : service_bindings.values()) {
				for (Binding binding : list) {
					if (binding.app == this && !binding.dead && binding.className.equals(className) && (binding.flags & Context.BIND_AUTO_CREATE) != 0)
						return true;
				}
			}
		}
		return false;
	}

	private void destroyService(String className) {
		Service service = running_services.remove(className);
		service_active_since.remove(className);
		if (service == null)
			return;
		HashMap<Intent.FilterComparison, IntentBind> intents = service_intents.remove(className);
		if (intents != null) {
			ComponentName name = new ComponentName(pkg.packageName, className);
			for (IntentBind ib : intents.values()) {
				for (Binding binding : ib.conns) {
					synchronized (service_bindings) {
						binding.dead = true;
						if (binding.forgotten)
							continue;
					}
					final boolean connected = binding.connected;
					binding.deliver(() -> {
						if (connected)
							binding.conn.onServiceDisconnected(name);
						binding.conn.onBindingDied(name);
					});
				}
			}
			for (IntentBind ib : intents.values()) {
				if (ib.hasBound)
					service.onUnbind(ib.intent);
			}
		}
		ActiveServices.bringDownService(service);
		service.onDestroy();
		QueuedWork.waitToFinish();
	}

	public static void unbindService(final ServiceConnection serviceConnection) {
		final ArrayList<Binding> list;
		final ArrayList<Binding> destroy = new ArrayList<>();
		synchronized (service_bindings) {
			list = service_bindings.remove(serviceConnection);
			if (list == null)
				return;
			for (Binding binding : list) {
				AtlLoadedApp app = binding.app;
				binding.forgotten = true;
				if (binding.dead || (binding.flags & Context.BIND_AUTO_CREATE) == 0)
					continue;
				if (!app.started_services.contains(binding.className))
					app.forgetStartIdsIfNotBound(binding.className);
				if (!app.started_services.contains(binding.className) && !app.isServiceBound(binding.className))
					destroy.add(binding);
			}
		}
		new Handler(Looper.getMainLooper()).post(new Runnable() {
			@Override
			public void run() {
				for (Binding binding : list)
					binding.app.removeBinding(binding);
				for (Binding binding : destroy)
					binding.app.destroyService(binding.className);
			}
		});
	}

	private void removeBinding(Binding binding) {
		HashMap<Intent.FilterComparison, IntentBind> intents = service_intents.get(binding.className);
		IntentBind ib = intents == null ? null : intents.get(binding.filter);
		if (ib == null || !ib.conns.remove(binding))
			return;
		Service service = running_services.get(binding.className);
		if (service != null && ib.conns.isEmpty() && ib.hasBound) {
			ib.hasBound = false;
			ib.doRebind = false;
			if (service.onUnbind(ib.intent)) {
				if (!ib.conns.isEmpty())
					requestServiceBinding(binding.className, service, ib, true);
				else
					ib.doRebind = true;
			}
		}
		if (service == null && ib.conns.isEmpty())
			intents.remove(binding.filter);
	}

	private static final class Binding {
		final AtlLoadedApp app;
		final ServiceConnection conn;
		final String className;
		final Intent.FilterComparison filter;
		final Executor executor;
		int flags;
		boolean dead;
		boolean forgotten;
		boolean connected;

		Binding(AtlLoadedApp app, ServiceConnection conn, String className, Intent.FilterComparison filter, int flags, Executor executor) {
			this.app = app;
			this.conn = conn;
			this.className = className;
			this.filter = filter;
			this.flags = flags;
			this.executor = executor;
		}

		void deliver(Runnable callback) {
			if (executor == null) {
				callback.run();
				return;
			}
			executor.execute(() -> {
				synchronized (service_bindings) {
					if (forgotten)
						return;
				}
				callback.run();
			});
		}
	}

	private static final class IntentBind {
		final Intent intent;
		final ArrayList<Binding> conns = new ArrayList<>();
		IBinder binder;
		boolean requested;
		boolean received;
		boolean hasBound;
		boolean doRebind;

		IntentBind(Intent intent) {
			this.intent = intent;
		}
	}
	/** The binder that a client of the running service has, or null. */
	public IBinder peekService(Intent intent) {
		HashMap<Intent.FilterComparison, IntentBind> intents = null;
		ComponentName component = intent.getComponent();
		for (PackageParser.Service service : pkg.services) {
			boolean match = component != null && component.getClassName().equals(service.className);
			if (component == null && service.intents != null) {
				for (PackageParser.ServiceIntentInfo filter : service.intents)
					match |= filter.match(null, intent, true, TAG) >= 0;
			}
			if (match) {
				intents = service_intents.get(service.className);
				break;
			}
		}
		IntentBind bind = intents != null ? intents.get(new Intent.FilterComparison(intent)) : null;
		return bind != null ? bind.binder : null;
	}

	// The files of java.class.path are the framework: framework.jar and the added apk files with more resources.
	private static String[] splitResourceDirs(String mainApk, String classLoaderPath) {
		ArrayList<String> splits = new ArrayList<>();
		for (String path : (classLoaderPath + File.pathSeparator + System.getProperty("java.class.path")).split(File.pathSeparator)) {
			if (path.endsWith(".apk") && !path.equals(mainApk) && !splits.contains(path) && new File(path).isFile())
				splits.add(path);
		}
		return splits.toArray(new String[0]);
	}

	public Resources createDefaultResources() {
		return this.default_resources;
	}

	public Resources createTokenResources(IBinder token, int displayId) {
		return ResourcesManager.getInstance().createBaseTokenResources(token, resource_dir, split_resource_dirs, null, null, null, displayId, null, CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, class_loader, null);
	}

	public Resources createConfigurationResources(IBinder token, Integer displayId, Configuration override) {
		return ResourcesManager.getInstance().getResources(token, resource_dir, split_resource_dirs, null, null, null, displayId, override, CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, class_loader, null);
	}

	public void addSplitResources(String path) {
		split_resource_dirs = Arrays.copyOf(split_resource_dirs, split_resource_dirs.length + 1);
		split_resource_dirs[split_resource_dirs.length - 1] = path;
		default_resources = createConfigurationResources(null, null, null);
	}
}
