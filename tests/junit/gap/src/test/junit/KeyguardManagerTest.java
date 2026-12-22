package test.junit;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.test.InstrumentationTestCase;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class KeyguardManagerTest extends InstrumentationTestCase {
	public static class HostActivity extends Activity {}

	public void testDismissWithoutAKeyguardIsAnError() throws Exception {
		Context context = getInstrumentation().getTargetContext();
		final Activity activity = getInstrumentation().startActivitySync(new Intent(context, HostActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
		final KeyguardManager manager = (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
		final CountDownLatch latch = new CountDownLatch(1);
		final StringBuilder result = new StringBuilder();
		final boolean[] main = {false};
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				manager.requestDismissKeyguard(activity, new KeyguardManager.KeyguardDismissCallback() {
					private void record(String name) {
						main[0] = android.os.Looper.myLooper() == android.os.Looper.getMainLooper();
						result.append(name);
						latch.countDown();
					}

					@Override
					public void onDismissError() {
						record("error");
					}

					@Override
					public void onDismissSucceeded() {
						record("succeeded");
					}

					@Override
					public void onDismissCancelled() {
						record("cancelled");
					}
				});
			}
		});
		try {
			assertTrue(latch.await(5, TimeUnit.SECONDS));
			assertEquals("error", result.toString());
			assertTrue(main[0]);
			assertFalse(manager.isKeyguardLocked());
		} finally {
			activity.finish();
		}
	}

	public void testDismissWithoutACallback() throws Exception {
		Context context = getInstrumentation().getTargetContext();
		final Activity activity = getInstrumentation().startActivitySync(new Intent(context, HostActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
		final KeyguardManager manager = (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				manager.requestDismissKeyguard(activity, null);
			}
		});
		activity.finish();
	}
}
