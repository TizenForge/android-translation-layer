package test.junit;

import android.app.Activity;
import android.app.Dialog;
import android.os.Bundle;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.widget.LinearLayout;

public abstract class InputTestCase extends InstrumentationTestCase {
	static final int WAIT_MILLIS = 10000;

	public static class TestActivity extends Activity {
		LinearLayout root;
		int searches;
		boolean searchHasEvent;
		boolean handlesSearch;

		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			root = new LinearLayout(this);
			root.setOrientation(LinearLayout.VERTICAL);
			setContentView(root);
		}

		@Override
		public boolean onSearchRequested() {
			searches++;
			searchHasEvent = getSearchEvent() != null;
			return handlesSearch || super.onSearchRequested();
		}
	}

	interface Condition {
		boolean holds();
	}

	TestActivity activity;

	Class<? extends TestActivity> activityClass() {
		return TestActivity.class;
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		getInstrumentation().setInTouchMode(false);
		activity = launchActivity(getInstrumentation().getTargetContext().getPackageName(), activityClass(), null);
		waitForFocus(activity.root);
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

	void add(final View view) throws Throwable {
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				activity.root.addView(view, new LinearLayout.LayoutParams(400, 100));
			}
		});
		waitForLayout(view);
	}

	void focus(final View view) throws Throwable {
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				assertTrue(view.requestFocus());
			}
		});
		getInstrumentation().waitForIdleSync();
	}

	Dialog showDialog(final View content, final int softInputMode) throws Throwable {
		final Dialog[] dialog = new Dialog[1];
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				dialog[0] = new Dialog(activity);
				dialog[0].setContentView(content, new LinearLayout.LayoutParams(300, 100));
				dialog[0].getWindow().setSoftInputMode(softInputMode);
				dialog[0].show();
			}
		});
		waitForFocus(content);
		return dialog[0];
	}

	void dismiss(final Dialog dialog) throws Throwable {
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				dialog.dismiss();
			}
		});
		waitForFocus(activity.root);
	}

	void key(int action, int keyCode, int repeat, int metaState) {
		long now = SystemClock.uptimeMillis();
		getInstrumentation().sendKeySync(new KeyEvent(now, now, action, keyCode, repeat, metaState));
	}

	void press(int keyCode, int metaState) {
		key(KeyEvent.ACTION_DOWN, keyCode, 0, metaState);
		key(KeyEvent.ACTION_UP, keyCode, 0, metaState);
	}

	void pointer(int action, float x, float y) {
		long now = SystemClock.uptimeMillis();
		MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
		getInstrumentation().sendPointerSync(event);
		event.recycle();
	}

	void tap(View view) {
		int[] at = new int[2];
		view.getLocationOnScreen(at);
		pointer(MotionEvent.ACTION_DOWN, at[0] + 20, at[1] + 20);
		pointer(MotionEvent.ACTION_UP, at[0] + 20, at[1] + 20);
	}

	boolean keyboardShown() {
		final boolean[] shown = new boolean[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				WindowInsets insets = activity.root.getRootWindowInsets();
				shown[0] = insets != null && insets.isVisible(WindowInsets.Type.ime());
			}
		});
		return shown[0];
	}

	void waitForKeyboard(final boolean shown) {
		waitFor(shown ? "keyboard" : "hidden keyboard", new Condition() {
			@Override
			public boolean holds() {
				return keyboardShown() == shown;
			}
		});
	}
}
