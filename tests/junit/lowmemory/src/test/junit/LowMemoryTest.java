package test.junit;

import android.app.Activity;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Handler;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

// On the desktop build, actions.txt gives the memory warnings of the TV at fixed times.
// The emulator has no such warnings, so the test does nothing there.
public class LowMemoryTest extends InstrumentationTestCase {
	private static final int WAIT_MILLIS = 60000;

	public static class TestActivity extends Activity {
		@Override
		protected void onResume() {
			super.onResume();
			new Handler().post(new Runnable() {
				@Override
				public void run() {
					finish();
				}
			});
		}
	}

	private static boolean hasWarnings() {
		try {
			Class.forName("android.app.ActivityThread").getDeclaredMethod("onLowMemoryWarning", int.class);
			return true;
		} catch (ReflectiveOperationException e) {
			return false;
		}
	}

	private static void waitFor(List<Integer> levels, Integer... expected) {
		long end = SystemClock.uptimeMillis() + WAIT_MILLIS;
		while (levels.size() < expected.length && SystemClock.uptimeMillis() < end)
			SystemClock.sleep(20);
		assertEquals(Arrays.asList(expected), new ArrayList<Integer>(levels));
	}

	public void testWarningsTrimByVisibility() {
		if (!hasWarnings())
			return;
		Context context = getInstrumentation().getTargetContext().getApplicationContext();
		final List<Integer> levels = Collections.synchronizedList(new ArrayList<Integer>());
		ComponentCallbacks2 callbacks = new ComponentCallbacks2() {
			@Override
			public void onTrimMemory(int level) {
				levels.add(level);
			}

			@Override
			public void onLowMemory() {
			}

			@Override
			public void onConfigurationChanged(Configuration configuration) {
			}
		};
		context.registerComponentCallbacks(callbacks);
		try {
			waitFor(levels, 10, 15);
			// The hard warning is still active, so the app trims as soon as it is hidden.
			context.startActivity(new Intent(context, TestActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
			waitFor(levels, 10, 15, 20, 80);
			waitFor(levels, 10, 15, 20, 80, 40, 80);
		} finally {
			context.unregisterComponentCallbacks(callbacks);
		}
	}
}
