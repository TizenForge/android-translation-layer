package android.app.backup;

import android.content.Context;

/**
 * ATL has no backup service, so a change of the app data starts no backup.
 */
public class BackupManager {
	public BackupManager(Context context) {
	}

	public void dataChanged() {}

	public static void dataChanged(String packageName) {}
}
