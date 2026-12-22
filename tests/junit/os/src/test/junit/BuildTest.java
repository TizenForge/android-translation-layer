package test.junit;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.test.InstrumentationTestCase;

public class BuildTest extends InstrumentationTestCase {
	static {
		System.loadLibrary("confnative");
	}

	private static native int nativeSdk();

	public void testVersionIsAndroid12() throws Exception {
		assertEquals(31, Build.VERSION.SDK_INT);
		assertEquals("31", Build.VERSION.SDK);
		assertEquals("12", Build.VERSION.RELEASE);
		assertEquals("REL", Build.VERSION.CODENAME);
		assertEquals("31", Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, "ro.build.version.sdk"));
		assertEquals(31, nativeSdk());
	}

	public void testResourcesMatchTheSdkVersion() {
		Context context = getInstrumentation().getTargetContext();
		assertEquals("v31", context.getString(context.getResources().getIdentifier("level", "string", context.getPackageName())));
		assertEquals(29, context.getApplicationInfo().targetSdkVersion);
	}

	public void testDangerousPermissionIsNotGrantedAtInstall() {
		Context context = getInstrumentation().getTargetContext();
		assertEquals(PackageManager.PERMISSION_DENIED, context.checkSelfPermission(Manifest.permission.RECORD_AUDIO));
		assertEquals(PackageManager.PERMISSION_GRANTED, context.checkSelfPermission(Manifest.permission.INTERNET));
	}
}
