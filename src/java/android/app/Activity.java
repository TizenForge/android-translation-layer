package android.app;

import android.util.EventLog;
import android.util.Log;
import android.view.WindowManager.LayoutParams;
import android.view.ViewManager;
import android.view.WindowManagerGlobal;
import android.widget.Toolbar;
import android.text.method.TextKeyListener;
import android.text.TextUtils;
import android.text.Selection;
import android.text.SpannableStringBuilder;
import android.content.pm.ActivityInfo;
import com.android.internal.app.ToolbarActionBar;
import com.android.internal.app.WindowDecorActionBar;
import com.android.internal.policy.PhoneWindow;
import com.android.server.tv.AtlTvInputManagerService;
import com.android.server.wm.AtlWindowManagerService;
import android.os.IBinder;
import android.app.ActionBar;
import android.app.role.RoleManager;
import android.atl.AtlDocumentPicker;
import android.atl.AtlHomeAccess;
import android.atl.AtlLoadedApp;
import android.atl.AtlPackageInstaller;
import android.atl.AtlPowerDialog;
import android.atl.AtlScreenCapture;
import android.atl.AtlServiceAccess;
import android.atl.AtlSystemActivities;
import android.atl.AtlTizenApps;
import android.atl.annotation.Export;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentCallbacks2;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.PackageParser;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.database.Cursor;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.os.PersistableBundle;
import android.os.SystemClock;
import android.os.UserHandle;
import android.util.ArrayMap;
import android.util.AttributeSet;
import android.util.Slog;
import android.util.SparseArray;
import android.view.ContextThemeWrapper;
import android.hardware.display.DisplayManagerGlobal;
import android.view.Display;
import android.view.DragAndDropPermissions;
import android.view.DragEvent;
import android.view.ActionMode;
import android.view.SearchEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewRootImpl;
import android.view.Window;
import android.view.WindowManager;
import android.view.WindowManagerImpl;
import android.window.SplashScreen;
import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class Activity extends ContextThemeWrapper implements Window.Callback, Window.OnWindowDismissedCallback,  LayoutInflater.Factory2, KeyEvent.Callback, ComponentCallbacks2, View.OnCreateContextMenuListener {
	private final static String TAG = "Activity";
	static final String FRAGMENTS_TAG = "android:fragments";

	public static final int RESULT_CANCELED = 0;
	public static final int RESULT_OK = -1;
	public static final int DONT_FINISH_TASK_WITH_ACTIVITY = 0;
	public static final int FINISH_TASK_WITH_ROOT_ACTIVITY = 1;
	public static final int FINISH_TASK_WITH_ACTIVITY = 2;

	Window mWindow;
	private WindowManager mWindowManager;
	View mDecor;
	boolean mWindowAdded;
	boolean mVisibleFromServer;
	boolean mVisibleFromClient = true;
	boolean mStartedActivity;
	Activity mParent;
	String mEmbeddedID;
	private IBinder mToken;
	ActivityInfo mActivityInfo;
	ActionBar mActionBar;
	private boolean mEnableDefaultActionBarUp;
	private MenuInflater mMenuInflater;
	private int mActionModeTypeStarting = ActionMode.TYPE_PRIMARY;
	private SpannableStringBuilder mDefaultKeySsb;
	int requested_orientation = -1 /*ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED*/; // dummy
	public Intent intent;
	ActivityRecord token;
	int mResultCode = RESULT_CANCELED;
	String mReferrer;
	boolean mResumed;
	boolean mEnterAnimationComplete;
	Intent mResultData;
	ActivityTransitionState mActivityTransitionState = new ActivityTransitionState();
	SharedElementCallback mEnterTransitionListener = SharedElementCallback.NULL_CALLBACK;
	SharedElementCallback mExitTransitionListener = SharedElementCallback.NULL_CALLBACK;
	ActivityOptions mPendingOptions;
	final Handler mHandler = new Handler();
	private TranslucentConversionListener mTranslucentCallback;
	private boolean mChangeCanvasToTranslucent;
	private boolean paused = true;
	private boolean started = false;
	private SplashScreen mSplashScreen;
	private static int visibleCount;
	private static boolean anyActivityCreated;
	private boolean visible;
	static Activity resumedActivity;
	private CharSequence title = null;
	private int titleColor;
	private boolean titleReady;
	final FragmentController mFragments = FragmentController.createController(new HostCallbacks());

	public LoaderManager getLoaderManager() {
		return mFragments.getLoaderManager();
	}
	boolean destroyed = false;
	private boolean stopped;
	private boolean postCreated;
	Bundle savedState;
	Bundle stoppedState;
	boolean changingConfigurations;
	NonConfigurationInstances mLastNonConfigurationInstances;
	boolean finishing = false;

	static boolean hasVisibleActivity() {
		return !anyActivityCreated || visibleCount > 0;
	}

	private void setVisibleState(boolean visible) {
		if (visible)
			anyActivityCreated = true;
		if (this.visible == visible)
			return;
		this.visible = visible;
		visibleCount += visible ? 1 : -1;
	}

	/**
	 * Helper function to be called from native code to construct main activity
	 *
	 * @param className  class name of activity or null
	 * @return  instance of main activity class
	 * @throws Exception
	 */
	private static String mainActivityClass(String className, Uri uri) {
		if (className == null) {
			for (PackageParser.Activity activity : AtlLoadedApp.getPrimaryApplication().pkg.activities) {
				if (!activity.isEnabled(0))
					continue;
				boolean done = false;
				for (PackageParser.IntentInfo intent : activity.intents) {
					Slog.i(TAG, intent.toString());
					if ((uri == null && (intent.hasCategory("android.intent.category.LAUNCHER") || intent.hasCategory("android.intent.category.LEANBACK_LAUNCHER")) && intent.hasAction("android.intent.action.MAIN")) || // NOLINT
					    (uri != null && intent.hasDataScheme(uri.getScheme())                  && intent.hasCategory("android.intent.category.DEFAULT"))) { // NOLINT
						className = activity.info.targetActivity != null ? activity.info.targetActivity : activity.className;
						done = true;
						break;
					}
				}
				if (done)
					break;
			}
		} else {
			className = className.replace('/', '.');
		}
		return className;
	}

	// Android draws this before the app code runs, from the theme of the activity that starts.
	private static Drawable startingWindowBackground(String className, String uriString) {
		AtlLoadedApp app = AtlLoadedApp.getPrimaryApplication();
		Intent received = AtlTizenApps.receivedIntent(System.getProperty("atltv.intent"));
		if (received != null)
			className = received.getComponent().getClassName();
		className = mainActivityClass(className, uriString != null ? Uri.parse(uriString) : null);
		if (className == null)
			return null;
		int theme_res = 0;
		for (PackageParser.Activity activity : app.pkg.activities)
			if (className.equals(activity.className))
				theme_res = activity.info.getThemeResource();
		Resources.Theme theme = app.createDefaultResources().newTheme();
		theme.applyStyle(Resources.selectDefaultTheme(theme_res, app.effective_sdk_compat), true);
		TypedArray a = theme.obtainStyledAttributes(new int[] {android.R.attr.windowBackground, android.R.attr.windowDisablePreview});
		Drawable background = a.getBoolean(1, false) ? null : a.getDrawable(0);
		a.recycle();
		return background;
	}

	@Export
	private static Intent createMainIntent(String className, String uriString) {
		Intent received = AtlTizenApps.receivedIntent(System.getProperty("atltv.intent"));
		if (received != null)
			return received;
		Uri uri = uriString != null ? Uri.parse(uriString) : null;
		className = mainActivityClass(className, uri);
		if (className == null) {
			if (uri != null)
				System.err.println("Failed to find Activity to launch URI: " + uri);
			else
				System.err.println("Failed to find main Activity");
			System.exit(1);
		}
		Intent intent = uri != null ? new Intent("android.intent.action.VIEW", uri) : new Intent();
		intent.setComponent(new ComponentName(AtlLoadedApp.getPrimaryApplication().pkg.packageName, className));
		return intent;
	}

	@Export
	private static void startMainActivity(Intent intent) {
		// The TV starts its Home app 8 s after the kernel. Launchers take a time below 15 s as "no boot yet" and skip their start actions.
		long early = 15500 - SystemClock.uptimeMillis();
		if (early > 0 && RoleManager.isHome()) {
			Log.i(TAG, "start of the Home app in " + early + " ms");
			ActivityClient.heldClass = intent.getComponent().getClassName();
			new Handler(Looper.getMainLooper()).postDelayed(() -> launchMainActivity(intent), early);
			return;
		}
		launchMainActivity(intent);
	}

	private static void launchMainActivity(Intent intent) {
		ActivityClient.heldClass = null;
		String className = explicitActivityClass(AtlLoadedApp.getPrimaryApplication().pkg, intent.getComponent());
		ActivityClient.startMainActivity(intent, className, intent.getData() == null ? ActivityRecord.LAUNCH_SOURCE_TYPE_HOME : ActivityRecord.LAUNCH_SOURCE_TYPE_APPLICATION);
	}

	// Another app starts an activity of this running app.
	@Export
	private static void onIntentReceived(String text) {
		Intent intent = AtlTizenApps.receivedIntent(text);
		if (intent == null)
			return;
		intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		String className = explicitActivityClass(AtlLoadedApp.getPrimaryApplication().pkg, intent.getComponent());
		ActivityClient.startActivity(null, intent, className, null, -1, ActivityRecord.LAUNCH_SOURCE_TYPE_APPLICATION, null);
	}

	// The Home key while this app is the Home app of the TV.
	@Export
	private static void onHomeRequested() {
		startHomeActivity();
	}

	static void startHomeActivity() {
		PackageParser.Package pkg = AtlLoadedApp.getPrimaryApplication().pkg;
		Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(pkg.packageName);
		String className = resolveActivityClass(pkg, intent);
		if (className == null)
			return;
		intent.setComponent(new ComponentName(pkg.packageName, className)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
		ActivityClient.startActivity(null, intent, className, null, -1, ActivityRecord.LAUNCH_SOURCE_TYPE_HOME, null);
	}

	static void startLauncherActivity() {
		PackageParser.Package pkg = AtlLoadedApp.getPrimaryApplication().pkg;
		String className = mainActivityClass(null, null);
		if (className == null)
			return;
		Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(new ComponentName(pkg.packageName, className));
		intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
		ActivityClient.startActivity(null, intent, className, null, -1, ActivityRecord.LAUNCH_SOURCE_TYPE_HOME, null);
	}

	public Activity() {
	}

	public final Application getApplication() {
		return (Application)getApplicationContext();
	}

	@Override
	public Object getSystemService(String name) {
		if (getBaseContext() == null)
			throw new IllegalStateException("System services not available to Activities before onCreate()");
		if (WINDOW_SERVICE.equals(name))
			return mWindowManager;
		return super.getSystemService(name);
	}

	public String getCallingPackage() {
		return ActivityClient.getCallingPackage(token);
	}

	public ComponentName getComponentName() {
		return intent.getComponent();
	}

	private String componentShortString() {
		ComponentName component = intent == null ? null : intent.getComponent();
		return component == null ? "[Unknown]" : component.toShortString();
	}

	public Intent getIntent() {
		return intent;
	}

	public int getRequestedOrientation() {
		return requested_orientation;
	}

	public void setRequestedOrientation(int orientation) {
		requested_orientation = orientation;
	}

	public boolean isFinishing() {
		return finishing;
	}

	public final boolean requestWindowFeature(int featureId) {
		return getWindow().requestFeature(featureId);
	}

	@Export
	protected void onCreate(Bundle savedInstanceState) {
		Slog.i(TAG, "- onCreate - yay!");
		ActivityThread.activityCreated(this);
		if (mLastNonConfigurationInstances != null)
			mFragments.restoreLoaderNonConfig(mLastNonConfigurationInstances.loaders);
		if (savedInstanceState != null) {
			Parcelable p = savedInstanceState.getParcelable(FRAGMENTS_TAG);
			mFragments.restoreAllState(p, mLastNonConfigurationInstances != null ? mLastNonConfigurationInstances.fragments : null);
		}
		mFragments.dispatchCreate();
		dispatchActivityCreated(savedInstanceState);
	}

	@Export
	protected void onPostCreate(Bundle savedInstanceState) {
		Slog.i(TAG, "- onPostCreate - yay!");
		titleReady = true;
		onTitleChanged(getTitle(), getTitleColor());
	}

	@Export
	protected void onStart() {
		Slog.i(TAG, "- onStart - yay!");
		if (!started) {
			started = true;
			ActivityThread.activityStarted();
		}
		mFragments.doLoaderStart();
		dispatchActivityStarted();
	}

	protected void onRestart() {
		Slog.i(TAG, "- onRestart - yay!");
	}

	@Export
	protected void onResume() {
		Slog.i(TAG, "- onResume - yay!");
		dispatchActivityResumed();
		mActivityTransitionState.onResume(this);
	}

	@Export
	protected void onPostResume() {
		Slog.i(TAG, "- onPostResume - yay!");
		final Window win = getWindow();
		if (win != null)
			win.makeActive();
	}

	@Export
	protected void onPause() {
		Slog.i(TAG, "- onPause - yay!");
		dispatchActivityPaused();
	}

	@Export
	protected void onStop() {
		Slog.i(TAG, "- onStop - yay!");
		if (started) {
			started = false;
			ActivityThread.activityStopped();
		}
		mActivityTransitionState.onStop(this);
		dispatchActivityStopped();
		mTranslucentCallback = null;
	}

	public final SplashScreen getSplashScreen() {
		synchronized (this) {
			if (mSplashScreen == null)
				mSplashScreen = new SplashScreen.SplashScreenImpl(this);
			return mSplashScreen;
		}
	}

	@Export
	protected void onDestroy() {
		Slog.i(TAG, "- onDestroy - yay!");
		if (started) {
			started = false;
			ActivityThread.activityStopped();
		}
		closeManagedCursorsAndDialogs();
		ActivityThread.activityDestroyed(this);
		dispatchActivityDestroyed();
	}

	@Export
	void performCreate() {
		try {
			instrumentation().callActivityOnCreate(this, savedState);
		} catch (Exception e) {
			throw new RuntimeException("Unable to start activity " + getComponentName() + ": " + e.toString(), e);
		}
	}

	final void performCreate(Bundle icicle) {
		performCreate(icicle, null);
	}

	final void performCreate(Bundle icicle, PersistableBundle persistentState) {
		setVisibleState(true);
		dispatchActivityPreCreated(icicle);
		if (persistentState != null)
				onCreate(icicle, persistentState);
		else
			onCreate(icicle);
		mActivityTransitionState.readState(icicle);
		mFragments.dispatchActivityCreated();
		mActivityTransitionState.setEnterActivityOptions(this, getActivityOptions());
		dispatchActivityPostCreated(icicle);
	}

	void dispatchEnterAnimationComplete() {
		mEnterAnimationComplete = true;
		instrumentation().onEnterAnimationComplete();
		onEnterAnimationComplete();
	}

	public void onEnterAnimationComplete() {
	}

	public void onCreate(Bundle savedInstanceState, PersistableBundle persistentState) {
		onCreate(savedInstanceState);
	}

	final void performRestoreInstanceState(Bundle savedInstanceState) {
		onRestoreInstanceState(savedInstanceState);
		restoreManagedDialogs(savedInstanceState);
	}

	final void performRestoreInstanceState(Bundle savedInstanceState, PersistableBundle persistentState) {
		onRestoreInstanceState(savedInstanceState, persistentState);
		if (savedInstanceState != null)
			restoreManagedDialogs(savedInstanceState);
	}

	public void onRestoreInstanceState(Bundle savedInstanceState, PersistableBundle persistentState) {
		if (savedInstanceState != null)
			onRestoreInstanceState(savedInstanceState);
	}

	public void onPostCreate(Bundle savedInstanceState, PersistableBundle persistentState) {
		onPostCreate(savedInstanceState);
	}

	final void performSaveInstanceState(Bundle outState) {
		onSaveInstanceState(outState);
		saveManagedDialogs(outState);
	}

	final void performSaveInstanceState(Bundle outState, PersistableBundle outPersistentState) {
		onSaveInstanceState(outState, outPersistentState);
		saveManagedDialogs(outState);
	}

	public void onSaveInstanceState(Bundle outState, PersistableBundle outPersistentState) {
		onSaveInstanceState(outState);
	}

	private static Instrumentation instrumentation() {
		return ActivityThread.currentActivityThread().getInstrumentation();
	}

	@Export
	void performPostCreate() {
		if (postCreated)
			return;
		postCreated = true;
		if (savedState != null)
			instrumentation().callActivityOnRestoreInstanceState(this, savedState);
		instrumentation().callActivityOnPostCreate(this, savedState);
	}

	@Export
	void performResume() {
		try {
			dispatchActivityPreResumed();
			mFragments.execPendingActions();
			mLastNonConfigurationInstances = null;
			instrumentation().callActivityOnResume(this);
			paused = false;
			resumedActivity = this;
			mFragments.dispatchResume();
			mFragments.execPendingActions();
			onPostResume();
			dispatchActivityPostResumed();
			if (mParent == null)
				onTopResumedActivityChanged(true);
		} catch (Exception e) {
			throw new RuntimeException("Unable to resume activity " + componentShortString() + ": " + e.toString(), e);
		}
	}

	@Export
	void performPause() {
		try {
			if (!paused && mParent == null)
				onTopResumedActivityChanged(false);
			dispatchActivityPrePaused();
			mFragments.dispatchPause();
			onPause();
			paused = true;
			if (resumedActivity == this)
				resumedActivity = null;
			dispatchActivityPostPaused();
		} catch (Exception e) {
			throw new RuntimeException("Unable to pause activity " + componentShortString() + ": " + e.toString(), e);
		}
	}

	@Export
	void performStop() {
		performStop(false);
	}

	void performStop(boolean preserveWindow) {
		try {
			if (stopped)
				return;
			mFragments.doLoaderStop(changingConfigurations);
			dispatchActivityPreStopped();
			mFragments.dispatchStop();
			instrumentation().callActivityOnStop(this);
			releaseManagedCursors();
			mEnterAnimationComplete = false;
			mResumed = false;
			stopped = true;
			if (!preserveWindow && mWindow != null && mParent == null)
				WindowManagerGlobal.getInstance().setStoppedState(getActivityToken(), true);
			setVisibleState(false);
			dispatchActivityPostStopped();
			if (!finishing) {
				stoppedState = new Bundle();
				instrumentation().callActivityOnSaveInstanceState(this, stoppedState);
				mActivityTransitionState.saveState(stoppedState);
			}
		} catch (Exception e) {
			throw new RuntimeException("Unable to stop activity " + componentShortString() + ": " + e.toString(), e);
		}
		QueuedWork.waitToFinish();
	}

	@Export
	void performDestroy() {
		try {
			if (destroyed)
				return;
			dispatchActivityPreDestroyed();
			destroyed = true;
			PendingIntent.cancelActivityResults(this);
			mWindow.destroy();
			setVisibleState(false);
			mFragments.dispatchDestroy();
			onDestroy();
			mFragments.doLoaderDestroy();
			dispatchActivityPostDestroyed();
		} catch (Exception e) {
			throw new RuntimeException("Unable to destroy activity " + componentShortString() + ": " + e.toString(), e);
		}
	}

	@Export
	public void onWindowFocusChanged(boolean hasFocus) {
		Slog.i(TAG, "- onWindowFocusChanged - yay! (hasFocus: " + hasFocus + ")");

		return;
	}

	private static final String WINDOW_HIERARCHY_TAG = "android:viewHierarchyState";

	protected void onSaveInstanceState(Bundle outState) {
		outState.putBundle(WINDOW_HIERARCHY_TAG, mWindow.saveHierarchyState());
		Parcelable p = mFragments.saveAllState();
		if (p != null)
			outState.putParcelable(FRAGMENTS_TAG, p);
		dispatchActivitySaveInstanceState(outState);
	}

	protected void onRestoreInstanceState(Bundle savedInstanceState) {
		if (mWindow != null) {
			Bundle windowState = savedInstanceState.getBundle(WINDOW_HIERARCHY_TAG);
			if (windowState != null)
				mWindow.restoreHierarchyState(windowState);
		}
	}

	public void onConfigurationChanged(Configuration newConfig) {
		mFragments.dispatchConfigurationChanged(newConfig);
	}

	public void onLowMemory() {
		mFragments.dispatchLowMemory();
	}

	public void onTrimMemory(int level) {
		mFragments.dispatchTrimMemory(level);
	}

	/* --- */

	@Override
	public void setTheme(int resid) {
		super.setTheme(resid);
		mWindow.setTheme(resid);
	}

	public void setContentView(int layoutResID) {
		getWindow().setContentView(layoutResID);
		initWindowDecorActionBar();
	}

	public void setContentView(View view, ViewGroup.LayoutParams layoutParams) {
		getWindow().setContentView(view, layoutParams);
		initWindowDecorActionBar();
	}

	public void setContentView(View view) {
		getWindow().setContentView(view);
		initWindowDecorActionBar();
	}

	public void addContentView(View view, ViewGroup.LayoutParams params) {
		getWindow().addContentView(view, params);
		initWindowDecorActionBar();
	}

	public <T extends android.view.View> T findViewById(int id) {
		View view = mWindow.findViewById(id);

		return (T)view;
	}

	public Window getWindow() {
		return mWindow;
	}

	public Display getDisplay() {
		return super.getDisplay();
	}

	public final void runOnUiThread(Runnable action) {
		if (Looper.myLooper() == Looper.getMainLooper()) {
			action.run();
		} else {
			new Handler(Looper.getMainLooper()).post(action);
		}
	}

	protected void onActivityResult(int requestCode, int resultCode, Intent data) {}

	private static final List<String> FILE_CHOOSER_ACTIONS = Arrays.asList(
	    "android.intent.action.OPEN_DOCUMENT",
	    "android.intent.action.CREATE_DOCUMENT",
	    "android.intent.action.OPEN_DOCUMENT_TREE"
	);

	// callback from native code
	@Export
	protected void fileChooserResultCallback(final int requestCode, final int resultCode, int action, String uri) {
		final Intent data = uri != null ? new Intent(FILE_CHOOSER_ACTIONS.get(action), Uri.parse(uri)) : null;
		new Handler(Looper.getMainLooper()).post(new Runnable() {
			@Override
			public void run() {
				mFragments.noteStateNotSaved();
				onActivityResult(requestCode, resultCode, data);
			}
		});
	}

	private String resolveActivityClass(Intent intent) {
		if (intent.getComponent() != null)
			return explicitActivityClass(AtlLoadedApp.getPrimaryApplication().pkg, intent.getComponent());
		if (intent.getPackage() != null && !intent.getPackage().equals(getPackageName()))
			return null;
		if (intent.getPackage() == null && (Intent.ACTION_SEND.equals(intent.getAction()) || ContextImpl.isWebIntent(intent)))
			return null;
		return resolveActivityClass(AtlLoadedApp.getPrimaryApplication().pkg, intent);
	}

	static String explicitActivityClass(PackageParser.Package pkg, ComponentName component) {
		if (pkg.packageName.equals(component.getPackageName())) {
			for (PackageParser.Activity activity : pkg.activities) {
				if (activity.className.equals(component.getClassName()) && activity.isEnabled(0))
					return activity.info.targetActivity != null ? activity.info.targetActivity : activity.className;
			}
		}
		throw new ActivityNotFoundException("Unable to find explicit activity class " + component.toShortString()
		                                    + "; have you declared this activity in your AndroidManifest.xml?");
	}

	static String resolveActivityClass(PackageParser.Package pkg, Intent intent) {
		if (intent.getPackage() == null && intent.getAction() == null && intent.getType() == null && intent.getScheme() == null)
			return null;
		String className = null;
		int bestScore = 0;
		for (PackageParser.Activity activity : pkg.activities) {
			if (!activity.isEnabled(0))
				continue;
			for (PackageParser.IntentInfo intentInfo : activity.intents) {
				if (!intentInfo.hasCategory(Intent.CATEGORY_DEFAULT))
					continue;
				int score = intentInfo.match(intent.getAction(), intent.getType(), intent.getScheme(), intent.getData(), intent.getCategories(), TAG);
				if (score > bestScore) {
					className = activity.info.targetActivity != null ? activity.info.targetActivity : activity.className;
					bestScore = score;
				}
			}
		}
		return className;
	}

	private static boolean handledOutside(Intent intent) {
		return intent.getData() != null || ContextImpl.isSettingsIntent(intent) || Intent.ACTION_SEND.equals(intent.getAction()) || Intent.ACTION_CHOOSER.equals(intent.getAction());
	}

	public void startActivityForResult(Intent intent, int requestCode, Bundle options) {
		Slog.i(TAG, "startActivityForResult(" + intent + ", " + requestCode + "," + options + ") called");
		if (mParent != null) {
			mParent.startActivityFromChild(this, intent, requestCode, options);
			return;
		}
		options = transferSpringboardActivityOptions(options);
		Instrumentation.ActivityResult ar = instrumentation().execStartActivity(this, null, null, this, intent, requestCode, options);
		if (ar != null)
			sendResult(null, requestCode, ar.getResultCode(), ar.getResultData());
		if (requestCode >= 0)
			mStartedActivity = true;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void startActivityFromFragment(Fragment fragment, Intent intent, int requestCode) {
		startActivityFromFragment(fragment, intent, requestCode, null);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void startActivityFromFragment(Fragment fragment, Intent intent, int requestCode, Bundle options) {
		startActivityForResult(fragment.mWho, intent, requestCode, options);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	@Override
	public void startActivityForResult(String who, Intent intent, int requestCode, Bundle options) {
		options = transferSpringboardActivityOptions(options);
		Instrumentation.ActivityResult ar = instrumentation().execStartActivity(this, null, null, who, intent, requestCode, options);
		if (ar != null)
			sendResult(who, requestCode, ar.getResultCode(), ar.getResultData());
	}

	@Override
	public boolean canStartActivityForResult() {
		return true;
	}

	void atlStartActivity(Intent intent, String who, int requestCode, Bundle options) {
		final ActivityOptions launchOptions = options != null ? new ActivityOptions(options) : null;
		if (Intent.ACTION_CHOOSER.equals(intent.getAction()) && intent.getParcelableExtra(Intent.EXTRA_INTENT) instanceof Intent) {
			// there is no chooser UI, so start the only match as if the user picked it
			Intent target = (Intent)intent.getParcelableExtra(Intent.EXTRA_INTENT);
			if (target.getComponent() == null && !(target.getPackage() == null && (Intent.ACTION_SEND.equals(target.getAction()) || ContextImpl.isWebIntent(target)))) {
				ResolveInfo info = getPackageManager().resolveActivity(target, PackageManager.MATCH_DEFAULT_ONLY);
				if (info != null) {
					target = new Intent(target);
					target.setComponent(new ComponentName(info.activityInfo.applicationInfo.packageName, info.activityInfo.name));
				}
			}
			intent = target;
		}
		intent = AtlSystemActivities.withoutPackage(intent);
		if (AtlTizenApps.start(intent) || AtlTvInputManagerService.start(intent)) {
			if (requestCode >= 0)
				dispatchActivityResult(who, requestCode, RESULT_CANCELED, null, "");
			return;
		}
		String resolved = AtlScreenCapture.handles(intent) ? AtlScreenCapture.class.getName() : resolveActivityClass(intent);
		if (resolved == null)
			resolved = AtlSystemActivities.classFor(this, intent);
		final String className = resolved;
		if (className != null) {
			final Intent launchIntent = intent;
			final Bundle exitOptions = options;
			final ActivityRecord[] sequence = ActivityClient.currentSequence();
			if (Looper.myLooper() != Looper.getMainLooper()) {
				new Handler(Looper.getMainLooper()).post(new Runnable() {
					@Override
					public void run() {
						ActivityClient.startActivity(Activity.this, launchIntent, className, who, requestCode, ActivityRecord.LAUNCH_SOURCE_TYPE_APPLICATION, launchOptions, sequence);
						cancelInputsAndStartExitTransition(exitOptions);
					}
				});
				return;
			}
			ActivityClient.startActivity(this, launchIntent, className, who, requestCode, ActivityRecord.LAUNCH_SOURCE_TYPE_APPLICATION, launchOptions, sequence);
			cancelInputsAndStartExitTransition(options);
		} else if (handledOutside(intent)) {
			// an activity context needs no NEW_TASK; the context check does
			super.startActivity(new Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
			if (requestCode >= 0)
				sendResult(who, requestCode, RESULT_CANCELED, null);
		} else {
			if (requestCode >= 0)
				sendResult(who, requestCode, RESULT_CANCELED, null);
			throw new ActivityNotFoundException("No Activity found to handle " + intent);
		}
	}

	@Override
	public void startActivity(Intent intent) {
		startActivity(intent, null);
	}

	@Override
	public void startActivity(Intent intent, Bundle options) {
		startActivityForResult(intent, -1, options);
	}

	@Override
	public void startActivities(Intent[] intents) {
		startActivities(intents, null);
	}

	@Override
	public void startActivities(Intent[] intents, Bundle options) {
		ActivityClient.beginSequence();
		try {
			for (int i = 0; i < intents.length; i++)
				instrumentation().execStartActivity(this, null, null, this, intents[i], -1, i == intents.length - 1 ? options : null);
		} finally {
			ActivityClient.endSequence();
		}
	}

	final void performUserLeaving() {
		onUserInteraction();
		onUserLeaveHint();
	}

	public void startActivityForResult(Intent intent, int requestCode) {
		startActivityForResult(intent, requestCode, null);
	}

	public void setResult(int resultCode, Intent data) {
		synchronized (this) {
			mResultCode = resultCode;
			mResultData = data;
		}
	}

	public void setResult(int resultCode) {
		setResult(resultCode, null);
	}

	void sendResult(final String who, final int requestCode, final int resultCode, final Intent data) {
		if (token != null) {
			token.sendResult(who, requestCode, resultCode, data);
			return;
		}
		new Handler(Looper.getMainLooper()).post(new Runnable() {
			@Override
			public void run() {
				if (!destroyed)
					dispatchActivityResult(who, requestCode, resultCode, data, "");
			}
		});
	}

	void deliverResults(List<ActivityRecord.Result> results) {
		for (ActivityRecord.Result result : results) {
			dispatchActivityResult(result.resultWho, result.requestCode, result.resultCode, result.data, "");
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	void dispatchActivityResult(String who, int requestCode, int resultCode, Intent data, String reason) {
		mFragments.noteStateNotSaved();
		if (who == null) {
			onActivityResult(requestCode, resultCode, data);
		} else if (who.startsWith("@android:view:")) {
			for (ViewRootImpl viewRoot : WindowManagerGlobal.getInstance().getRootViews(getActivityToken())) {
				if (viewRoot.getView() != null && viewRoot.getView().dispatchActivityResult(who, requestCode, resultCode, data))
					return;
			}
		} else {
			Fragment fragment = mFragments.findFragmentByWho(who);
			if (fragment != null)
				fragment.onActivityResult(requestCode, resultCode, data);
		}
	}

	protected void onChildTitleChanged(Activity childActivity, CharSequence title) {
	}

	public void onCreateNavigateUpTaskStack(TaskStackBuilder builder) {
		builder.addParentStack(this);
	}

	public void onPrepareNavigateUpTaskStack(TaskStackBuilder builder) {
	}

	private static final String SAVED_DIALOG_IDS_KEY = "android:savedDialogIds";
	private static final String SAVED_DIALOGS_TAG = "android:savedDialogs";
	private static final String SAVED_DIALOG_KEY_PREFIX = "android:dialog_";
	private static final String SAVED_DIALOG_ARGS_KEY_PREFIX = "android:dialog_args_";

	private static class ManagedDialog {
		Dialog mDialog;
		Bundle mArgs;
	}

	private SparseArray<ManagedDialog> mManagedDialogs;

	private void restoreManagedDialogs(Bundle savedInstanceState) {
		final Bundle b = savedInstanceState.getBundle(SAVED_DIALOGS_TAG);
		if (b == null) {
			return;
		}
		final int[] ids = b.getIntArray(SAVED_DIALOG_IDS_KEY);
		final int numDialogs = ids.length;
		mManagedDialogs = new SparseArray<ManagedDialog>(numDialogs);
		for (int i = 0; i < numDialogs; i++) {
			final Integer dialogId = ids[i];
			Bundle dialogState = b.getBundle(savedDialogKeyFor(dialogId));
			if (dialogState != null) {
				final ManagedDialog md = new ManagedDialog();
				md.mArgs = b.getBundle(savedDialogArgsKeyFor(dialogId));
				md.mDialog = createDialog(dialogId, dialogState, md.mArgs);
				if (md.mDialog != null) {
					mManagedDialogs.put(dialogId, md);
					onPrepareDialog(dialogId, md.mDialog, md.mArgs);
					md.mDialog.onRestoreInstanceState(dialogState);
				}
			}
		}
	}

	private Dialog createDialog(Integer dialogId, Bundle state, Bundle args) {
		final Dialog dialog = onCreateDialog(dialogId, args);
		if (dialog == null) {
			return null;
		}
		dialog.dispatchOnCreate(state);
		return dialog;
	}

	private static String savedDialogKeyFor(int key) {
		return SAVED_DIALOG_KEY_PREFIX + key;
	}

	private static String savedDialogArgsKeyFor(int key) {
		return SAVED_DIALOG_ARGS_KEY_PREFIX + key;
	}

	private void saveManagedDialogs(Bundle outState) {
		if (mManagedDialogs == null) {
			return;
		}
		final int numDialogs = mManagedDialogs.size();
		if (numDialogs == 0) {
			return;
		}
		Bundle dialogState = new Bundle();
		int[] ids = new int[mManagedDialogs.size()];
		for (int i = 0; i < numDialogs; i++) {
			final int key = mManagedDialogs.keyAt(i);
			ids[i] = key;
			final ManagedDialog md = mManagedDialogs.valueAt(i);
			dialogState.putBundle(savedDialogKeyFor(key), md.mDialog.onSaveInstanceState());
			if (md.mArgs != null) {
				dialogState.putBundle(savedDialogArgsKeyFor(key), md.mArgs);
			}
		}
		dialogState.putIntArray(SAVED_DIALOG_IDS_KEY, ids);
		outState.putBundle(SAVED_DIALOGS_TAG, dialogState);
	}

	protected Dialog onCreateDialog(int id) {
		return null;
	}

	protected Dialog onCreateDialog(int id, Bundle args) {
		return onCreateDialog(id);
	}

	protected void onPrepareDialog(int id, Dialog dialog) {
		dialog.setOwnerActivity(this);
	}

	protected void onPrepareDialog(int id, Dialog dialog, Bundle args) {
		onPrepareDialog(id, dialog);
	}

	public final void showDialog(int id) {
		showDialog(id, null);
	}

	public final boolean showDialog(int id, Bundle args) {
		if (mManagedDialogs == null) {
			mManagedDialogs = new SparseArray<ManagedDialog>();
		}
		ManagedDialog md = mManagedDialogs.get(id);
		if (md == null) {
			md = new ManagedDialog();
			md.mDialog = createDialog(id, null, args);
			if (md.mDialog == null) {
				return false;
			}
			mManagedDialogs.put(id, md);
		}
		md.mArgs = args;
		onPrepareDialog(id, md.mDialog, args);
		md.mDialog.show();
		return true;
	}

	public final void dismissDialog(int id) {
		if (mManagedDialogs == null) {
			throw missingDialog(id);
		}
		final ManagedDialog md = mManagedDialogs.get(id);
		if (md == null) {
			throw missingDialog(id);
		}
		md.mDialog.dismiss();
	}

	private IllegalArgumentException missingDialog(int id) {
		return new IllegalArgumentException("no dialog with id " + id + " was ever "
				+ "shown via Activity#showDialog");
	}

	public final void removeDialog(int id) {
		if (mManagedDialogs != null) {
			final ManagedDialog md = mManagedDialogs.get(id);
			if (md != null) {
				md.mDialog.dismiss();
				mManagedDialogs.remove(id);
			}
		}
	}

	public void finish() {
		finish(DONT_FINISH_TASK_WITH_ACTIVITY);
	}

	private void finish(final int finishTask) {
		if (mParent != null) {
			mParent.finishFromChild(this);
			return;
		}
		if (Looper.myLooper() != Looper.getMainLooper()) {
			new Handler(Looper.getMainLooper()).post(new Runnable() {
				@Override
				public void run() {
					finish(finishTask);
				}
			});
			return;
		}
		int code;
		Intent data;
		synchronized (this) {
			code = mResultCode;
			data = mResultData;
		}
		if (ActivityClient.finishActivity(token, code, data, finishTask))
			finishing = true;
	}

	public Object getLastNonConfigurationInstance() {
		return mLastNonConfigurationInstances != null ? mLastNonConfigurationInstances.activity : null;
	}

	public Object onRetainNonConfigurationInstance() {
		return null;
	}

	public void onAttachFragment(Fragment fragment) {}

	public FragmentManager getFragmentManager() {
		return mFragments.getFragmentManager();
	}

	public LayoutInflater getLayoutInflater() {
		return getWindow().getLayoutInflater();
	}

	@Override
	public boolean isUiContext() {
		return true;
	}

	public boolean isChangingConfigurations() {
		return changingConfigurations;
	}

	@Override
	public void onContentChanged() {
		Slog.i(TAG, "- onContentChanged - yay!");
	}

	public boolean onCreateOptionsMenu(Menu menu) {
		return true;
	}

	@Override
	public View onCreatePanelView(int featureId) {
		return null;
	}

	public boolean onPrepareOptionsMenu(Menu menu) {
		return true;
	}

	public boolean onOptionsItemSelected(MenuItem item) {
		return false;
	}

	public void onOptionsMenuClosed(Menu menu) {}

	public void onContextMenuClosed(Menu menu) {}

	public void atl_set_title(CharSequence title) {
		this.title = title;
	}

	public void setTitle(CharSequence title) {
		this.title = title;
		onTitleChanged(title, titleColor);
		if (mParent != null)
			mParent.onChildTitleChanged(this, title);
	}

	public void setTitle(int titleId) {
		setTitle(getText(titleId));
	}

	public final int getTitleColor() {
		return titleColor;
	}

	public CharSequence getTitle() {
		return title;
	}

	public void setIntent(Intent newIntent) {
		this.intent = newIntent;
	}

	public Intent getParentActivityIntent() {
		return null;
	}

	public void recreate() {
		if (Looper.myLooper() != Looper.getMainLooper())
			throw new IllegalStateException("Must be called from main thread");
		new Handler(Looper.getMainLooper()).post(new Runnable() {
			@Override
			public void run() {
				relaunch();
			}
		});
	}

	private void relaunch() {
		if (finishing || destroyed || token == null)
			return;
		changingConfigurations = true;
		ActivityThread.handleRelaunchActivity(token);
	}

	public String getLocalClassName() {
		final String pkg = getPackageName();
		final String cls = this.getClass().getName();
		int packageLen = pkg.length();
		if (!cls.startsWith(pkg) || cls.length() <= packageLen || cls.charAt(packageLen) != '.') {
			return cls;
		}
		return cls.substring(packageLen + 1);
	}

	public SharedPreferences getPreferences(int mode) {
		return getSharedPreferences(getLocalClassName(), mode);
	}

	protected void onNewIntent(Intent intent) {}

	@Export
	void performNewIntent(Intent intent) {
		mFragments.noteStateNotSaved();
		onNewIntent(intent);
	}

	public boolean isDestroyed() {
		return destroyed;
	}

	public void finishAffinity() {
		synchronized (this) {
			if (mResultCode != RESULT_CANCELED || mResultData != null)
				throw new IllegalStateException("Can not be called to deliver a result");
		}
		if (ActivityClient.finishActivityAffinity(token))
			finishing = true;
	}

	public void overridePendingTransition(int enterAnim, int exitAnim) {
		AtlWindowManagerService.getInstance().overridePendingTransition(this, enterAnim, exitAnim);
	}

	public boolean isTaskRoot() {
		return ActivityClient.getTaskForActivity(token, true) >= 0;
	}

	public void postponeEnterTransition() {
		mActivityTransitionState.postponeEnterTransition();
	}

	public void startPostponedEnterTransition() {
		mActivityTransitionState.startPostponedEnterTransition();
	}

	public boolean isActivityTransitionRunning() {
		return mActivityTransitionState.isTransitionRunning();
	}

	public void onActivityReenter(int resultCode, Intent data) {}

	final boolean isTopOfTask() {
		if (token == null || mWindow == null)
			return false;
		return ActivityClient.isTopOfTask(token);
	}

	public boolean setTranslucent(boolean translucent) {
		if (translucent) {
			return convertToTranslucent(null, null);
		} else {
			return convertFromTranslucentInternal();
		}
	}

	public void convertFromTranslucent() {
		convertFromTranslucentInternal();
	}

	private boolean convertFromTranslucentInternal() {
		mTranslucentCallback = null;
		return ActivityClient.convertFromTranslucent(token);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	// ATL has no draw report for the windows below, so the conversion completes after the next frame.
	public boolean convertToTranslucent(TranslucentConversionListener callback, ActivityOptions options) {
		mTranslucentCallback = callback;
		mChangeCanvasToTranslucent = ActivityClient.convertToTranslucent(token, options);
		if (!mChangeCanvasToTranslucent && mTranslucentCallback != null) {
			mTranslucentCallback.onTranslucentConversionComplete(true);
		} else if (mChangeCanvasToTranslucent) {
			android.view.Choreographer.getInstance().postFrameCallback(new android.view.Choreographer.FrameCallback() {
				@Override
				public void doFrame(long frameTimeNanos) {
					mHandler.post(new Runnable() {
						@Override
						public void run() {
							onTranslucentConversionComplete(true);
						}
					});
				}
			});
		}
		return mChangeCanvasToTranslucent;
	}

	void onTranslucentConversionComplete(boolean drawComplete) {
		if (mTranslucentCallback != null) {
			mTranslucentCallback.onTranslucentConversionComplete(drawComplete);
			mTranslucentCallback = null;
		}
	}

	public void onNewActivityOptions(ActivityOptions options) {
		mActivityTransitionState.setEnterActivityOptions(this, options);
		if (!stopped) {
			mActivityTransitionState.enterReady(this);
		}
	}

	ActivityOptions getActivityOptions() {
		final ActivityOptions options = mPendingOptions;
		mPendingOptions = null;
		return options;
	}

	public interface TranslucentConversionListener {
		public void onTranslucentConversionComplete(boolean drawComplete);
	}

	private Bundle transferSpringboardActivityOptions(Bundle options) {
		if (options == null && (mWindow != null && !mWindow.isActive())) {
			final ActivityOptions activityOptions = getActivityOptions();
			if (activityOptions != null &&
			    activityOptions.getAnimationType() == ActivityOptions.ANIM_SCENE_TRANSITION) {
				return activityOptions.toBundle();
			}
		}
		return options;
	}

	public void setTaskDescription(ActivityManager.TaskDescription description) {
		Task task = token != null ? token.getTask() : null;
		if (task != null && description != null)
			task.taskDescription = new ActivityManager.TaskDescription(description);
	}

	void setVoiceInteractor(com.android.internal.app.IVoiceInteractor interactor) {}

	public final IBinder getAssistToken() {
		return getActivityToken();
	}

	public static native void nativeOpenURI(String uri);
	public void reportFullyDrawn() {}

	public Uri onProvideReferrer() {
		return null;
	}

	public Uri getReferrer() {
		Intent intent = getIntent();
		if (intent != null) {
			Uri referrerUri = (Uri)intent.getParcelableExtra(Intent.EXTRA_REFERRER);
			if (referrerUri != null)
				return referrerUri;
			String referrerName = intent.getStringExtra(Intent.EXTRA_REFERRER_NAME);
			if (referrerName != null)
				return Uri.parse(referrerName);
		}
		if (mReferrer != null)
			return new Uri.Builder().scheme("android-app").authority(mReferrer).build();
		return null;
	}

	public void registerForContextMenu(View view) {
		view.setOnCreateContextMenuListener(this);
	}

	public void unregisterForContextMenu(View view) {
		view.setOnCreateContextMenuListener(null);
	}

	public void openContextMenu(View view) {
		view.showContextMenu();
	}

	public boolean isInMultiWindowMode() {
		return false;
	}

	// we never put an activity into picture-in-picture, so this is always false
	public boolean isInPictureInPictureMode() { return false; }

	private final List<Application.ActivityLifecycleCallbacks> lifecycleCallbacks = new ArrayList<>();

	public void registerActivityLifecycleCallbacks(Application.ActivityLifecycleCallbacks callback) {
		synchronized (lifecycleCallbacks) {
			lifecycleCallbacks.add(callback);
		}
	}

	public void unregisterActivityLifecycleCallbacks(Application.ActivityLifecycleCallbacks callback) {
		synchronized (lifecycleCallbacks) {
			lifecycleCallbacks.remove(callback);
		}
	}

	private Application.ActivityLifecycleCallbacks[] getLifecycleCallbacks() {
		synchronized (lifecycleCallbacks) {
			return lifecycleCallbacks.toArray(new Application.ActivityLifecycleCallbacks[0]);
		}
	}

	private Application.ActivityLifecycleCallbacks[] getApplicationLifecycleCallbacks() {
		Application application = getApplication();
		return application != null ? application.collectActivityLifecycleCallbacks() : new Application.ActivityLifecycleCallbacks[0];
	}

	private void dispatchActivityPreCreated(Bundle savedInstanceState) {
		for (Application.ActivityLifecycleCallbacks callback : getApplicationLifecycleCallbacks())
			callback.onActivityPreCreated(this, savedInstanceState);
		for (Application.ActivityLifecycleCallbacks callback : getLifecycleCallbacks())
			callback.onActivityPreCreated(this, savedInstanceState);
	}

	private void dispatchActivityCreated(Bundle savedInstanceState) {
		for (Application.ActivityLifecycleCallbacks callback : getApplicationLifecycleCallbacks())
			callback.onActivityCreated(this, savedInstanceState);
		for (Application.ActivityLifecycleCallbacks callback : getLifecycleCallbacks())
			callback.onActivityCreated(this, savedInstanceState);
	}

	private void dispatchActivityPostCreated(Bundle savedInstanceState) {
		for (Application.ActivityLifecycleCallbacks callback : getLifecycleCallbacks())
			callback.onActivityPostCreated(this, savedInstanceState);
		for (Application.ActivityLifecycleCallbacks callback : getApplicationLifecycleCallbacks())
			callback.onActivityPostCreated(this, savedInstanceState);
	}

	private void dispatchActivityPreStarted() {
		for (Application.ActivityLifecycleCallbacks callback : getApplicationLifecycleCallbacks())
			callback.onActivityPreStarted(this);
		for (Application.ActivityLifecycleCallbacks callback : getLifecycleCallbacks())
			callback.onActivityPreStarted(this);
	}

	private void dispatchActivityStarted() {
		for (Application.ActivityLifecycleCallbacks callback : getApplicationLifecycleCallbacks())
			callback.onActivityStarted(this);
		for (Application.ActivityLifecycleCallbacks callback : getLifecycleCallbacks())
			callback.onActivityStarted(this);
	}

	private void dispatchActivityPostStarted() {
		for (Application.ActivityLifecycleCallbacks callback : getLifecycleCallbacks())
			callback.onActivityPostStarted(this);
		for (Application.ActivityLifecycleCallbacks callback : getApplicationLifecycleCallbacks())
			callback.onActivityPostStarted(this);
	}

	private void dispatchActivityPreResumed() {
		for (Application.ActivityLifecycleCallbacks callback : getApplicationLifecycleCallbacks())
			callback.onActivityPreResumed(this);
		for (Application.ActivityLifecycleCallbacks callback : getLifecycleCallbacks())
			callback.onActivityPreResumed(this);
	}

	private void dispatchActivityResumed() {
		for (Application.ActivityLifecycleCallbacks callback : getApplicationLifecycleCallbacks())
			callback.onActivityResumed(this);
		for (Application.ActivityLifecycleCallbacks callback : getLifecycleCallbacks())
			callback.onActivityResumed(this);
	}

	private void dispatchActivityPostResumed() {
		for (Application.ActivityLifecycleCallbacks callback : getLifecycleCallbacks())
			callback.onActivityPostResumed(this);
		for (Application.ActivityLifecycleCallbacks callback : getApplicationLifecycleCallbacks())
			callback.onActivityPostResumed(this);
	}

	private void dispatchActivityPrePaused() {
		for (Application.ActivityLifecycleCallbacks callback : getApplicationLifecycleCallbacks())
			callback.onActivityPrePaused(this);
		Application.ActivityLifecycleCallbacks[] callbacks = getLifecycleCallbacks();
		for (int i = callbacks.length - 1; i >= 0; i--)
			callbacks[i].onActivityPrePaused(this);
	}

	private void dispatchActivityPaused() {
		Application.ActivityLifecycleCallbacks[] callbacks = getLifecycleCallbacks();
		for (int i = callbacks.length - 1; i >= 0; i--)
			callbacks[i].onActivityPaused(this);
		for (Application.ActivityLifecycleCallbacks callback : getApplicationLifecycleCallbacks())
			callback.onActivityPaused(this);
	}

	private void dispatchActivityPostPaused() {
		Application.ActivityLifecycleCallbacks[] callbacks = getLifecycleCallbacks();
		for (int i = callbacks.length - 1; i >= 0; i--)
			callbacks[i].onActivityPostPaused(this);
		for (Application.ActivityLifecycleCallbacks callback : getApplicationLifecycleCallbacks())
			callback.onActivityPostPaused(this);
	}

	private void dispatchActivityPreStopped() {
		for (Application.ActivityLifecycleCallbacks callback : getApplicationLifecycleCallbacks())
			callback.onActivityPreStopped(this);
		Application.ActivityLifecycleCallbacks[] callbacks = getLifecycleCallbacks();
		for (int i = callbacks.length - 1; i >= 0; i--)
			callbacks[i].onActivityPreStopped(this);
	}

	private void dispatchActivityStopped() {
		Application.ActivityLifecycleCallbacks[] callbacks = getLifecycleCallbacks();
		for (int i = callbacks.length - 1; i >= 0; i--)
			callbacks[i].onActivityStopped(this);
		for (Application.ActivityLifecycleCallbacks callback : getApplicationLifecycleCallbacks())
			callback.onActivityStopped(this);
	}

	private void dispatchActivityPostStopped() {
		Application.ActivityLifecycleCallbacks[] callbacks = getLifecycleCallbacks();
		for (int i = callbacks.length - 1; i >= 0; i--)
			callbacks[i].onActivityPostStopped(this);
		for (Application.ActivityLifecycleCallbacks callback : getApplicationLifecycleCallbacks())
			callback.onActivityPostStopped(this);
	}

	private void dispatchActivitySaveInstanceState(Bundle outState) {
		Application.ActivityLifecycleCallbacks[] callbacks = getLifecycleCallbacks();
		for (int i = callbacks.length - 1; i >= 0; i--)
			callbacks[i].onActivitySaveInstanceState(this, outState);
		for (Application.ActivityLifecycleCallbacks callback : getApplicationLifecycleCallbacks())
			callback.onActivitySaveInstanceState(this, outState);
	}

	private void dispatchActivityPreDestroyed() {
		for (Application.ActivityLifecycleCallbacks callback : getApplicationLifecycleCallbacks())
			callback.onActivityPreDestroyed(this);
		Application.ActivityLifecycleCallbacks[] callbacks = getLifecycleCallbacks();
		for (int i = callbacks.length - 1; i >= 0; i--)
			callbacks[i].onActivityPreDestroyed(this);
	}

	private void dispatchActivityDestroyed() {
		Application.ActivityLifecycleCallbacks[] callbacks = getLifecycleCallbacks();
		for (int i = callbacks.length - 1; i >= 0; i--)
			callbacks[i].onActivityDestroyed(this);
		for (Application.ActivityLifecycleCallbacks callback : getApplicationLifecycleCallbacks())
			callback.onActivityDestroyed(this);
	}

	private void dispatchActivityPostDestroyed() {
		Application.ActivityLifecycleCallbacks[] callbacks = getLifecycleCallbacks();
		for (int i = callbacks.length - 1; i >= 0; i--)
			callbacks[i].onActivityPostDestroyed(this);
		for (Application.ActivityLifecycleCallbacks callback : getApplicationLifecycleCallbacks())
			callback.onActivityPostDestroyed(this);
	}

	public void setDisablePreviewScreenshots(boolean disable) {}
	public View onCreateView(View parent, String name, Context context, AttributeSet attrs) {
		return mFragments.onCreateView(parent, name, context, attrs);
	}

	public boolean onSearchRequested() {
		return false;
	}

	public View getCurrentFocus() {
		return mWindow != null ? mWindow.getCurrentFocus() : null;
	}

	public int getChangingConfigurations() {
		return 0;
	}

	public int getTaskId() {
		return ActivityClient.getTaskForActivity(token, false);
	}

	public boolean moveTaskToBack(boolean nonRoot) {
		return ActivityClient.moveActivityTaskToBack(token, nonRoot);
	}

	public void finishActivity(int requestCode) {
		if (mParent == null)
			ActivityClient.finishSubActivity(token, mEmbeddedID, requestCode);
		else
			mParent.finishActivityFromChild(this, requestCode);
	}

	public void finishAfterTransition() {
		if (!mActivityTransitionState.startExitBackTransition(this)) {
			finish();
		}
	}

	public boolean dispatchTouchEvent(MotionEvent event) {
		if (event.getAction() == MotionEvent.ACTION_DOWN)
			onUserInteraction();
		if (getWindow().superDispatchTouchEvent(event))
			return true;
		return onTouchEvent(event);
	}

	public boolean dispatchGenericMotionEvent(MotionEvent ev) {
		onUserInteraction();
		if (getWindow().superDispatchGenericMotionEvent(ev))
			return true;
		return onGenericMotionEvent(ev);
	}

	public boolean onKeyLongPress(int keyCode, KeyEvent event) {
		return false;
	}

	public void requestPermissions(final String[] permissions, final int requestCode) {
		final int[] results = checkPermissions(permissions);
		new Handler(Looper.getMainLooper()).post(new Runnable() {
			@Override
			public void run() {
				onRequestPermissionsResult(requestCode, permissions, results);
			}
		});
	}

	private void requestPermissionsFromFragment(final Fragment fragment, final String[] permissions, final int requestCode) {
		final int[] results = checkPermissions(permissions);
		new Handler(Looper.getMainLooper()).post(new Runnable() {
			@Override
			public void run() {
				if (mFragments.findFragmentByWho(fragment.mWho) == fragment)
					fragment.onRequestPermissionsResult(requestCode, permissions, results);
			}
		});
	}

	private int[] checkPermissions(String[] permissions) {
		int[] results = new int[permissions.length];
		for (int i = 0; i < permissions.length; i++)
			results[i] = checkSelfPermission(permissions[i]);
		return results;
	}

	public boolean shouldShowRequestPermissionRationale(String permission) {
		return getPackageManager().shouldShowRequestPermissionRationale(permission);
	}

	public ComponentName getCallingActivity() {
		return ActivityClient.getCallingActivity(token);
	}

	public void setEnterSharedElementCallback(SharedElementCallback callback) {
		if (callback == null) {
			callback = SharedElementCallback.NULL_CALLBACK;
		}
		mEnterTransitionListener = callback;
	}

	public void setExitSharedElementCallback(SharedElementCallback callback) {
		if (callback == null) {
			callback = SharedElementCallback.NULL_CALLBACK;
		}
		mExitTransitionListener = callback;
	}

	public void dump(java.lang.String a0, java.io.FileDescriptor a1, java.io.PrintWriter a2, java.lang.String[] a3) {}
	public void enterPictureInPictureMode() {}
	public boolean enterPictureInPictureMode(PictureInPictureParams params) { return false; }
	public void setPictureInPictureParams(PictureInPictureParams params) {}
	public void onPictureInPictureUiStateChanged(PictureInPictureUiState state) {}
	public boolean onPictureInPictureRequested() { return false; }
	public DragAndDropPermissions requestDragAndDropPermissions(DragEvent event) { return null; }
	public void finishAndRemoveTask() {
		finish(FINISH_TASK_WITH_ROOT_ACTIVITY);
	}
	public android.media.session.MediaController getMediaController() { return mediaController; }
	public boolean isLaunchedFromBubble() { return false; }
	public boolean navigateUpTo(Intent upIntent) {
		if (mParent == null) {
			ComponentName destInfo = upIntent.getComponent();
			if (destInfo == null) {
				destInfo = upIntent.resolveActivity(getPackageManager());
				if (destInfo == null) {
					return false;
				}
				upIntent = new Intent(upIntent);
				upIntent.setComponent(destInfo);
			}
			int resultCode;
			Intent resultData;
			synchronized (this) {
				resultCode = mResultCode;
				resultData = mResultData;
			}
			if (resultData != null) {
				resultData.prepareToLeaveProcess(this);
			}
			upIntent.prepareToLeaveProcess(this);
			return ActivityClient.navigateUpTo(token, upIntent, resultCode, resultData);
		} else {
			return mParent.navigateUpToFromChild(this, upIntent);
		}
	}

	public boolean navigateUpToFromChild(Activity child, Intent upIntent) {
		return navigateUpTo(upIntent);
	}
	public void onAttachedToWindow() {}

	public void onDetachedFromWindow() {}
	public boolean onContextItemSelected(android.view.MenuItem a0) { return false; }
	public void onCreateContextMenu(android.view.ContextMenu a0, android.view.View a1, android.view.ContextMenu.ContextMenuInfo a2) {}
	public android.view.View onCreateView(java.lang.String a0, android.content.Context a1, android.util.AttributeSet a2) { return null; }
	public boolean onGenericMotionEvent(android.view.MotionEvent a0) { return false; }

	public void onMultiWindowModeChanged(boolean a0) {}
	public void onMultiWindowModeChanged(boolean isInMultiWindowMode, Configuration newConfig) {
		onMultiWindowModeChanged(isInMultiWindowMode);
	}
	public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
		onPictureInPictureModeChanged(isInPictureInPictureMode);
	}
	@Deprecated
	public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode) {}
	public void onRequestPermissionsResult(int a0, java.lang.String[] a1, int[] a2) {}
	public void onUserInteraction() {}
	protected void onUserLeaveHint() {}
	public void onVisibleBehindCanceled() {}

	public boolean requestVisibleBehind(boolean a0) { return false; }
	public void setLocusContext(android.content.LocusId a0, android.os.Bundle a1) {}
	public void setMediaController(android.media.session.MediaController controller) { mediaController = controller; }
	private android.media.session.MediaController mediaController;
	public void setShouldDockBigOverlays(boolean a0) {}
	public void setShowWhenLocked(boolean a0) {}
	public void setTurnScreenOn(boolean a0) {}
	public void setVrModeEnabled(boolean a0, android.content.ComponentName a1) {}
	public boolean shouldUpRecreateTask(Intent targetIntent) {
		try {
			PackageManager pm = getPackageManager();
			ComponentName cn = targetIntent.getComponent();
			if (cn == null) {
				cn = targetIntent.resolveActivity(pm);
			}
			ActivityInfo info = pm.getActivityInfo(cn, 0);
			if (info.taskAffinity == null) {
				return false;
			}
			return ActivityClient.shouldUpRecreateTask(token, info.taskAffinity);
		} catch (PackageManager.NameNotFoundException e) {
			return false;
		}
	}

	public void onActionModeStarted(ActionMode mode) {}

	public void onActionModeFinished(ActionMode mode) {}

	private SearchEvent mSearchEvent;

	public boolean onSearchRequested(SearchEvent searchEvent) {
		mSearchEvent = searchEvent;
		boolean result = onSearchRequested();
		mSearchEvent = null;
		return result;
	}

	public final SearchEvent getSearchEvent() {
		return mSearchEvent;
	}

	public static final int RESULT_FIRST_USER   = 1;

	public final boolean isResumed() {
		return mResumed;
	}

	final void attach(Context context, Application application, ActivityRecord record, IBinder appToken, Intent intent, ActivityInfo info, CharSequence title, Activity parent, Window preservedWindow) {
		attachBaseContext(context);
		mFragments.attachHost(null);
		mWindow = new PhoneWindow(this, preservedWindow, null);
		mWindow.setCallback(this);
		mWindow.setOnWindowDismissedCallback(this);
		mWindow.getLayoutInflater().setPrivateFactory(this);
		if (info.softInputMode != WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED)
			mWindow.setSoftInputMode(info.softInputMode);
		if (info.uiOptions != 0)
			mWindow.setUiOptions(info.uiOptions);
		token = record;
		mToken = appToken;
		this.intent = intent;
		mActivityInfo = info;
		this.title = title;
		mParent = parent;
		mWindow.setWindowManager((WindowManager)context.getSystemService(Context.WINDOW_SERVICE), mToken, intent.getComponent().flattenToString(), (info.flags & ActivityInfo.FLAG_HARDWARE_ACCELERATED) != 0);
		if (mParent != null)
			mWindow.setContainer(mParent.getWindow());
		mWindowManager = mWindow.getWindowManager();
		mWindow.setColorMode(info.colorMode);
		mWindow.setPreferMinimalPostProcessing((info.flags & ActivityInfo.FLAG_PREFER_MINIMAL_POST_PROCESSING) != 0);
	}

	public final Activity getParent() {
		return mParent;
	}

	public final boolean isChild() {
		return mParent != null;
	}

	public WindowManager getWindowManager() {
		return mWindowManager;
	}

	public final IBinder getActivityToken() {
		return mParent != null ? mParent.getActivityToken() : mToken;
	}

	public final IBinder getShareableActivityToken() {
		return getActivityToken();
	}

	@Export
	void performStart() {
		mFragments.noteStateNotSaved();
		if (stopped) {
			if (mParent == null)
				WindowManagerGlobal.getInstance().setStoppedState(getActivityToken(), false);
			stopped = false;
			requeryManagedCursors();
			instrumentation().callActivityOnRestart(this);
		}
		dispatchActivityPreStarted();
		mActivityTransitionState.setEnterActivityOptions(this, getActivityOptions());
		mFragments.execPendingActions();
		setVisibleState(true);
		instrumentation().callActivityOnStart(this);
		mFragments.dispatchStart();
		mFragments.reportLoaderStart();
		mActivityTransitionState.enterReady(this);
		dispatchActivityPostStarted();
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	static final class NonConfigurationInstances {
		Object activity;
		HashMap<String, Object> children;
		FragmentManagerNonConfig fragments;
		ArrayMap<String, LoaderManager> loaders;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	NonConfigurationInstances retainNonConfigurationInstances() {
		Object activity = onRetainNonConfigurationInstance();
		HashMap<String, Object> children = onRetainNonConfigurationChildInstances();
		FragmentManagerNonConfig fragments = mFragments.retainNestedNonConfig();
		// The loaders are stopped already. Only a started loader can be retained.
		mFragments.doLoaderStart();
		mFragments.doLoaderStop(true);
		ArrayMap<String, LoaderManager> loaders = mFragments.retainLoaderNonConfig();
		if (activity == null && children == null && fragments == null && loaders == null)
			return null;
		NonConfigurationInstances nci = new NonConfigurationInstances();
		nci.activity = activity;
		nci.children = children;
		nci.fragments = fragments;
		nci.loaders = loaders;
		return nci;
	}

	HashMap<String, Object> getLastNonConfigurationChildInstances() {
		return mLastNonConfigurationInstances != null ? mLastNonConfigurationInstances.children : null;
	}

	HashMap<String, Object> onRetainNonConfigurationChildInstances() {
		return null;
	}

	@Override
	public void onWindowDismissed(boolean finishTask, boolean suppressWindowTransition) {
		finish(finishTask ? FINISH_TASK_WITH_ACTIVITY : DONT_FINISH_TASK_WITH_ACTIVITY);
	}

	public final void setSplashScreenView(android.window.SplashScreenView view) {}

	public void setTitleColor(int textColor) {
		titleColor = textColor;
		onTitleChanged(title, textColor);
	}

	public ActionBar getActionBar() {
		initWindowDecorActionBar();
		return mActionBar;
	}
	public final void setDefaultKeyMode(int mode) {
		mDefaultKeyMode = mode;
		switch (mode) {
		case DEFAULT_KEYS_DISABLE:
		case DEFAULT_KEYS_SHORTCUT:
			mDefaultKeySsb = null;
			break;
		case DEFAULT_KEYS_DIALER:
		case DEFAULT_KEYS_SEARCH_LOCAL:
		case DEFAULT_KEYS_SEARCH_GLOBAL:
			mDefaultKeySsb = new SpannableStringBuilder();
			Selection.setSelection(mDefaultKeySsb,0);
			break;
		default:
			throw new IllegalArgumentException();
		}
	}
	public boolean onKeyDown(int keyCode, KeyEvent event)  {
		if (keyCode == KeyEvent.KEYCODE_BACK) {
			if (getApplicationInfo().targetSdkVersion
					>= Build.VERSION_CODES.ECLAIR) {
				event.startTracking();
			} else {
				onBackPressed();
			}
			return true;
		}
		if (mDefaultKeyMode == DEFAULT_KEYS_DISABLE) {
			return false;
		} else if (mDefaultKeyMode == DEFAULT_KEYS_SHORTCUT) {
			Window w = getWindow();
			if (w.hasFeature(Window.FEATURE_OPTIONS_PANEL) &&
					w.performPanelShortcut(Window.FEATURE_OPTIONS_PANEL, keyCode, event,
							Menu.FLAG_ALWAYS_PERFORM_CLOSE)) {
				return true;
			}
			return false;
		} else if (keyCode == KeyEvent.KEYCODE_TAB) {
			return false;
		} else {
			boolean clearSpannable = false;
			boolean handled;
			if ((event.getRepeatCount() != 0) || event.isSystem()) {
				clearSpannable = true;
				handled = false;
			} else {
				handled = TextKeyListener.getInstance().onKeyDown(
						null, mDefaultKeySsb, keyCode, event);
				if (handled && mDefaultKeySsb.length() > 0) {
					final String str = mDefaultKeySsb.toString();
					clearSpannable = true;
					switch (mDefaultKeyMode) {
					case DEFAULT_KEYS_DIALER:
						Intent intent = new Intent(Intent.ACTION_DIAL,  Uri.parse("tel:" + str));
						intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
						startActivity(intent);
						break;
					case DEFAULT_KEYS_SEARCH_LOCAL:
						startSearch(str, false, null, false);
						break;
					case DEFAULT_KEYS_SEARCH_GLOBAL:
						startSearch(str, false, null, true);
						break;
					}
				}
			}
			if (clearSpannable) {
				mDefaultKeySsb.clear();
				mDefaultKeySsb.clearSpans();
				Selection.setSelection(mDefaultKeySsb,0);
			}
			return handled;
		}
	}
	public boolean onKeyUp(int keyCode, KeyEvent event) {
		if (getApplicationInfo().targetSdkVersion
				>= Build.VERSION_CODES.ECLAIR) {
			if (keyCode == KeyEvent.KEYCODE_BACK && event.isTracking()
					&& !event.isCanceled()) {
				onBackPressed();
				return true;
			}
		}
		return false;
	}
	public boolean onKeyMultiple(int keyCode, int repeatCount, KeyEvent event) {
		return false;
	}

	public boolean onTouchEvent(MotionEvent event) {
		if (mWindow.shouldCloseOnTouch(this, event)) {
			finish();
			return true;
		}
		return false;
	}
	public void onWindowAttributesChanged(WindowManager.LayoutParams params) {
		if (mParent == null) {
			View decor = mDecor;
			if (decor != null && decor.getParent() != null) {
				getWindowManager().updateViewLayout(decor, params);
			}
		}
	}
	public boolean dispatchKeyShortcutEvent(KeyEvent event) {
		onUserInteraction();
		if (getWindow().superDispatchKeyShortcutEvent(event)) {
			return true;
		}
		return onKeyShortcut(event.getKeyCode(), event);
	}
	public boolean dispatchTrackballEvent(MotionEvent ev) {
		onUserInteraction();
		if (getWindow().superDispatchTrackballEvent(ev)) {
			return true;
		}
		return onTrackballEvent(ev);
	}
	public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent event) {
		event.setClassName(getClass().getName());
		event.setPackageName(getPackageName());
		LayoutParams params = getWindow().getAttributes();
		boolean isFullScreen = (params.width == LayoutParams.MATCH_PARENT) &&
			(params.height == LayoutParams.MATCH_PARENT);
		event.setFullScreen(isFullScreen);
		CharSequence title = getTitle();
		if (!TextUtils.isEmpty(title)) {
		   event.getText().add(title);
		}
		return true;
	}
	public boolean onCreatePanelMenu(int featureId, Menu menu) {
		if (featureId == Window.FEATURE_OPTIONS_PANEL) {
			boolean show = onCreateOptionsMenu(menu);
			show |= mFragments.dispatchCreateOptionsMenu(menu, getMenuInflater());
			return show;
		}
		return false;
	}
	public boolean onPreparePanel(int featureId, View view, Menu menu) {
		if (featureId == Window.FEATURE_OPTIONS_PANEL) {
			boolean goforit = onPrepareOptionsMenu(menu);
			goforit |= mFragments.dispatchPrepareOptionsMenu(menu);
			return goforit;
		}
		return true;
	}
	@Override
	public boolean onMenuOpened(int featureId, Menu menu) {
		if (featureId == Window.FEATURE_ACTION_BAR) {
			initWindowDecorActionBar();
			if (mActionBar != null) {
				mActionBar.dispatchMenuVisibilityChanged(true);
			} else {
				Log.e(TAG, "Tried to open action bar menu with no action bar");
			}
		}
		return true;
	}
	public boolean onMenuItemSelected(int featureId, MenuItem item) {
		CharSequence titleCondensed = item.getTitleCondensed();
		switch (featureId) {
			case Window.FEATURE_OPTIONS_PANEL:
				if(titleCondensed != null) {
					EventLog.writeEvent(50000, 0, titleCondensed.toString());
				}
				if (onOptionsItemSelected(item)) {
					return true;
				}
				if (mFragments.dispatchOptionsItemSelected(item)) {
					return true;
				}
				if (item.getItemId() == android.R.id.home && mActionBar != null &&
						(mActionBar.getDisplayOptions() & ActionBar.DISPLAY_HOME_AS_UP) != 0) {
					if (mParent == null) {
						return onNavigateUp();
					} else {
						return mParent.onNavigateUpFromChild(this);
					}
				}
				return false;
			case Window.FEATURE_CONTEXT_MENU:
				if(titleCondensed != null) {
					EventLog.writeEvent(50000, 1, titleCondensed.toString());
				}
				if (onContextItemSelected(item)) {
					return true;
				}
				return mFragments.dispatchContextItemSelected(item);
			default:
				return false;
		}
	}
	public void onPanelClosed(int featureId, Menu menu) {
		switch (featureId) {
			case Window.FEATURE_OPTIONS_PANEL:
				mFragments.dispatchOptionsMenuClosed(menu);
				onOptionsMenuClosed(menu);
				break;
			case Window.FEATURE_CONTEXT_MENU:
				onContextMenuClosed(menu);
				break;
			case Window.FEATURE_ACTION_BAR:
				initWindowDecorActionBar();
				mActionBar.dispatchMenuVisibilityChanged(false);
				break;
		}
	}
	public void invalidateOptionsMenu() {
		if (mWindow.hasFeature(Window.FEATURE_OPTIONS_PANEL) &&
				(mActionBar == null || !mActionBar.invalidateOptionsMenu())) {
			mWindow.invalidatePanelMenu(Window.FEATURE_OPTIONS_PANEL);
		}
	}
	public void openOptionsMenu() {
		if (mWindow.hasFeature(Window.FEATURE_OPTIONS_PANEL) &&
				(mActionBar == null || !mActionBar.openOptionsMenu())) {
			mWindow.openPanel(Window.FEATURE_OPTIONS_PANEL, null);
		}
	}
	public void closeOptionsMenu() {
		if (mWindow.hasFeature(Window.FEATURE_OPTIONS_PANEL) &&
				(mActionBar == null || !mActionBar.closeOptionsMenu())) {
			mWindow.closePanel(Window.FEATURE_OPTIONS_PANEL);
		}
	}
	public void closeContextMenu() {
		if (mWindow.hasFeature(Window.FEATURE_CONTEXT_MENU)) {
			mWindow.closePanel(Window.FEATURE_CONTEXT_MENU);
		}
	}
	public MenuInflater getMenuInflater() {
		if (mMenuInflater == null) {
			initWindowDecorActionBar();
			if (mActionBar != null) {
				mMenuInflater = new MenuInflater(mActionBar.getThemedContext(), this);
			} else {
				mMenuInflater = new MenuInflater(this);
			}
		}
		return mMenuInflater;
	}
	private void cancelInputsAndStartExitTransition(Bundle options) {
		final View decor = mWindow != null ? mWindow.peekDecorView() : null;
		if (decor != null) {
			decor.cancelPendingInputEvents();
		}
		if (options != null) {
			mActivityTransitionState.startExitOutTransition(this, options);
		}
	}
	protected void onTitleChanged(CharSequence title, int color) {
		if (titleReady) {
			final Window win = getWindow();
			if (win != null) {
				win.setTitle(title);
				if (color != 0) {
					win.setTitleColor(color);
				}
			}
			if (mActionBar != null) {
				mActionBar.setWindowTitle(title);
			}
		}
	}
	public final void setProgressBarIndeterminateVisibility(boolean visible) {
		getWindow().setFeatureInt(Window.FEATURE_INDETERMINATE_PROGRESS,
				visible ? Window.PROGRESS_VISIBILITY_ON : Window.PROGRESS_VISIBILITY_OFF);
	}
	@Override
	public ActionMode onWindowStartingActionMode(ActionMode.Callback callback) {
		if (mActionModeTypeStarting == ActionMode.TYPE_PRIMARY) {
			initWindowDecorActionBar();
			if (mActionBar != null) {
				return mActionBar.startActionMode(callback);
			}
		}
		return null;
	}
	@Override
	public ActionMode onWindowStartingActionMode(ActionMode.Callback callback, int type) {
		try {
			mActionModeTypeStarting = type;
			return onWindowStartingActionMode(callback);
		} finally {
			mActionModeTypeStarting = ActionMode.TYPE_PRIMARY;
		}
	}

	private int mDefaultKeyMode = DEFAULT_KEYS_DISABLE;
	public final <T extends View> T requireViewById(int id) {
		T view = findViewById(id);
		if (view == null) {
			throw new IllegalArgumentException("ID does not reference a View inside this Activity");
		}
		return view;
	}
	public void setActionBar(Toolbar toolbar) {
		final ActionBar ab = getActionBar();
		if (ab instanceof WindowDecorActionBar) {
			throw new IllegalStateException("This Activity already has an action bar supplied " +
					"by the window decor. Do not request Window.FEATURE_ACTION_BAR and set " +
					"android:windowActionBar to false in your theme to use a Toolbar instead.");
		}
		mMenuInflater = null;
		if (ab != null) {
			ab.onDestroy();
		}
		if (toolbar != null) {
			final ToolbarActionBar tbab = new ToolbarActionBar(toolbar, getTitle(), this);
			mActionBar = tbab;
			mWindow.setCallback(tbab.getWrappedWindowCallback());
		} else {
			mActionBar = null;
			mWindow.setCallback(this);
		}
		invalidateOptionsMenu();
	}
	private void initWindowDecorActionBar() {
		Window window = getWindow();
		window.getDecorView();
		if (isChild() || !window.hasFeature(Window.FEATURE_ACTION_BAR) || mActionBar != null) {
			return;
		}
		mActionBar = new WindowDecorActionBar(this);
		mActionBar.setDefaultDisplayHomeAsUpEnabled(mEnableDefaultActionBarUp);
		mWindow.setDefaultIcon(mActivityInfo.getIconResource());
		mWindow.setDefaultLogo(mActivityInfo.getLogoResource());
	}
	public void setFinishOnTouchOutside(boolean finish) {
		mWindow.setCloseOnTouchOutside(finish);
	}
	static public final int DEFAULT_KEYS_DISABLE = 0;
	static public final int DEFAULT_KEYS_DIALER = 1;
	static public final int DEFAULT_KEYS_SHORTCUT = 2;
	static public final int DEFAULT_KEYS_SEARCH_LOCAL = 3;
	static public final int DEFAULT_KEYS_SEARCH_GLOBAL = 4;
	public boolean onKeyShortcut(int keyCode, KeyEvent event) {
		ActionBar actionBar = getActionBar();
		return (actionBar != null && actionBar.onKeyShortcut(keyCode, event));
	}
	public boolean onTrackballEvent(MotionEvent event) {
		return false;
	}
	public boolean hasWindowFocus() {
		Window w = getWindow();
		if (w != null) {
			View d = w.getDecorView();
			if (d != null) {
				return d.hasWindowFocus();
			}
		}
		return false;
	}
	public boolean dispatchKeyEvent(KeyEvent event) {
		onUserInteraction();
		final int keyCode = event.getKeyCode();
		if (keyCode == KeyEvent.KEYCODE_MENU &&
				mActionBar != null && mActionBar.onMenuKeyEvent(event)) {
			return true;
		}
		Window win = getWindow();
		if (win.superDispatchKeyEvent(event)) {
			return true;
		}
		View decor = mDecor;
		if (decor == null) decor = win.getDecorView();
		return event.dispatch(this, decor != null
				? decor.getKeyDispatcherState() : null, this);
	}
	public boolean onNavigateUp() {
		Intent upIntent = getParentActivityIntent();
		if (upIntent != null) {
			if (mActivityInfo.taskAffinity == null) {
				finish();
			} else if (shouldUpRecreateTask(upIntent)) {
				TaskStackBuilder b = TaskStackBuilder.create(this);
				onCreateNavigateUpTaskStack(b);
				onPrepareNavigateUpTaskStack(b);
				b.startActivities();
				if (mResultCode != RESULT_CANCELED || mResultData != null) {
					Log.i(TAG, "onNavigateUp only finishing topmost activity to return a result");
					finish();
				} else {
					finishAffinity();
				}
			} else {
				navigateUpTo(upIntent);
			}
			return true;
		}
		return false;
	}
	public boolean onNavigateUpFromChild(Activity child) {
		return onNavigateUp();
	}
	public void startSearch(String initialQuery, boolean selectInitialQuery,
Bundle appSearchData, boolean globalSearch) {
		((SearchManager)getSystemService(Context.SEARCH_SERVICE)).startSearch(initialQuery, selectInitialQuery, getComponentName(),
				appSearchData, globalSearch);
	}
	public void triggerSearch(String query, Bundle appSearchData) {
		((SearchManager)getSystemService(Context.SEARCH_SERVICE)).triggerSearch(query, getComponentName(), appSearchData);
	}
	public void takeKeyEvents(boolean get) {
		getWindow().takeKeyEvents(get);
	}
	public final void setFeatureDrawableResource(int featureId, int resId) {
		getWindow().setFeatureDrawableResource(featureId, resId);
	}
	public final void setFeatureDrawableUri(int featureId, Uri uri) {
		getWindow().setFeatureDrawableUri(featureId, uri);
	}
	public final void setFeatureDrawable(int featureId, Drawable drawable) {
		getWindow().setFeatureDrawable(featureId, drawable);
	}
	public final void setFeatureDrawableAlpha(int featureId, int alpha) {
		getWindow().setFeatureDrawableAlpha(featureId, alpha);
	}
	public void setVisible(boolean visible) {
		if (mVisibleFromClient != visible) {
			mVisibleFromClient = visible;
			if (mVisibleFromServer) {
				if (visible) makeVisible();
				else mDecor.setVisibility(View.INVISIBLE);
			}
		}
	}
	void makeVisible() {
		if (!mWindowAdded) {
			ViewManager wm = getWindowManager();
			wm.addView(mDecor, getWindow().getAttributes());
			mWindowAdded = true;
		}
		mDecor.setVisibility(View.VISIBLE);
	}
	public final void setProgressBarVisibility(boolean visible) {
		getWindow().setFeatureInt(Window.FEATURE_PROGRESS, visible ? Window.PROGRESS_VISIBILITY_ON :
			Window.PROGRESS_VISIBILITY_OFF);
	}
	public final void setProgressBarIndeterminate(boolean indeterminate) {
		getWindow().setFeatureInt(Window.FEATURE_PROGRESS,
				indeterminate ? Window.PROGRESS_INDETERMINATE_ON
						: Window.PROGRESS_INDETERMINATE_OFF);
	}
	public final void setProgress(int progress) {
		getWindow().setFeatureInt(Window.FEATURE_PROGRESS, progress + Window.PROGRESS_START);
	}
	public final void setSecondaryProgress(int secondaryProgress) {
		getWindow().setFeatureInt(Window.FEATURE_PROGRESS,
				secondaryProgress + Window.PROGRESS_SECONDARY_START);
	}
	public final void setVolumeControlStream(int streamType) {
		getWindow().setVolumeControlStream(streamType);
	}
	public final int getVolumeControlStream() {
		return getWindow().getVolumeControlStream();
	}
	public ActionMode startActionMode(ActionMode.Callback callback) {
		return mWindow.getDecorView().startActionMode(callback);
	}
	public ActionMode startActionMode(ActionMode.Callback callback, int type) {
		return mWindow.getDecorView().startActionMode(callback, type);
	}

	@Export
	public void onBackPressed() {
		if (mActionBar != null && mActionBar.collapseActionView())
			return;
		FragmentManager fragmentManager = mFragments.getFragmentManager();
		if (!fragmentManager.isStateSaved() && fragmentManager.popBackStackImmediate())
			return;
		if (!isTaskRoot()) {
			finishAfterTransition();
			return;
		}
		ActivityClient.onBackPressedOnTaskRoot(token);
	}

	void finishFromChild(Activity child) {
		finish();
	}

	private static final class ManagedCursor {
		ManagedCursor(Cursor cursor) {
			mCursor = cursor;
			mReleased = false;
			mUpdated = false;
		}
		private final Cursor mCursor;
		private boolean mReleased;
		private boolean mUpdated;
	}

	private final ArrayList<ManagedCursor> mManagedCursors = new ArrayList<>();

	public final Cursor managedQuery(Uri uri, String[] projection, String selection,
			String sortOrder) {
		Cursor c = getContentResolver().query(uri, projection, selection, null, sortOrder);
		if (c != null) {
			startManagingCursor(c);
		}
		return c;
	}

	public final Cursor managedQuery(Uri uri, String[] projection, String selection,
			String[] selectionArgs, String sortOrder) {
		Cursor c = getContentResolver().query(uri, projection, selection, selectionArgs, sortOrder);
		if (c != null) {
			startManagingCursor(c);
		}
		return c;
	}

	public void startManagingCursor(Cursor c) {
		synchronized (mManagedCursors) {
			mManagedCursors.add(new ManagedCursor(c));
		}
	}

	public void stopManagingCursor(Cursor c) {
		synchronized (mManagedCursors) {
			final int N = mManagedCursors.size();
			for (int i=0; i<N; i++) {
				ManagedCursor mc = mManagedCursors.get(i);
				if (mc.mCursor == c) {
					mManagedCursors.remove(i);
					break;
				}
			}
		}
	}

	private void releaseManagedCursors() {
		synchronized (mManagedCursors) {
			for (ManagedCursor mc : mManagedCursors) {
				if (!mc.mReleased) {
					mc.mCursor.deactivate();
					mc.mReleased = true;
				}
			}
		}
	}

	private void requeryManagedCursors() {
		synchronized (mManagedCursors) {
			for (ManagedCursor mc : mManagedCursors) {
				if (mc.mReleased || mc.mUpdated) {
					if (!mc.mCursor.requery() && getApplicationInfo().targetSdkVersion >= Build.VERSION_CODES.ICE_CREAM_SANDWICH)
						throw new IllegalStateException("trying to requery an already closed cursor  " + mc.mCursor);
					mc.mReleased = false;
					mc.mUpdated = false;
				}
			}
		}
	}

	private void closeManagedCursorsAndDialogs() {
		if (mManagedDialogs != null) {
			for (int i = 0; i < mManagedDialogs.size(); i++) {
				ManagedDialog md = mManagedDialogs.valueAt(i);
				if (md.mDialog.isShowing())
					md.mDialog.dismiss();
			}
			mManagedDialogs = null;
		}
		synchronized (mManagedCursors) {
			for (ManagedCursor mc : mManagedCursors)
				if (mc != null)
					mc.mCursor.close();
			mManagedCursors.clear();
		}
	}

	public void startIntentSenderForResult(IntentSender intent, int requestCode, Intent fillInIntent, int flagsMask, int flagsValues, int extraFlags) throws IntentSender.SendIntentException {
		startIntentSenderForResult(intent, requestCode, fillInIntent, flagsMask, flagsValues, extraFlags, null);
	}

	public void startIntentSenderForResult(IntentSender intent, int requestCode,
			Intent fillInIntent, int flagsMask, int flagsValues, int extraFlags,
			Bundle options) throws IntentSender.SendIntentException {
		if (mParent == null) {
			startIntentSenderForResultInner(intent, mEmbeddedID, requestCode, fillInIntent,
					flagsMask, flagsValues, options);
		} else if (options != null) {
			mParent.startIntentSenderFromChild(this, intent, requestCode,
					fillInIntent, flagsMask, flagsValues, extraFlags, options);
		} else {
			mParent.startIntentSenderFromChild(this, intent, requestCode,
					fillInIntent, flagsMask, flagsValues, extraFlags);
		}
	}

	private void startIntentSenderFromFragment(Fragment fragment, IntentSender intent, int requestCode, Intent fillInIntent, int flagsMask, int flagsValues, Bundle options) throws IntentSender.SendIntentException {
		startIntentSenderForResultInner(intent, fragment.mWho, requestCode, fillInIntent, flagsMask, flagsValues, options);
	}

	private void startIntentSenderForResultInner(IntentSender intent, String who, int requestCode, Intent fillInIntent, int flagsMask, int flagsValues, Bundle options) throws IntentSender.SendIntentException {
		if (intent == null || !(intent.getTarget() instanceof PendingIntent.Target))
			throw new IntentSender.SendIntentException();
		try {
			((PendingIntent.Target)intent.getTarget()).pendingIntent.sendFrom(this, who, requestCode, fillInIntent, flagsMask, flagsValues, options);
		} catch (PendingIntent.CanceledException e) {
			throw new IntentSender.SendIntentException(e);
		}
		if (requestCode >= 0)
			mStartedActivity = true;
	}

	@Override
	public void startIntentSender(IntentSender intent, Intent fillInIntent, int flagsMask, int flagsValues, int extraFlags) throws IntentSender.SendIntentException {
		startIntentSender(intent, fillInIntent, flagsMask, flagsValues, extraFlags, null);
	}

	@Override
	public void startIntentSender(IntentSender intent, Intent fillInIntent, int flagsMask, int flagsValues, int extraFlags, Bundle options) throws IntentSender.SendIntentException {
		if (options != null)
			startIntentSenderForResult(intent, -1, fillInIntent, flagsMask, flagsValues, extraFlags, options);
		else
			startIntentSenderForResult(intent, -1, fillInIntent, flagsMask, flagsValues, extraFlags);
	}

	public void startIntentSenderFromChild(Activity child, IntentSender intent,
			int requestCode, Intent fillInIntent, int flagsMask, int flagsValues,
			int extraFlags)
			throws IntentSender.SendIntentException {
		startIntentSenderFromChild(child, intent, requestCode, fillInIntent,
				flagsMask, flagsValues, extraFlags, null);
	}

	public void startIntentSenderFromChild(Activity child, IntentSender intent,
			int requestCode, Intent fillInIntent, int flagsMask, int flagsValues,
			int extraFlags, Bundle options)
			throws IntentSender.SendIntentException {
		startIntentSenderForResultInner(intent, child.mEmbeddedID, requestCode, fillInIntent,
				flagsMask, flagsValues, options);
	}

	/** False when the intent goes to this activity, which is at the top and takes a new intent. */
	private boolean needsStart(Intent intent) {
		String target = resolveActivityClass(intent);
		if (target == null || token == null || !token.className.equals(target) || token.task == null || token.task.getTopNonFinishingActivity() != token)
			return true;
		return (intent.getFlags() & Intent.FLAG_ACTIVITY_SINGLE_TOP) == 0 && token.launchMode == ActivityInfo.LAUNCH_MULTIPLE;
	}

	public boolean startActivityIfNeeded(Intent intent, int requestCode) {
		return startActivityIfNeeded(intent, requestCode, null);
	}

	public boolean startActivityIfNeeded(Intent intent, int requestCode, Bundle options) {
		if (mParent != null)
			throw new UnsupportedOperationException("startActivityIfNeeded can only be called from a top-level activity");
		if (!needsStart(intent))
			return false;
		startActivityForResult(intent, requestCode, options);
		return true;
	}

	public boolean startNextMatchingActivity(Intent intent) {
		return startNextMatchingActivity(intent, null);
	}

	public boolean startNextMatchingActivity(Intent intent, Bundle options) {
		if (mParent != null)
			throw new UnsupportedOperationException("startNextMatchingActivity can only be called from a top-level activity");
		if (intent != null && intent.hasFileDescriptors())
			throw new IllegalArgumentException("File descriptors passed in Intent");
		Intent query = new Intent(intent);
		query.setComponent(null);
		ComponentName next = null;
		boolean found = false;
		for (ResolveInfo info : getPackageManager().queryIntentActivities(query, PackageManager.MATCH_DEFAULT_ONLY)) {
			if (found) {
				next = new ComponentName(info.activityInfo.packageName, info.activityInfo.name);
				break;
			}
			found = info.activityInfo.name.equals(getClass().getName()) && info.activityInfo.packageName.equals(getPackageName());
		}
		if (next == null)
			return false;
		query.setComponent(next);
		query.setFlags(query.getFlags() & ~(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_MULTIPLE_TASK | Intent.FLAG_ACTIVITY_NEW_TASK));
		query.addFlags(Intent.FLAG_ACTIVITY_FORWARD_RESULT);
		startActivityForResult(query, -1, options);
		return true;
	}

	@Deprecated
	public void startActivityFromChild(Activity child, Intent intent, int requestCode) {
		startActivityFromChild(child, intent, requestCode, null);
	}

	@Deprecated
	public void startActivityFromChild(Activity child, Intent intent, int requestCode, Bundle options) {
		startActivityForResult(child.mEmbeddedID, intent, requestCode, options);
	}

	@Deprecated
	public void finishActivityFromChild(Activity child, int requestCode) {
		ActivityClient.finishSubActivity(token, child.mEmbeddedID, requestCode);
	}

	/** Null when this activity is finished. */
	public PendingIntent createPendingResult(int requestCode, Intent data, int flags) {
		Activity owner = mParent != null ? mParent : this;
		if (owner.finishing || owner.destroyed)
			return null;
		return PendingIntent.getActivityResult(owner, mEmbeddedID, requestCode, data, flags);
	}

	protected static final int[] FOCUSED_STATE_SET = {com.android.internal.R.attr.state_focused};

	private boolean mIsImmersive;

	public boolean isImmersive() {
		return mIsImmersive;
	}

	public void setImmersive(boolean immersive) {
		mIsImmersive = immersive;
	}

	/** The TV has no other task that can come in front, so there is nothing to lock. */
	public void startLockTask() {}

	public void stopLockTask() {}

	public void showLockTaskEscapeMessage() {}

	public void setInheritShowWhenLocked(boolean inheritShowWhenLocked) {}

	/** Android releases the instance only when it is stopped, and it can refuse. */
	public boolean releaseInstance() {
		return false;
	}

	@Deprecated
	public void onStateNotSaved() {}

	@Deprecated
	public boolean onCreateThumbnail(android.graphics.Bitmap outBitmap, android.graphics.Canvas canvas) {
		return false;
	}

	@Deprecated
	public CharSequence onCreateDescription() {
		return null;
	}

	public void onProvideAssistData(Bundle data) {}

	public void onProvideAssistContent(android.app.assist.AssistContent outContent) {}

	public boolean showAssist(Bundle args) {
		return false;
	}

	public boolean isVoiceInteraction() {
		return false;
	}

	public boolean isVoiceInteractionRoot() {
		return false;
	}

	public VoiceInteractor getVoiceInteractor() {
		return null;
	}

	public boolean isLocalVoiceInteractionSupported() {
		return false;
	}

	public void startLocalVoiceInteraction(Bundle privateOptions) {}

	public void onLocalVoiceInteractionStarted() {}

	public void onLocalVoiceInteractionStopped() {}

	public void stopLocalVoiceInteraction() {}

	public void onGetDirectActions(android.os.CancellationSignal cancellationSignal, java.util.function.Consumer<List<DirectAction>> callback) {
		callback.accept(java.util.Collections.emptyList());
	}

	public void onPerformDirectAction(String actionId, Bundle arguments, android.os.CancellationSignal cancellationSignal, java.util.function.Consumer<Bundle> resultListener) {}

	public final void requestShowKeyboardShortcuts() {}

	public final void dismissKeyboardShortcutsHelper() {}

	public void onProvideKeyboardShortcuts(
			List<android.view.KeyboardShortcutGroup> data, Menu menu, int deviceId) {
		if (menu == null) {
		  return;
		}
		android.view.KeyboardShortcutGroup group = null;
		int menuSize = menu.size();
		for (int i = 0; i < menuSize; ++i) {
			final MenuItem item = menu.getItem(i);
			final CharSequence title = item.getTitle();
			final char alphaShortcut = item.getAlphabeticShortcut();
			final int alphaModifiers = item.getAlphabeticModifiers();
			if (title != null && alphaShortcut != Character.MIN_VALUE) {
				if (group == null) {
					final int resource = getApplicationInfo().labelRes;
					group = new android.view.KeyboardShortcutGroup(resource != 0 ? getString(resource) : null);
				}
				group.addItem(new android.view.KeyboardShortcutInfo(
					title, alphaShortcut, alphaModifiers));
			}
		}
		if (group != null) {
			data.add(group);
		}
	}

	public int getMaxNumPictureInPictureActions() {
		return getResources().getInteger(com.android.internal.R.integer.config_pictureInPictureMaxNumberOfActions);
	}

	public android.transition.TransitionManager getContentTransitionManager() {
		return getWindow().getTransitionManager();
	}

	public void setContentTransitionManager(android.transition.TransitionManager tm) {
		getWindow().setTransitionManager(tm);
	}

	public android.transition.Scene getContentScene() {
		return getWindow().getContentScene();
	}

	public void onTopResumedActivityChanged(boolean isTopResumedActivity) {}

	/* Copyright (C) 2006 The Android Open Source Project */
	class HostCallbacks extends FragmentHostCallback<Activity> {
		HostCallbacks() {
			super(Activity.this);
		}

		@Override
		public void onDump(String prefix, FileDescriptor fd, PrintWriter writer, String[] args) {
			Activity.this.dump(prefix, fd, writer, args);
		}

		@Override
		public boolean onShouldSaveFragmentState(Fragment fragment) {
			return !isFinishing();
		}

		@Override
		public LayoutInflater onGetLayoutInflater() {
			LayoutInflater result = Activity.this.getLayoutInflater();
			return onUseFragmentManagerInflaterFactory() ? result.cloneInContext(Activity.this) : result;
		}

		@Override
		public boolean onUseFragmentManagerInflaterFactory() {
			return getApplicationInfo().targetSdkVersion >= Build.VERSION_CODES.LOLLIPOP;
		}

		@Override
		public Activity onGetHost() {
			return Activity.this;
		}

		@Override
		public void onInvalidateOptionsMenu() {
			Activity.this.invalidateOptionsMenu();
		}

		@Override
		public void onStartActivityFromFragment(Fragment fragment, Intent intent, int requestCode, Bundle options) {
			Activity.this.startActivityFromFragment(fragment, intent, requestCode, options);
		}

		@Override
		public void onStartIntentSenderFromFragment(Fragment fragment, IntentSender intent, int requestCode, Intent fillInIntent, int flagsMask, int flagsValues, int extraFlags, Bundle options) throws IntentSender.SendIntentException {
			if (mParent == null)
				startIntentSenderForResultInner(intent, fragment.mWho, requestCode, fillInIntent, flagsMask, flagsValues, options);
			else
				mParent.startIntentSenderFromFragment(fragment, intent, requestCode, fillInIntent, flagsMask, flagsValues, options);
		}

		@Override
		public void onStartActivityAsUserFromFragment(Fragment fragment, Intent intent, int requestCode, Bundle options, UserHandle user) {
			Activity.this.startActivityFromFragment(fragment, intent, requestCode, options);
		}

		@Override
		public void onRequestPermissionsFromFragment(Fragment fragment, String[] permissions, int requestCode) {
			Activity.this.requestPermissionsFromFragment(fragment, permissions, requestCode);
		}

		@Override
		public boolean onHasWindowAnimations() {
			return getWindow() != null;
		}

		@Override
		public int onGetWindowAnimations() {
			Window w = getWindow();
			return w == null ? 0 : w.getAttributes().windowAnimations;
		}

		@Override
		public void onAttachFragment(Fragment fragment) {
			Activity.this.onAttachFragment(fragment);
		}

		@Override
		public <T extends View> T onFindViewById(int id) {
			return Activity.this.findViewById(id);
		}

		@Override
		public boolean onHasView() {
			Window w = getWindow();
			return w != null && w.peekDecorView() != null;
		}
	}
}
