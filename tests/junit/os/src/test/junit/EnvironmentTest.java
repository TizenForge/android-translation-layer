package test.junit;

import android.os.Environment;
import android.test.InstrumentationTestCase;

public class EnvironmentTest extends InstrumentationTestCase {
	public void testDataDirectoryHoldsTheAppData() {
		String data = Environment.getDataDirectory().getPath();
		assertTrue(getInstrumentation().getTargetContext().getDataDir().getPath().startsWith(data + "/"));
		assertFalse(data.equals(Environment.getExternalStorageDirectory().getPath()));
	}

	public void testExternalStorageIsMounted() {
		assertEquals(Environment.MEDIA_MOUNTED, Environment.getExternalStorageState());
		assertEquals(Environment.MEDIA_MOUNTED, Environment.getStorageState(Environment.getExternalStorageDirectory()));
	}
}
