package test.junit;

import android.os.SystemClock;
import android.view.WindowManager;

// On the desktop build, host-calls.txt checks that the host gets one call when a window keeps the screen on, and one when it stops.
public class KeepScreenOnTest extends WindowTestCase {
	private static final int SETTLE_MILLIS = 500;

	private void onMain(Runnable action) {
		getInstrumentation().runOnMainSync(action);
		getInstrumentation().waitForIdleSync();
		SystemClock.sleep(SETTLE_MILLIS);
	}

	public void testFlagKeepsTheScreenOn() {
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
			}
		});
		assertTrue((activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0);
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
			}
		});
		assertEquals(0, activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
	}

	public void testViewKeepsTheScreenOn() {
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.view.setKeepScreenOn(true);
			}
		});
		assertTrue(activity.view.getKeepScreenOn());
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.view.setKeepScreenOn(false);
			}
		});
		assertFalse(activity.view.getKeepScreenOn());
	}
}
