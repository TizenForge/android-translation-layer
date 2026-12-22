package test.junit;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Bundle;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;

public abstract class WindowTestCase extends InstrumentationTestCase {
	static final int WAIT_MILLIS = 10000;

	public static class TestActivity extends Activity {
		final StringBuilder focusEvents = new StringBuilder();
		final StringBuilder keys = new StringBuilder();
		FrameLayout root;
		FocusView view;

		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			root = new FrameLayout(this);
			root.setBackgroundColor(Color.WHITE);
			view = new FocusView(this);
			root.addView(view, new FrameLayout.LayoutParams(200, 50));
			setContentView(root);
		}

		@Override
		public void onWindowFocusChanged(boolean hasFocus) {
			super.onWindowFocusChanged(hasFocus);
			focusEvents.append(hasFocus ? "T" : "F");
		}

		@Override
		public boolean onKeyUp(int keyCode, KeyEvent event) {
			keys.append(KeyEvent.keyCodeToString(keyCode)).append(';');
			return super.onKeyUp(keyCode, event);
		}
	}

	static class FocusView extends View {
		final StringBuilder focusEvents = new StringBuilder();
		final StringBuilder keys = new StringBuilder();

		FocusView(Context context) {
			super(context);
			setFocusable(true);
			setFocusableInTouchMode(true);
		}

		@Override
		public void onWindowFocusChanged(boolean hasFocus) {
			super.onWindowFocusChanged(hasFocus);
			focusEvents.append(hasFocus ? "T" : "F");
		}

		@Override
		public boolean onKeyUp(int keyCode, KeyEvent event) {
			keys.append(KeyEvent.keyCodeToString(keyCode)).append(';');
			return super.onKeyUp(keyCode, event);
		}
	}

	interface Condition {
		boolean holds();
	}

	TestActivity activity;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		activity = launchActivity(getInstrumentation().getTargetContext().getPackageName(), TestActivity.class, null);
		waitForFocus(activity.view);
	}

	@Override
	protected void tearDown() throws Exception {
		activity.finish();
		super.tearDown();
	}

	void waitFor(String what, Condition condition) {
		long end = SystemClock.uptimeMillis() + WAIT_MILLIS;
		while (!condition.holds()) {
			if (SystemClock.uptimeMillis() > end)
				fail("no " + what);
			SystemClock.sleep(20);
		}
		getInstrumentation().waitForIdleSync();
	}

	void waitForFocus(final View view) {
		waitFor("window focus", new Condition() {
			@Override
			public boolean holds() {
				return view.hasWindowFocus();
			}
		});
	}

	void waitForLayout(final View view) {
		waitFor("layout", new Condition() {
			@Override
			public boolean holds() {
				return view.isAttachedToWindow() && view.isLaidOut();
			}
		});
	}

	WindowManager.LayoutParams panelParams(int type, int x, int y, int width, int height) {
		WindowManager.LayoutParams params = new WindowManager.LayoutParams(width, height, type, 0, PixelFormat.TRANSLUCENT);
		params.gravity = Gravity.TOP | Gravity.LEFT;
		params.x = x;
		params.y = y;
		params.token = activity.root.getWindowToken();
		return params;
	}

	void addWindow(final View view, final WindowManager.LayoutParams params) throws Throwable {
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				activity.getWindowManager().addView(view, params);
			}
		});
		waitForLayout(view);
	}

	void removeWindow(final View view) throws Throwable {
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				activity.getWindowManager().removeViewImmediate(view);
			}
		});
	}

	Dialog showDialog(final View content) throws Throwable {
		final Dialog[] dialog = new Dialog[1];
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				dialog[0] = new Dialog(activity);
				dialog[0].setContentView(content, new FrameLayout.LayoutParams(150, 50));
				dialog[0].show();
			}
		});
		waitForFocus(content);
		return dialog[0];
	}

	void assertPixel(int x, int y, int color) {
		long end = SystemClock.uptimeMillis() + WAIT_MILLIS;
		int seen;
		do {
			seen = getInstrumentation().getUiAutomation().takeScreenshot().getPixel(x, y);
			if (near(seen, color))
				return;
			SystemClock.sleep(50);
		} while (SystemClock.uptimeMillis() < end);
		assertEquals(Integer.toHexString(color), Integer.toHexString(seen));
	}

	private static boolean near(int a, int b) {
		return Math.abs(Color.red(a) - Color.red(b)) <= 3 && Math.abs(Color.green(a) - Color.green(b)) <= 3 && Math.abs(Color.blue(a) - Color.blue(b)) <= 3;
	}
}
