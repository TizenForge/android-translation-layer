package test.junit;

import android.os.Looper;
import junit.framework.TestCase;

public class ApplicationCrashTest extends TestCase {
	public void testErrorInOnCreateReachesTheHandlerOfTheApplication() {
		new Condition() {
			@Override
			boolean met() {
				return CrashingApplication.error != null;
			}
		}.await();
		Throwable error = CrashingApplication.error;
		assertSame(Looper.getMainLooper().getThread(), CrashingApplication.thread);
		assertEquals(RuntimeException.class, error.getClass());
		assertEquals("Unable to create application " + CrashingApplication.class.getName() + ": " + CrashingApplication.ERROR, error.getMessage());
		assertSame(CrashingApplication.ERROR, error.getCause());
	}
}
