package test.junit;

import android.os.SystemClock;
import junit.framework.Assert;

abstract class Wait {
	private static final long LIMIT_MS = 10000;

	abstract boolean done() throws Exception;

	String state() {
		return "";
	}

	static void until(String what, Wait condition) throws Exception {
		long end = SystemClock.uptimeMillis() + LIMIT_MS;
		while (!condition.done()) {
			if (SystemClock.uptimeMillis() > end)
				Assert.fail("timeout: " + what + " " + condition.state());
			SystemClock.sleep(10);
		}
	}
}
