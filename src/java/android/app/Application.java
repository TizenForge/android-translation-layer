package android.app;

import android.R;
import android.atl.AtlLoadedApp;
import android.atl.annotation.Export;
import android.content.ComponentCallbacks;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.PackageParser;
import android.content.res.Configuration;
import android.os.Bundle;

public class Application extends ContextWrapper implements ComponentCallbacks2 {
	@Export
	private String get_app_icon_path() {
		String icon_path = null;
		try {
			icon_path = getString(ContextImpl.appOf(this).pkg.applicationInfo.icon);
		} catch (android.content.res.Resources.NotFoundException e) {
			e.printStackTrace();
		}
		if (icon_path == null) {
			icon_path = getString(R.mipmap.sym_def_app_icon);
		} else if (icon_path.endsWith(".xml")) {
			icon_path = null;
		}
		return icon_path;
	}

	/** @hide */
	public final void attach(Context context) {
		attachBaseContext(context);
	}

	@Export
	String get_app_label() {
		return ContextImpl.appOf(this).pkg.applicationInfo.loadLabel(getPackageManager()).toString();
	}

	@Export
	String get_supported_mime_types() {
		StringBuilder mimeTypes = new StringBuilder();
		for (PackageParser.Activity activity : ContextImpl.appOf(this).pkg.activities) {
			if (activity.intents == null)
				continue;
			for (PackageParser.IntentInfo intent : activity.intents) {
				for (int i = 0; i < intent.countDataSchemes(); i++) {
					String scheme = intent.getDataScheme(i);
					// ignore http and https, as there is no way to only handle specific hosts in a .desktop file
					if (!"http".equals(scheme) && !"https".equals(scheme))
						mimeTypes.append("x-scheme-handler/").append(intent.getDataScheme(i)).append(";");
				}
			}
		}
		return (mimeTypes.length() == 0) ? null : mimeTypes.toString();
	}

	public interface ActivityLifecycleCallbacks {
		void onActivityCreated(Activity activity, Bundle savedInstanceState);
		void onActivityStarted(Activity activity);
		void onActivityResumed(Activity activity);
		void onActivityPaused(Activity activity);
		void onActivityStopped(Activity activity);
		void onActivitySaveInstanceState(Activity activity, Bundle outState);
		void onActivityDestroyed(Activity activity);

		// API 29 callbacks around the lifecycle methods. AndroidX drives the activity's Lifecycle with these
		default void onActivityPreCreated(Activity activity, Bundle savedInstanceState) {}
		default void onActivityPostCreated(Activity activity, Bundle savedInstanceState) {}
		default void onActivityPreStarted(Activity activity) {}
		default void onActivityPreResumed(Activity activity) {}
		default void onActivityPostPaused(Activity activity) {}
		default void onActivityPostStopped(Activity activity) {}
		default void onActivityPostDestroyed(Activity activity) {}
		default void onActivityPostStarted(Activity activity) {}
		default void onActivityPostResumed(Activity activity) {}
		default void onActivityPrePaused(Activity activity) {}
		default void onActivityPreStopped(Activity activity) {}
		default void onActivityPreDestroyed(Activity activity) {}
	}
	/**
	 * Callback interface for use with {@link Application#registerOnProvideAssistDataListener}
	 * and {@link Application#unregisterOnProvideAssistDataListener}.
	 */
	public interface OnProvideAssistDataListener {
		/**
		 * This is called when the user is requesting an assist, to build a full
		 * {@link Intent#ACTION_ASSIST} Intent with all of the context of the current
		 * application.  You can override this method to place into the bundle anything
		 * you would like to appear in the {@link Intent#EXTRA_ASSIST_CONTEXT} part
		 * of the assist Intent.
		 */
		public void onProvideAssistData(Activity activity, Bundle data);
	}

	public Application() {
		super(null);
	}

	/**
	 * Called when the application is starting, before any activity, service,
	 * or receiver objects (excluding content providers) have been created.
	 * Implementations should be as quick as possible (for example using
	 * lazy initialization of state) since the time spent in this function
	 * directly impacts the performance of starting the first activity,
	 * service, or receiver in a process.
	 * If you override this method, be sure to call super.onCreate().
	 */
	@Export
	public void onCreate() {
	}

	@Export
	private void performCreate() {
		try {
			onCreate();
			android.atl.AtlServiceAccess.start(this);
			android.atl.AtlPower.start(this);
			android.atl.AtlTime.start(this);
			android.atl.AtlStorages.start(this);
		} catch (Exception e) {
			throw new RuntimeException("Unable to create application " + getClass().getName() + ": " + e.toString(), e);
		}
	}
	/**
	 * This method is for use in emulated process environments.  It will
	 * never be called on a production Android device, where processes are
	 * removed by simply killing them; no user code (including this callback)
	 * is executed when doing so.
	 */
	public void onTerminate() {
	}
	public void onConfigurationChanged(Configuration newConfig) {
		for (ComponentCallbacks callback : collectComponentCallbacks()) {
			callback.onConfigurationChanged(newConfig);
		}
	}
	public void onLowMemory() {
		for (ComponentCallbacks callback : collectComponentCallbacks()) {
			callback.onLowMemory();
		}
	}
	public void onTrimMemory(int level) {
		for (ComponentCallbacks callback : collectComponentCallbacks()) {
			if (callback instanceof ComponentCallbacks2) {
				((ComponentCallbacks2)callback).onTrimMemory(level);
			}
		}
	}
	private final java.util.ArrayList<ComponentCallbacks> componentCallbacks = new java.util.ArrayList<>();

	@Override
	public void registerComponentCallbacks(ComponentCallbacks callback) {
		synchronized (componentCallbacks) {
			componentCallbacks.add(callback);
		}
	}
	@Override
	public void unregisterComponentCallbacks(ComponentCallbacks callback) {
		synchronized (componentCallbacks) {
			componentCallbacks.remove(callback);
		}
	}
	private ComponentCallbacks[] collectComponentCallbacks() {
		synchronized (componentCallbacks) {
			return componentCallbacks.toArray(new ComponentCallbacks[0]);
		}
	}
	private final java.util.ArrayList<ActivityLifecycleCallbacks> activityLifecycleCallbacks = new java.util.ArrayList<>();

	public void registerActivityLifecycleCallbacks(ActivityLifecycleCallbacks callback) {
		synchronized (activityLifecycleCallbacks) {
			activityLifecycleCallbacks.add(callback);
		}
	}
	public void unregisterActivityLifecycleCallbacks(ActivityLifecycleCallbacks callback) {
		synchronized (activityLifecycleCallbacks) {
			activityLifecycleCallbacks.remove(callback);
		}
	}
	ActivityLifecycleCallbacks[] collectActivityLifecycleCallbacks() {
		synchronized (activityLifecycleCallbacks) {
			return activityLifecycleCallbacks.toArray(new ActivityLifecycleCallbacks[0]);
		}
	}
	public void registerOnProvideAssistDataListener(OnProvideAssistDataListener callback) {
	}
	public void unregisterOnProvideAssistDataListener(OnProvideAssistDataListener callback) {
	}
	public static String getProcessName() {
		// note: we currently don't set the process name
		return AtlLoadedApp.getPrimaryApplication().pkg.packageName;
	}
}
