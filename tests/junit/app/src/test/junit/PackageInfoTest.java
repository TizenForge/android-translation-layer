package test.junit;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.test.InstrumentationTestCase;

public class PackageInfoTest extends InstrumentationTestCase {
	public void testInstallTimesAreInOrder() throws Exception {
		Context context = getInstrumentation().getTargetContext();
		PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
		assertTrue(info.firstInstallTime > 0);
		assertTrue(info.lastUpdateTime >= info.firstInstallTime);
		assertTrue(info.lastUpdateTime <= System.currentTimeMillis());
	}
}
