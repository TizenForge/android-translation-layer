package android.app;

import java.util.HashMap;
import com.android.server.wm.AtlWindowManagerService;
import android.window.SplashScreen;
import android.view.ThreadedRenderer;
import android.view.ViewRootImpl;
import android.view.Display;
import android.view.WindowManagerGlobal;
import android.view.WindowManager;
import android.view.Window;

import android.view.View;
import android.os.IBinder;
import android.content.res.Resources;
import android.content.pm.PackageParser;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Compatibility;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Message;
import android.util.DisplayMetrics;
import android.util.UtilConfig;
import android.content.ComponentName;
import android.app.Application;
import android.atl.AtlContentProviders;
import android.atl.AtlFontLoader;
import android.atl.AtlMounts;
import android.atl.AtlTizenApps;
import android.atl.AtlLoadedApp;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.pm.ConfigurationInfo;
import android.content.Intent;
import android.content.res.CompatibilityInfo;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.MessageQueue;
import android.util.Slog;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.List;

public class ActivityThread {
	private static final ActivityThread sCurrentActivityThread = new ActivityThread();

	private final Handler mH = new Handler(Looper.getMainLooper());
	Instrumentation mInstrumentation = new Instrumentation();

	private ActivityThread() {
		mInstrumentation.basicInit(this);
	}

	public static ActivityThread currentActivityThread() {
		return sCurrentActivityThread;
	}

	// The process settings of handleBindApplication that depend on the app.
	public static void bindApplication(ApplicationInfo info) {
		if (Boolean.getBoolean("atltv.trace.dispatch"))
			Looper.setObserver(new AtlDispatchTrace());
		if (info.targetSdkVersion <= Build.VERSION_CODES.HONEYCOMB_MR1)
			AsyncTask.setDefaultExecutor(AsyncTask.THREAD_POOL_EXECUTOR);
		UtilConfig.setThrowExceptionForUpperArrayOutOfBounds(info.targetSdkVersion >= Build.VERSION_CODES.Q);
		Message.updateCheckRecycle(info.targetSdkVersion);
		Compatibility.setTargetSdkVersion(info.targetSdkVersion);
		AtlCompatChanges.install(info.targetSdkVersion);
		AtlMounts.install();
		AtlFontLoader.await();
		AtlTizenApps.preload();
		android.net.ConnectivityManager.applySystemProxy();
		if ((info.flags & ApplicationInfo.FLAG_SUPPORTS_SCREEN_DENSITIES) == 0)
			Bitmap.setDefaultDensity(DisplayMetrics.DENSITY_DEFAULT);
	}

	public Instrumentation getInstrumentation() {
		return mInstrumentation;
	}

	public Looper getLooper() {
		return Looper.getMainLooper();
	}

	public Handler getHandler() {
		return mH;
	}

	public String getProcessName() {
		return Application.getProcessName();
	}
	public static String currentPackageName() {
		return AtlLoadedApp.getPrimaryApplication().pkg.packageName;
	}
	public static String currentProcessName() {
		return Application.getProcessName();
	}
	public static final ThreadLocal<Intent> sCurrentBroadcastIntent = new ThreadLocal<>();

	public static Intent getIntentBeingBroadcast() {
		return sCurrentBroadcastIntent.get();
	}

	public static Application currentApplication() {
		return AtlLoadedApp.getPrimaryApplication().getApplication();
	}

	public Application getApplication() {
		return AtlLoadedApp.getPrimaryApplication().getApplication();
	}

	public Configuration getConfiguration() {
		return ContextImpl.sys_config;
	}

	private static final ArrayList<Activity> activities = new ArrayList<>();
	private static int startedActivities;
	private static boolean uiHidden;

	// A quick return to the app must not upload all textures again.
	private static final long GPU_TRIM_DELAY_MILLIS = 10000;
	private static final Runnable trimGpu = () -> ThreadedRenderer.trimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE);

	// The ATLTV_MEMORY_ values of src/backend/host.h
	private static final int MEMORY_SOFT_WARNING = 1;
	private static final int MEMORY_HARD_WARNING = 2;
	private static int memoryWarning;

	static void activityCreated(Activity activity) {
		activities.add(activity);
	}

	static void activityDestroyed(Activity activity) {
		activities.remove(activity);
	}

	/** True when an activity that the manifest puts into another process than the app is open. Call it on the main thread. */
	public static boolean hasActivityOfOtherProcess(String processName) {
		for (Activity activity : activities) {
			if (!activity.isFinishing() && activity.mActivityInfo != null && !processName.equals(activity.mActivityInfo.processName))
				return true;
		}
		return false;
	}

	static void activityStarted() {
		startedActivities++;
		uiHidden = false;
		sCurrentActivityThread.mH.removeCallbacks(trimGpu);
	}

	// AOSP gets TRIM_MEMORY_UI_HIDDEN from the activity manager when no activity of the app is visible
	static void activityStopped() {
		startedActivities--;
		final Handler handler = new Handler(Looper.getMainLooper());
		// check after the next message too, so that a finish() posted during a start can bring the previous activity back first
		handler.post(new Runnable() {
			@Override
			public void run() {
				handler.post(new Runnable() {
					@Override
					public void run() {
						if (startedActivities == 0 && !uiHidden) {
							uiHidden = true;
							handleTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN);
							if (memoryWarning == MEMORY_HARD_WARNING)
								trimHidden();
							else
								sCurrentActivityThread.mH.postDelayed(trimGpu, GPU_TRIM_DELAY_MILLIS);
						}
					}
				});
			}
		});
	}

	static ArrayList<ComponentCallbacks2> collectComponentCallbacks() {
		ArrayList<ComponentCallbacks2> callbacks = new ArrayList<>();
		AtlLoadedApp app = AtlLoadedApp.getPrimaryApplication();
		Application application = app.getApplication();
		if (application != null)
			callbacks.add(application);
		for (Activity activity : activities) {
			if (!activity.isFinishing())
				callbacks.add(activity);
		}
		callbacks.addAll(app.getRunningServices());
		callbacks.addAll(AtlContentProviders.getLoadedAppProviders());
		return callbacks;
	}

	// The backend calls this when the memory state of the TV changes.
	static void onLowMemoryWarning(int warning) {
		if (memoryWarning == warning)
			return;
		boolean worse = warning > memoryWarning;
		memoryWarning = warning;
		if (!worse)
			return;
		if (!uiHidden)
			handleTrimMemory(warning == MEMORY_SOFT_WARNING ? ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW : ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL);
		else if (warning == MEMORY_SOFT_WARNING)
			handleTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND);
		else
			trimHidden();
	}

	// WindowManagerGlobal.trimMemory(TRIM_MEMORY_COMPLETE) also destroys the renderers of the windows, so this trims only the cache.
	private static void trimHidden() {
		sCurrentActivityThread.mH.removeCallbacks(trimGpu);
		for (ComponentCallbacks2 callbacks : collectComponentCallbacks())
			callbacks.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE);
		trimGpu.run();
	}

	static void handleTrimMemory(int level) {
		final ArrayList<ComponentCallbacks2> callbacks = collectComponentCallbacks();
		final int N = callbacks.size();
		for (int i = 0; i < N; i++) {
			callbacks.get(i).onTrimMemory(level);
		}
		WindowManagerGlobal.getInstance().trimMemory(level);
	}

	private static ActivityRecord newActivities;
	private static final ArrayList<ActivityRecord> idleActivities = new ArrayList<>();

	private static void setClientState(ActivityRecord r, int state) {
		r.lifecycleState = state;
		switch (state) {
			case ClientTransaction.ON_CREATE:
				r.clientPaused = true;
				r.clientStopped = true;
				break;
			case ClientTransaction.ON_START:
				r.clientPaused = true;
				r.clientStopped = false;
				break;
			case ClientTransaction.ON_RESUME:
				r.clientPaused = false;
				r.clientStopped = false;
				break;
			case ClientTransaction.ON_PAUSE:
				r.clientPaused = true;
				r.clientStopped = false;
				break;
			case ClientTransaction.ON_STOP:
				r.clientPaused = true;
				r.clientStopped = true;
				break;
		}
	}

	private static boolean performResumeActivity(ActivityRecord r, boolean finalStateRequest) {
		Activity activity = r.activity;
		if (activity.isFinishing())
			return false;
		if (r.lifecycleState == ClientTransaction.ON_RESUME) {
			if (!finalStateRequest)
				Slog.e("ActivityThread", "Trying to resume activity which is already resumed");
			return false;
		}
		if (r.pendingIntents != null) {
			deliverNewIntents(r, r.pendingIntents);
			r.pendingIntents = null;
		}
		if (r.pendingResults != null) {
			activity.deliverResults(r.pendingResults);
			r.pendingResults = null;
		}
		if (finalStateRequest) {
			r.hideForNow = false;
			activity.mStartedActivity = false;
		}
		activity.performResume();
		setClientState(r, ClientTransaction.ON_RESUME);
		return true;
	}

	private static final class Idler implements MessageQueue.IdleHandler {
		@Override
		public boolean queueIdle() {
			ArrayList<ActivityRecord> list = new ArrayList<>(idleActivities);
			idleActivities.clear();
			for (ActivityRecord a : list) {
				if (a.activity != null && !a.activity.isFinishing())
					ActivityClient.activityIdle(a);
			}
			return false;
		}
	}

	static void handlePauseActivity(ActivityRecord r, boolean finished, boolean userLeaving) {
		Activity activity = r.activity;
		if (userLeaving)
			sCurrentActivityThread.mInstrumentation.callActivityOnUserLeaving(activity);
		if (r.clientPaused) {
			if (activity.isFinishing())
				return;
			Slog.e("ActivityThread", "Performing pause of activity that is not resumed: " + r);
		}
		if (finished)
			activity.finishing = true;
		performPauseActivityIfNeeded(r);
	}

	private static void performPauseActivityIfNeeded(ActivityRecord r) {
		if (r.clientPaused)
			return;
		sCurrentActivityThread.mInstrumentation.callActivityOnPause(r.activity);
		setClientState(r, ClientTransaction.ON_PAUSE);
	}

	static void reportStop(final ActivityRecord r) {
		final Bundle state = r.activity.stoppedState;
		ActivityTaskSupervisor.handler().post(new Runnable() {
			@Override
			public void run() {
				ActivityClient.activityStopped(r, state);
			}
		});
	}

	private static void deliverNewIntents(ActivityRecord r, List<Intent> intents) {
		for (Intent intent : intents)
			sCurrentActivityThread.mInstrumentation.callActivityOnNewIntent(r.activity, intent);
	}

	static void handleNewIntent(ActivityRecord r, List<Intent> intents) {
		deliverNewIntents(r, intents);
	}

	static void handleSendResult(ActivityRecord r, List<ActivityRecord.Result> results) {
		boolean resumed = !r.clientPaused;
		if (resumed)
			sCurrentActivityThread.mInstrumentation.callActivityOnPause(r.activity);
		r.activity.deliverResults(results);
		if (resumed)
			r.activity.performResume();
	}

	public static void setNightMode(int night) {
		Configuration config = new Configuration(ContextImpl.sys_config);
		config.uiMode = config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK | night;
		handleSystemConfigurationChanged(config);
	}

	static void handleSystemConfigurationChanged(Configuration config) {
		int changes = ContextImpl.sys_config.diff(config);
		if (changes == 0)
			return;
		ContextImpl.sys_config.setTo(config);
		ResourcesManager.getInstance().applyConfigurationToResources(config, CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO);
		for (ComponentCallbacks2 callback : collectComponentCallbacks()) {
			if (!(callback instanceof Activity)) {
				callback.onConfigurationChanged(new Configuration(config));
				continue;
			}
			Activity activity = (Activity)callback;
			if ((changes & ~activity.mActivityInfo.getRealConfigChanged()) != 0) {
				activity.recreate();
				continue;
			}
			activity.onConfigurationChanged(new Configuration(config));
			for (ViewRootImpl root : WindowManagerGlobal.getInstance().getRootViews(activity.getActivityToken()))
				root.updateConfiguration(Display.INVALID_DISPLAY);
		}
	}

	static void closeAllActivities() {
		ArrayList<ActivityRecord> all = new ArrayList<>();
		for (int i = ActivityTaskSupervisor.mRootTasks.size() - 1; i >= 0; i--)
			all.addAll(ActivityTaskSupervisor.mRootTasks.get(i).topToBottom());
		setWindows(null, null, new ArrayList<IBinder>(), true);
		for (ActivityRecord r : all) {
			if (r.activity == null || r.lifecycleState == ClientTransaction.ON_DESTROY || r.lifecycleState == ClientTransaction.PRE_ON_CREATE)
				continue;
			handleDestroyActivity(r, false);
		}
	}

	static void scheduleOnNewActivityOptions(final ActivityRecord r, final ActivityOptions options) {
		ActivityTaskSupervisor.handler().post(new Runnable() {
			@Override
			public void run() {
				if (r.activity != null)
					r.activity.onNewActivityOptions(options);
			}
		});
	}

	static final boolean DEBUG_CONFIGURATION = false;
	/** @hide */
	public static final String TAG = "ActivityThread";
	/** @hide */
	public static final boolean DEBUG_BROADCAST = false;
	private SplashScreen.SplashScreenManagerGlobal mSplashScreenGlobal;

	public static boolean isSystem() {
		return false;
	}

	public static String currentOpPackageName() {
		return currentPackageName();
	}

	public void registerSplashScreenManager(SplashScreen.SplashScreenManagerGlobal manager) {
		mSplashScreenGlobal = manager;
	}

	private static ActivityRecord recordForToken(IBinder token) {
		for (int i = ActivityTaskSupervisor.mRootTasks.size() - 1; i >= 0; i--) {
			for (ActivityRecord r : ActivityTaskSupervisor.mRootTasks.get(i).mChildren) {
				if (r.appToken == token)
					return r;
			}
		}
		return null;
	}

	public static boolean hasActivityRecord(IBinder token) {
		return recordForToken(token) != null;
	}

	public Activity getActivity(IBinder token) {
		ActivityRecord r = recordForToken(token);
		return r != null && r.lifecycleState != ClientTransaction.ON_DESTROY ? r.activity : null;
	}

	static Activity createActivity(String className, Intent intent, ActivityRecord r, IBinder token, Activity parent, Window preservedWindow) {
		AtlLoadedApp app = AtlLoadedApp.getPrimaryApplication();
		ActivityInfo info = null;
		for (PackageParser.Activity activity : app.pkg.activities) {
			if (className.equals(activity.className)) {
				info = activity.info;
				break;
			}
		}
		if (info == null && r != null)
			info = r.info;
		if (info == null) {
			info = new ActivityInfo();
			info.applicationInfo = app.pkg.applicationInfo;
			info.packageName = app.pkg.packageName;
			info.name = className;
		}
		ComponentName component = new ComponentName(app.pkg.packageName, className);
		ContextImpl context = ContextImpl.createActivityContext(app, token, Resources.selectDefaultTheme(info.getThemeResource(), app.effective_sdk_compat));
		Activity activity;
		try {
			activity = sCurrentActivityThread.mInstrumentation.newActivity(app.class_loader, className, intent);
		} catch (Exception e) {
			throw new RuntimeException("Unable to instantiate activity " + component + ": " + e.toString(), e);
		}
		intent = new Intent(intent);
		intent.setComponent(component);
		intent.setExtrasClassLoader(app.class_loader);
		int label = info.labelRes != 0 ? info.labelRes : app.pkg.applicationInfo.labelRes;
		CharSequence title = info.nonLocalizedLabel != null ? info.nonLocalizedLabel : label != 0 ? context.getText(label) : className;
		context.setOuterContext(activity);
		activity.attach(context, app.getApplication(), r, token, intent, info, title, parent, preservedWindow);
		int theme = info.getThemeResource();
		if (theme != 0)
			activity.setTheme(theme);
		return activity;
	}

	private static void performLaunchActivity(ActivityRecord r, Intent intent, String referrer, Activity.NonConfigurationInstances nonConfigurationInstances) {
		Window window = null;
		if (r.mPendingRemoveWindow != null && r.mPreserveWindow) {
			window = r.mPendingRemoveWindow;
			r.mPendingRemoveWindow = null;
			r.mPendingRemoveWindowManager = null;
		}
		Activity activity = createActivity(r.className, intent, r, r.appToken, null, window);
		activity.mReferrer = referrer;
		activity.savedState = r.state;
		activity.mLastNonConfigurationInstances = nonConfigurationInstances;
		activity.mStartedActivity = false;
		r.activity = activity;
	}

	private static void finishLaunchActivity(ActivityRecord r) {
		r.activity.performCreate();
		r.state = null;
		setClientState(r, ClientTransaction.ON_CREATE);
		r.pendingPostCreate = true;
	}

	static void handleLaunchActivity(ActivityRecord r, ArrayList<ActivityRecord.Result> pendingResults, ArrayList<Intent> pendingIntents, ActivityOptions activityOptions) {
		try {
			performLaunchActivity(r, r.intent, r.launchedFromPackage, null);
			r.pendingResults = pendingResults;
			r.pendingIntents = pendingIntents;
			if (activityOptions != null)
				r.activity.mPendingOptions = activityOptions;
			finishLaunchActivity(r);
		} catch (RuntimeException e) {
			setClientState(r, ClientTransaction.ON_DESTROY);
			r.removeFromHistory("launch-failed");
			ActivityTaskSupervisor.resumeFocusedTasksTopActivities();
			throw e;
		}
	}

	static void handleStartActivity(ActivityRecord r, ActivityOptions activityOptions) {
		Activity activity = r.activity;
		if (!r.clientStopped)
			throw new IllegalStateException("Can't start activity that is not stopped.");
		if (activity.isFinishing())
			return;
		if (activityOptions != null)
			activity.mPendingOptions = activityOptions;
		activity.performStart();
		setClientState(r, ClientTransaction.ON_START);
		if (r.pendingPostCreate) {
			r.pendingPostCreate = false;
			activity.performPostCreate();
		}
		updateVisibility(r, true);
	}

	private static void updateVisibility(ActivityRecord r, boolean show) {
		Activity activity = r.activity;
		View v = activity.mDecor;
		if (v == null || activity.mVisibleFromServer == show)
			return;
		activity.mVisibleFromServer = show;
		if (!show)
			v.setVisibility(View.INVISIBLE);
		else if (activity.mVisibleFromClient)
			activity.makeVisible();
	}

	static void handleStopActivity(ActivityRecord r) {
		Activity activity = r.activity;
		if (r.clientStopped) {
			if (activity.isFinishing())
				return;
			Slog.e("ActivityThread", "Performing stop of activity that is already stopped: " + r);
		}
		performPauseActivityIfNeeded(r);
		activity.performStop();
		setClientState(r, ClientTransaction.ON_STOP);
		updateVisibility(r, false);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	static void handleResumeActivity(ActivityRecord r, boolean finalStateRequest) {
		if (!performResumeActivity(r, finalStateRequest))
			return;
		Activity a = r.activity;
		boolean isForward = !r.resumedBefore;
		r.resumedBefore = true;
		int forwardBit = isForward ? WindowManager.LayoutParams.SOFT_INPUT_IS_FORWARD_NAVIGATION : 0;
		boolean willBeVisible = !a.mStartedActivity || ActivityClient.willActivityBeVisible(r);
		if (r.window == null && !a.finishing && willBeVisible) {
			r.window = a.getWindow();
			View decor = r.window.getDecorView();
			decor.setVisibility(View.INVISIBLE);
			WindowManager.LayoutParams l = r.window.getAttributes();
			a.mDecor = decor;
			l.type = WindowManager.LayoutParams.TYPE_BASE_APPLICATION;
			l.softInputMode |= forwardBit;
			if (r.mPreserveWindow) {
				a.mWindowAdded = true;
				r.mPreserveWindow = false;
				ViewRootImpl impl = decor.getViewRootImpl();
				if (impl != null)
					impl.notifyChildRebuilt();
			}
			if (a.mVisibleFromClient) {
				if (!a.mWindowAdded) {
					a.mWindowAdded = true;
					a.getWindowManager().addView(decor, l);
				} else {
					a.onWindowAttributesChanged(l);
				}
			}
		} else if (!willBeVisible) {
			r.hideForNow = true;
		}
		cleanUpPendingRemoveWindows(r, false);
		if (!a.finishing && willBeVisible && a.mDecor != null && !r.hideForNow) {
			ViewRootImpl impl = r.window.getDecorView().getViewRootImpl();
			WindowManager.LayoutParams l = impl != null ? impl.mWindowAttributes : r.window.getAttributes();
			if ((l.softInputMode & WindowManager.LayoutParams.SOFT_INPUT_IS_FORWARD_NAVIGATION) != forwardBit) {
				l.softInputMode = (l.softInputMode & ~WindowManager.LayoutParams.SOFT_INPUT_IS_FORWARD_NAVIGATION) | forwardBit;
				if (a.mVisibleFromClient)
					a.getWindowManager().updateViewLayout(r.window.getDecorView(), l);
			}
			a.mVisibleFromServer = true;
			if (a.mVisibleFromClient)
				a.makeVisible();
		}
		idleActivities.add(r);
		Looper.myQueue().addIdleHandler(new Idler());
	}

	private static void cleanUpPendingRemoveWindows(ActivityRecord r, boolean force) {
		if (r.mPreserveWindow && !force)
			return;
		if (r.mPendingRemoveWindow != null) {
			View decor = r.mPendingRemoveWindow.getDecorView();
			r.mPendingRemoveWindowManager.removeViewImmediate(decor);
			IBinder windowToken = decor.getWindowToken();
			if (windowToken != null)
				WindowManagerGlobal.getInstance().closeAll(windowToken, r.activity.getClass().getName(), "Activity");
		}
		r.mPendingRemoveWindow = null;
		r.mPendingRemoveWindowManager = null;
	}

	static void handleDestroyActivity(ActivityRecord r, boolean finishing) {
		Activity a = r.activity;
		if (finishing)
			a.finishing = true;
		performPauseActivityIfNeeded(r);
		if (!r.clientStopped) {
			a.performStop();
			setClientState(r, ClientTransaction.ON_STOP);
		}
		sCurrentActivityThread.mInstrumentation.callActivityOnDestroy(a);
		if (r.window != null)
			r.window.closeAllPanels();
		setClientState(r, ClientTransaction.ON_DESTROY);
		cleanUpPendingRemoveWindows(r, finishing);
		String who = a.getClass().getName();
		View v = a.mDecor;
		if (v != null) {
			WindowManager wm = a.getWindowManager();
			IBinder windowToken = v.getWindowToken();
			if (a.mWindowAdded) {
				if (r.mPreserveWindow) {
					r.mPendingRemoveWindow = r.window;
					r.mPendingRemoveWindowManager = wm;
					r.window.clearContentView();
				} else {
					wm.removeViewImmediate(v);
				}
			}
			if (windowToken != null && r.mPendingRemoveWindow == null)
				WindowManagerGlobal.getInstance().closeAll(windowToken, who, "Activity");
			else if (r.mPendingRemoveWindow != null)
				WindowManagerGlobal.getInstance().closeAllExceptView(r.appToken, v, who, "Activity");
			a.mDecor = null;
		}
		if (r.mPendingRemoveWindow == null)
			WindowManagerGlobal.getInstance().closeAll(r.appToken, who, "Activity");
		if (sCurrentActivityThread.mSplashScreenGlobal != null)
			sCurrentActivityThread.mSplashScreenGlobal.tokenDestroyed(r.appToken);
		if (finishing)
			ActivityClient.activityDestroyed(r);
	}

	static void handleRelaunchActivity(ActivityRecord r) {
		Activity old = r.activity;
		int state = r.lifecycleState;
		r.mPreserveWindow = !r.clientStopped && r.window != null;
		old.changingConfigurations = true;
		performPauseActivityIfNeeded(r);
		if (!r.clientStopped) {
			old.performStop(r.mPreserveWindow);
			setClientState(r, ClientTransaction.ON_STOP);
		}
		r.state = old.stoppedState;
		Activity.NonConfigurationInstances nonConfigurationInstances = old.retainNonConfigurationInstances();
		handleDestroyActivity(r, false);
		r.window = null;
		r.hideForNow = false;
		performLaunchActivity(r, old.getIntent(), old.mReferrer, nonConfigurationInstances);
		finishLaunchActivity(r);
		if (state != ClientTransaction.ON_CREATE && !r.activity.isFinishing()) {
			handleStartActivity(r, null);
			if (state != ClientTransaction.ON_START) {
				handleResumeActivity(r, false);
				if (state != ClientTransaction.ON_RESUME)
					performPauseActivityIfNeeded(r);
				if (state == ClientTransaction.ON_STOP)
					handleStopActivity(r);
			}
		}
		ActivityTaskSupervisor.windowsChanged();
	}

	public static void reportWindowDrawn(IBinder token) {
		final ActivityRecord r = recordForToken(token);
		if (r == null)
			return;
		ActivityTaskSupervisor.handler().post(new Runnable() {
			@Override
			public void run() {
				ActivityTaskSupervisor.onWindowsDrawn(r);
				if (r.activity != null && !r.activity.mEnterAnimationComplete)
					r.activity.dispatchEnterAnimationComplete();
			}
		});
	}

	public static boolean isAppTransitionSet() {
		return ActivityTaskSupervisor.isTransitionSet();
	}

	public static void reportAppTransitionFinished() {
		ActivityTaskSupervisor.handler().post(new Runnable() {
			@Override
			public void run() {
				ActivityTaskSupervisor.handleAppTransitionReady();
			}
		});
	}

	static void setWindows(ActivityRecord focused, ActivityRecord resumed, List<IBinder> topFirst, boolean appVisible) {
		AtlWindowManagerService.getInstance().setActivityStack(topFirst, focused != null ? focused.appToken : null);
		nativeSetWindows(resumed != null ? resumed.activity : null, appVisible);
	}

	private static native void nativeSetWindows(Activity current, boolean appVisible);
}
