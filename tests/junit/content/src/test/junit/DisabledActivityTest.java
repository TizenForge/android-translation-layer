package test.junit;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.test.InstrumentationTestCase;

public class DisabledActivityTest extends InstrumentationTestCase {
	public static class TestActivity extends Activity {
	}

	private void assertNotFound(Intent intent) {
		Context context = getInstrumentation().getTargetContext();
		try {
			context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
			fail(intent.toString());
		} catch (ActivityNotFoundException expected) {
		}
	}

	public void testDisabledActivityCannotStart() {
		Context context = getInstrumentation().getTargetContext();
		assertNotFound(new Intent(context, TestActivity.class));
		assertNotFound(new Intent("test.junit.DISABLED").setPackage(context.getPackageName()));
		assertNotFound(new Intent("test.junit.UNKNOWN"));
	}

	public void testPackageManagerHidesTheDisabledActivity() throws Exception {
		Context context = getInstrumentation().getTargetContext();
		PackageManager packages = context.getPackageManager();
		ComponentName name = new ComponentName(context, TestActivity.class);
		Intent explicit = new Intent().setComponent(name);
		Intent implicit = new Intent("test.junit.DISABLED").setPackage(context.getPackageName());
		assertNull(packages.resolveActivity(explicit, 0));
		assertNull(packages.resolveActivity(implicit, 0));
		assertTrue(packages.queryIntentActivities(implicit, 0).isEmpty());
		try {
			packages.getActivityInfo(name, 0);
			fail();
		} catch (PackageManager.NameNotFoundException expected) {
		}
		int flags = PackageManager.MATCH_DISABLED_COMPONENTS;
		assertFalse(packages.getActivityInfo(name, flags).enabled);
		assertEquals(name.getClassName(), packages.resolveActivity(explicit, flags).activityInfo.name);
		assertEquals(name.getClassName(), packages.resolveActivity(implicit, flags).activityInfo.name);
	}

	public void testActivityStartsWhenTheAppEnablesIt() {
		Context context = getInstrumentation().getTargetContext();
		PackageManager packages = context.getPackageManager();
		ComponentName name = new ComponentName(context, TestActivity.class);
		packages.setComponentEnabledSetting(name, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
		try {
			Activity activity = getInstrumentation().startActivitySync(new Intent().setComponent(name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
			assertEquals(TestActivity.class, activity.getClass());
			activity.finish();
		} finally {
			packages.setComponentEnabledSetting(name, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP);
		}
	}
}
