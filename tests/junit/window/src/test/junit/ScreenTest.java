package test.junit;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import android.view.View;
import android.view.Window;

public class ScreenTest extends InstrumentationTestCase {
	public static class TestActivity extends Activity {
		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			View view = new View(this);
			view.setBackgroundColor(Color.GREEN);
			setContentView(view);
		}
	}

	private TestActivity activity;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		activity = launchActivity(getInstrumentation().getTargetContext().getPackageName(), TestActivity.class, null);
	}

	@Override
	protected void tearDown() throws Exception {
		activity.finish();
		super.tearDown();
	}

	private int centerOfScreen() {
		Bitmap screen = getInstrumentation().getUiAutomation().takeScreenshot();
		return screen.getPixel(screen.getWidth() / 2, screen.getHeight() / 2);
	}

	private void assertCenterOfScreen(int color) {
		long end = SystemClock.uptimeMillis() + 10000;
		while (centerOfScreen() != color && SystemClock.uptimeMillis() < end)
			SystemClock.sleep(50);
		assertEquals(Integer.toHexString(color), Integer.toHexString(centerOfScreen()));
	}

	public void testActivityWindowIsOnTheScreen() {
		assertCenterOfScreen(Color.GREEN);
	}

	public void testDialogIsOverTheActivityUntilItCloses() throws Throwable {
		assertCenterOfScreen(Color.GREEN);
		final Dialog[] dialog = new Dialog[1];
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				dialog[0] = new Dialog(activity);
				dialog[0].requestWindowFeature(Window.FEATURE_NO_TITLE);
				dialog[0].setContentView(new View(activity));
				dialog[0].getWindow().setBackgroundDrawable(new ColorDrawable(Color.BLUE));
				dialog[0].getWindow().setLayout(400, 400);
				dialog[0].show();
			}
		});
		assertCenterOfScreen(Color.BLUE);
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				dialog[0].dismiss();
			}
		});
		assertCenterOfScreen(Color.GREEN);
	}
}
