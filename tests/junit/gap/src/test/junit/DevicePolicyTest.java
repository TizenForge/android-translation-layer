package test.junit;

import android.app.KeyguardManager;
import android.app.admin.DevicePolicyManager;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.RestrictionsManager;
import android.test.InstrumentationTestCase;

// Apps ask these services in Application.onCreate.
public class DevicePolicyTest extends InstrumentationTestCase {
	private Object service(String name) {
		return getInstrumentation().getTargetContext().getSystemService(name);
	}

	public void testNoAppAdministersTheDevice() {
		DevicePolicyManager policy = (DevicePolicyManager) service(Context.DEVICE_POLICY_SERVICE);
		String name = getInstrumentation().getTargetContext().getPackageName();
		assertFalse(policy.isDeviceOwnerApp(name));
		assertFalse(policy.isProfileOwnerApp(name));
	}

	public void testNoRestrictions() {
		RestrictionsManager restrictions = (RestrictionsManager) service(Context.RESTRICTIONS_SERVICE);
		assertTrue(restrictions.getApplicationRestrictions().isEmpty());
		assertFalse(restrictions.hasRestrictionsProvider());
	}

	public void testNoCredentialWithoutASecureLock() {
		assertNull(((KeyguardManager) service(Context.KEYGUARD_SERVICE)).createConfirmDeviceCredentialIntent("title", "text"));
	}

	public void testNoUsageStatsWithoutAccess() {
		UsageStatsManager usage = (UsageStatsManager) service(Context.USAGE_STATS_SERVICE);
		assertTrue(usage.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, 0, System.currentTimeMillis()).isEmpty());
	}
}
