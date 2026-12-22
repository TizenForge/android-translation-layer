package test.junit;

import android.os.SystemClock;
import junit.framework.Assert;

abstract class Condition {
	abstract boolean met();

	boolean metInTime() {
		long end = SystemClock.uptimeMillis() + 15000;
		while (!met()) {
			if (SystemClock.uptimeMillis() > end)
				return false;
			SystemClock.sleep(10);
		}
		return true;
	}

	void await() {
		Assert.assertTrue("the condition was not met in time", metInTime());
	}
}
