package test.junit;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.XmlResourceParser;
import android.os.Process;
import android.test.InstrumentationTestCase;
import org.xmlpull.v1.XmlPullParser;

public class PackageManagerTest extends InstrumentationTestCase {
	private static final int MISSING = 0x7f7f7f7f;
	private static final String UNKNOWN = "test.junit.unknown";

	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	private PackageManager packages() {
		return context().getPackageManager();
	}

	private String name() {
		return context().getPackageName();
	}

	public void testUnknownServiceAndPackageAreNotFound() throws Exception {
		try {
			packages().getServiceInfo(new ComponentName(context(), "test.junit.NoService"), 0);
			fail();
		} catch (PackageManager.NameNotFoundException expected) {
		}
		try {
			packages().getApplicationIcon(UNKNOWN);
			fail();
		} catch (PackageManager.NameNotFoundException expected) {
		}
	}

	public void testComponentEnabledSettingIsKept() {
		ComponentName component = new ComponentName(context(), ComponentCallbacksTest.TestActivity.class);
		int[] states = {
			PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
			PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
		};
		assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, packages().getComponentEnabledSetting(component));
		for (int state : states) {
			packages().setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP);
			assertEquals(state, packages().getComponentEnabledSetting(component));
		}
	}

	public void testInstalledListsHoldTheOwnPackage() {
		boolean application = false, packageInfo = false;
		for (android.content.pm.ApplicationInfo info : packages().getInstalledApplications(0))
			application |= name().equals(info.packageName);
		for (android.content.pm.PackageInfo info : packages().getInstalledPackages(0))
			packageInfo |= name().equals(info.packageName);
		assertTrue(application);
		assertTrue(packageInfo);
		assertNotNull(packages().getAllPermissionGroups(0));
		assertTrue(packages().getPackagesHoldingPermissions(new String[] {UNKNOWN}, 0).isEmpty());
	}

	public void testPackageAndPermissionLookups() throws Exception {
		assertEquals(Process.myUid(), packages().getPackageUid(name(), 0));
		assertEquals(0, packages().getPackageGids(name()).length);
		try {
			packages().getPackageUid(UNKNOWN, 0);
			fail();
		} catch (PackageManager.NameNotFoundException expected) {
		}
		assertEquals(android.content.pm.PermissionInfo.PROTECTION_DANGEROUS,
				packages().getPermissionInfo("android.permission.CAMERA", 0).getProtection());
		try {
			packages().getPermissionInfo(UNKNOWN, 0);
			fail();
		} catch (PackageManager.NameNotFoundException expected) {
		}
		ComponentName activity = new ComponentName(context(), ComponentCallbacksTest.TestActivity.class);
		assertNotNull(packages().getActivityIcon(activity));
		android.content.res.Resources resources = packages().getResourcesForActivity(activity);
		int text = context().getResources().getIdentifier("text", "string", name());
		assertEquals(context().getString(text), resources.getString(text));
	}

	public void testSideLoadedPackageHasDefaultState() {
		assertNull(packages().getInstallerPackageName(name()));
		assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, packages().getApplicationEnabledSetting(name()));
	}

	public void testNameForUidKnowsOnlyTheOwnPackage() {
		assertEquals(name(), packages().getNameForUid(Process.myUid()));
		assertNull(packages().getNameForUid(Process.myUid() + 12345));
	}

	public void testDrawableOfAWrongIdIsNull() {
		int[] ids = {0, MISSING, android.R.string.ok};
		for (int id : ids) {
			assertNull(packages().getDrawable(name(), id, null));
			assertNull(packages().getDrawable(name(), id, context().getApplicationInfo()));
		}
	}

	public void testIconFallsBackToTheDefault() throws Exception {
		ApplicationInfo info = new ApplicationInfo(context().getApplicationInfo());
		assertNotNull(packages().getDefaultActivityIcon());
		assertNotNull(packages().getApplicationIcon(name()));
		assertNotNull(packages().getApplicationIcon(info));
		info.icon = android.R.string.ok;
		assertNotNull(packages().getApplicationIcon(info));
		assertNotNull(info.loadIcon(packages()));
	}

	public void testLabelFallsBackToThePackageName() {
		ApplicationInfo info = new ApplicationInfo(context().getApplicationInfo());
		assertEquals("conf-junit-content", packages().getApplicationLabel(info));
		info.labelRes = 0;
		info.nonLocalizedLabel = null;
		info.name = null;
		assertEquals(name(), info.loadLabel(packages()));
		info.labelRes = MISSING;
		assertEquals(name(), info.loadLabel(packages()));
	}

	public void testTextOfAWrongIdIsNull() {
		ApplicationInfo info = context().getApplicationInfo();
		assertNull(packages().getText(name(), 0, info));
		assertNull(packages().getText(name(), MISSING, info));
	}

	public void testXmlOfAWrongIdOrPackageIsNull() {
		assertNull(packages().getXml(name(), MISSING, context().getApplicationInfo()));
		assertNull(packages().getXml(UNKNOWN, MISSING, null));
	}

	public void testOnlyAnXmlResourceIsXmlMetaData() throws Exception {
		ApplicationInfo info = packages().getApplicationInfo(name(), PackageManager.GET_META_DATA);
		XmlResourceParser parser = info.loadXmlMetaData(packages(), "test.junit.xml");
		while (parser.next() != XmlPullParser.START_TAG)
			;
		assertEquals("paths", parser.getName());
		parser.close();
		String[] names = {"test.junit.number", "test.junit.string", "test.junit.absent"};
		for (String name : names)
			assertNull(name, info.loadXmlMetaData(packages(), name));
	}

	public void testSignaturesOfPackages() {
		assertEquals(PackageManager.SIGNATURE_MATCH, packages().checkSignatures(name(), name()));
		assertEquals(PackageManager.SIGNATURE_MATCH, packages().checkSignatures(Process.myUid(), Process.myUid()));
		assertEquals(PackageManager.SIGNATURE_NO_MATCH, packages().checkSignatures(name(), "android"));
		assertEquals(PackageManager.SIGNATURE_UNKNOWN_PACKAGE, packages().checkSignatures(name(), UNKNOWN));
		assertEquals(PackageManager.SIGNATURE_UNKNOWN_PACKAGE, packages().checkSignatures(Process.myUid(), Process.myUid() + 12345));
	}

	public void testUnknownPackageHasNoEnabledSetting() {
		try {
			packages().getApplicationEnabledSetting(UNKNOWN);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testMetaDataNeedsItsFlag() throws Exception {
		assertNull(packages().getApplicationInfo(name(), 0).metaData);
		assertNotNull(packages().getApplicationInfo(name(), PackageManager.GET_META_DATA).metaData);
		assertNull(packages().getPackageInfo(name(), 0).applicationInfo.metaData);
	}

	public void testPermissionGroups() throws Exception {
		String camera = "android.permission-group.CAMERA";
		assertEquals(camera, packages().getPermissionGroupInfo(camera, 0).name);
		boolean found = false;
		for (android.content.pm.PermissionGroupInfo group : packages().getAllPermissionGroups(0))
			found |= camera.equals(group.name);
		assertTrue(found);
		try {
			packages().getPermissionGroupInfo(UNKNOWN, 0);
			fail();
		} catch (PackageManager.NameNotFoundException expected) {
		}
		try {
			packages().queryPermissionsByGroup(UNKNOWN, 0);
			fail();
		} catch (PackageManager.NameNotFoundException expected) {
		}
	}

	public void testResourcesWithAConfiguration() throws Exception {
		android.content.res.Configuration configuration = new android.content.res.Configuration();
		configuration.densityDpi = 123;
		ApplicationInfo info = context().getApplicationInfo();
		assertEquals(123, packages().getResourcesForApplication(info, configuration).getConfiguration().densityDpi);
		assertNotNull(packages().getResourcesForApplication(info, null));
	}
}
