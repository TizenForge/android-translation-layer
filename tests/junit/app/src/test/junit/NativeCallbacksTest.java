package test.junit;

import android.app.Activity;
import android.app.NativeActivity;
import android.content.Intent;

public class NativeCallbacksTest extends ActivityCase {
	private static final int START = 0;
	private static final int RESUME = 1;
	private static final int PAUSE = 2;
	private static final int STOP = 3;
	private static final int DESTROY = 4;

	private static native int calls(int event);

	private static native boolean onMain(int event);

	private void awaitCall(final int event) {
		new Condition() {
			@Override
			boolean met() {
				return calls(event) > 0;
			}
		}.await();
		assertEquals(1, calls(event));
		assertTrue(onMain(event));
	}

	public void testEachCallbackRunsOnceOnTheMainThread() {
		Intent intent = new Intent(context, NativeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
		final Activity activity = getInstrumentation().startActivitySync(intent);
		System.loadLibrary("confnative");
		awaitCall(START);
		awaitCall(RESUME);
		assertEquals(0, calls(PAUSE));
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.startActivity(LogActivity.intent(activity, LogActivity.class, "cover"));
			}
		});
		awaitCreated("cover");
		awaitCall(PAUSE);
		awaitCall(STOP);
		assertEquals(0, calls(DESTROY));
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.finish();
			}
		});
		awaitCall(DESTROY);
		assertEquals(1, calls(PAUSE));
		assertEquals(1, calls(STOP));
	}
}
