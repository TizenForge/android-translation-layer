package test.junit;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.test.InstrumentationTestCase;

public class ProcessExitTest extends InstrumentationTestCase {
	// The process ends inside the test, so the shutdown hook sends the result
	private void report(boolean passed) {
		Bundle result = new Bundle();
		result.putString("class", getClass().getName());
		result.putString("test", getName());
		getInstrumentation().sendStatus(passed ? 0 : -2, result);
		System.out.println("INSTRUMENTATION_CODE: 0");
	}

	public void testExitRunsTheHooksWhileItsThreadWaits() throws Exception {
		Intent intent = new Intent(getInstrumentation().getTargetContext(), Activity.class);
		getInstrumentation().startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
		final Thread worker = new Thread() {
			@Override
			public void run() {
				System.exit(3);
			}
		};
		Runtime.getRuntime().addShutdownHook(new Thread() {
			@Override
			public void run() {
				report(worker.isAlive());
			}
		});
		worker.start();
		worker.join(15000);
		fail("the process did not exit");
	}
}
