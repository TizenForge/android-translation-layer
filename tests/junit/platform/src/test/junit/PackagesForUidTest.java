package test.junit;

import android.content.pm.PackageManager;
import android.os.Process;
import android.test.AndroidTestCase;
import java.util.Arrays;

public class PackagesForUidTest extends AndroidTestCase {
	public void testUidOfTheAppHasOnlyTheApp() {
		PackageManager manager = getContext().getPackageManager();
		String[] own = {getContext().getPackageName()};
		assertEquals(Arrays.asList(own), Arrays.asList(manager.getPackagesForUid(Process.myUid())));
		assertEquals(Arrays.asList(own), Arrays.asList(manager.getPackagesForUid(getContext().getApplicationInfo().uid)));
	}

	public void testUnknownUidHasNoPackages() {
		assertNull(getContext().getPackageManager().getPackagesForUid(19998));
	}
}
