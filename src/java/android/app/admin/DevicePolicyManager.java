package android.app.admin;

import android.content.ComponentName;
import java.util.List;

// No app administers the TV through Android.
public class DevicePolicyManager {

	public List<ComponentName> getActiveAdmins() {
		return null;
	}

	public boolean isAdminActive(ComponentName admin) {
		return false;
	}

	public boolean isDeviceOwnerApp(String packageName) {
		return false;
	}

	public boolean isProfileOwnerApp(String packageName) {
		return false;
	}

	public void lockNow() {
		throw new SecurityException("No active admin");
	}

	public void startManagedQuickContact(String actualLookupKey, long actualContactId, boolean isContactIdIgnored, long directoryId, android.content.Intent originalIntent) {}
}
