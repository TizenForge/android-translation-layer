package test.junit;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.NativeActivity;
import android.content.Intent;
import android.os.Bundle;
import android.test.InstrumentationTestCase;

public class NativeExitTest extends InstrumentationTestCase {
	private static Instrumentation instrumentation;

	private static native void exitOnDestroy();

	// The process ends inside the test, so the exit handler of the native code sends the result
	private static void report(boolean passed) {
		Bundle result = new Bundle();
		result.putString("class", NativeExitTest.class.getName());
		result.putString("test", "testAppThreadExitsWhileTheMainThreadWaitsInOnDestroy");
		instrumentation.sendStatus(passed ? 0 : -2, result);
		System.out.println("INSTRUMENTATION_CODE: 0");
	}

	public void testAppThreadExitsWhileTheMainThreadWaitsInOnDestroy() throws Exception {
		instrumentation = getInstrumentation();
		Intent intent = new Intent(instrumentation.getTargetContext(), NativeActivity.class);
		final Activity activity = instrumentation.startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
		System.loadLibrary("confnative");
		Thread app = new Thread() {
			@Override
			public void run() {
				exitOnDestroy();
			}
		};
		app.start();
		activity.runOnUiThread(new Runnable() {
			@Override
			public void run() {
				activity.finish();
			}
		});
		app.join(30000);
		fail("the process did not exit");
	}
}
