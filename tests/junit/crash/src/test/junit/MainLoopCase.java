package test.junit;

import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.test.InstrumentationTestCase;
import android.view.KeyEvent;

public abstract class MainLoopCase extends InstrumentationTestCase {
	private static final int LIMIT_MS = 10000;

	static class Quit extends RuntimeException {}

	private static boolean guarded;
	HostActivity activity;

	// Android sends a transaction to an activity that failed to launch
	private static void loop() {
		while (true) {
			try {
				Looper.loop();
				return;
			} catch (IllegalArgumentException error) {
				if (!String.valueOf(error.getMessage()).startsWith("Activity client record must not be null"))
					throw error;
			}
		}
	}

	private static void guardTheMainLoop() {
		if (guarded)
			return;
		guarded = true;
		new Handler(Looper.getMainLooper()).post(new Runnable() {
			@Override
			public void run() {
				loop();
			}
		});
	}

	void launch() {
		guardTheMainLoop();
		Intent intent = new Intent(getInstrumentation().getTargetContext(), HostActivity.class);
		activity = (HostActivity)getInstrumentation().startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
		new Condition() {
			@Override
			boolean met() {
				return activity.content.hasWindowFocus() && activity.content.draws > 0;
			}
		}.await();
		getInstrumentation().waitForIdleSync();
	}

	@Override
	protected void tearDown() throws Exception {
		if (activity != null) {
			getInstrumentation().runOnMainSync(new Runnable() {
				@Override
				public void run() {
					activity.finish();
				}
			});
			activity = null;
		}
		super.tearDown();
	}

	static Throwable loopUntilError(Runnable first) {
		Handler handler = new Handler();
		Runnable limit = new Runnable() {
			@Override
			public void run() {
				throw new AssertionError("no error in the main loop");
			}
		};
		handler.postDelayed(limit, LIMIT_MS);
		handler.post(first);
		try {
			loop();
			return null;
		} catch (Throwable error) {
			return error;
		} finally {
			handler.removeCallbacks(limit);
		}
	}

	Throwable errorOfTheMainLoop(final Runnable first) {
		final Throwable[] error = new Throwable[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				error[0] = loopUntilError(first);
			}
		});
		return error[0];
	}

	void pressKey(final int code) {
		new Thread() {
			@Override
			public void run() {
				getInstrumentation().sendKeySync(new KeyEvent(KeyEvent.ACTION_DOWN, code));
			}
		}.start();
	}
}
