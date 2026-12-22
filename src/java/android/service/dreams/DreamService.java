package android.service.dreams;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.view.ActionMode;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SearchEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import java.io.FileDescriptor;
import java.io.PrintWriter;

// The TV shows its own screen saver, and it has no setting that selects the dream of an app. ATL has no dream manager,
// so nothing starts or attaches a dream, as on Android when the user did not select it. The dream has no window.
public class DreamService extends Service implements Window.Callback {
	public static final String SERVICE_INTERFACE = "android.service.dreams.DreamService";
	public static final String DREAM_META_DATA = "android.service.dream";

	private Window window;
	private boolean interactive;
	private boolean fullscreen;
	private boolean screenBright = true;
	private boolean finished;

	public DreamService() {
	}

	@Override
	public boolean dispatchKeyEvent(KeyEvent event) {
		if (!interactive || event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
			wakeUp();
			return true;
		}
		return window.superDispatchKeyEvent(event);
	}

	@Override
	public boolean dispatchKeyShortcutEvent(KeyEvent event) {
		if (!interactive) {
			wakeUp();
			return true;
		}
		return window.superDispatchKeyShortcutEvent(event);
	}

	@Override
	public boolean dispatchTouchEvent(MotionEvent event) {
		if (!interactive) {
			wakeUp();
			return true;
		}
		return window.superDispatchTouchEvent(event);
	}

	@Override
	public boolean dispatchTrackballEvent(MotionEvent event) {
		if (!interactive) {
			wakeUp();
			return true;
		}
		return window.superDispatchTrackballEvent(event);
	}

	@Override
	public boolean dispatchGenericMotionEvent(MotionEvent event) {
		if (!interactive) {
			wakeUp();
			return true;
		}
		return window.superDispatchGenericMotionEvent(event);
	}

	@Override
	public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent event) {
		return false;
	}

	@Override
	public View onCreatePanelView(int featureId) {
		return null;
	}

	@Override
	public boolean onCreatePanelMenu(int featureId, Menu menu) {
		return false;
	}

	@Override
	public boolean onPreparePanel(int featureId, View view, Menu menu) {
		return false;
	}

	@Override
	public boolean onMenuOpened(int featureId, Menu menu) {
		return false;
	}

	@Override
	public boolean onMenuItemSelected(int featureId, MenuItem item) {
		return false;
	}

	@Override
	public void onWindowAttributesChanged(WindowManager.LayoutParams attrs) {
	}

	@Override
	public void onContentChanged() {
	}

	@Override
	public void onWindowFocusChanged(boolean hasFocus) {
	}

	@Override
	public void onAttachedToWindow() {
	}

	@Override
	public void onDetachedFromWindow() {
	}

	@Override
	public void onPanelClosed(int featureId, Menu menu) {
	}

	@Override
	public boolean onSearchRequested(SearchEvent event) {
		return onSearchRequested();
	}

	@Override
	public boolean onSearchRequested() {
		return false;
	}

	@Override
	public ActionMode onWindowStartingActionMode(ActionMode.Callback callback) {
		return null;
	}

	@Override
	public ActionMode onWindowStartingActionMode(ActionMode.Callback callback, int type) {
		return null;
	}

	@Override
	public void onActionModeStarted(ActionMode mode) {
	}

	@Override
	public void onActionModeFinished(ActionMode mode) {
	}

	public WindowManager getWindowManager() {
		return window != null ? window.getWindowManager() : null;
	}

	public Window getWindow() {
		return window;
	}

	public void setContentView(int layoutResID) {
		getWindow().setContentView(layoutResID);
	}

	public void setContentView(View view) {
		getWindow().setContentView(view);
	}

	public void setContentView(View view, ViewGroup.LayoutParams params) {
		getWindow().setContentView(view, params);
	}

	public void addContentView(View view, ViewGroup.LayoutParams params) {
		getWindow().addContentView(view, params);
	}

	public <T extends View> T findViewById(int id) {
		return getWindow().findViewById(id);
	}

	public final <T extends View> T requireViewById(int id) {
		T view = findViewById(id);
		if (view == null)
			throw new IllegalArgumentException("ID does not reference a View inside this DreamService");
		return view;
	}

	public void setInteractive(boolean interactive) {
		this.interactive = interactive;
	}

	public boolean isInteractive() {
		return interactive;
	}

	public void setFullscreen(boolean fullscreen) {
		this.fullscreen = fullscreen;
	}

	public boolean isFullscreen() {
		return fullscreen;
	}

	public void setScreenBright(boolean screenBright) {
		this.screenBright = screenBright;
	}

	public boolean isScreenBright() {
		return screenBright;
	}

	@Override
	public void onCreate() {
		super.onCreate();
	}

	public void onDreamingStarted() {
	}

	public void onDreamingStopped() {
	}

	public void onWakeUp() {
		finish();
	}

	@Override
	public final IBinder onBind(Intent intent) {
		return null;
	}

	public final void finish() {
		if (finished)
			return;
		finished = true;
		stopSelf();
	}

	public final void wakeUp() {
		onWakeUp();
	}

	@Override
	public void onDestroy() {
		super.onDestroy();
	}

	@Override
	protected void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
		pw.println("DreamService: interactive=" + interactive + " fullscreen=" + fullscreen + " screenBright=" + screenBright);
	}
}
