package test.junit;

import android.os.SystemClock;
import junit.framework.Assert;

abstract class Condition {
	abstract boolean met();

	void await() {
		long end = SystemClock.uptimeMillis() + 20000;
		while (!met()) {
			if (SystemClock.uptimeMillis() > end)
				Assert.fail("the condition was not met in time");
			SystemClock.sleep(10);
		}
	}
}
