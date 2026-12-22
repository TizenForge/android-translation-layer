package android.content.pm;

import java.util.Collections;
import java.util.List;

public class ShortcutManager {
	// the AOSP ShortcutService defaults
	private static final int MAX_ICON_DP = 96;

	public void removeAllDynamicShortcuts() {
	}

	public List getShortcuts(int matchFlags) {
		return Collections.emptyList();
	}

	// published shortcuts are a launcher concept that has no equivalent outside AOSP
	public List<ShortcutInfo> getDynamicShortcuts() {
		return Collections.emptyList();
	}

	public void removeLongLivedShortcuts(List<String> shortcutIds) {
	}

	public void reportShortcutUsed(String shortcutId) {
	}

	public boolean setDynamicShortcuts(List<ShortcutInfo> shortcutInfoList) {
		return true;
	}

	// no launcher shows shortcuts, so updates succeed without effect
	public boolean addDynamicShortcuts(java.util.List a0) { return true; }
	public android.content.Intent createShortcutResultIntent(android.content.pm.ShortcutInfo a0) { return new android.content.Intent(); }
	public void disableShortcuts(java.util.List a0, java.lang.CharSequence a1) {}
	public void enableShortcuts(java.util.List a0) {}
	public int getIconMaxHeight() { return getIconMaxWidth(); }
	public int getIconMaxWidth() {
		return (int)(MAX_ICON_DP * android.content.res.Resources.getSystem().getDisplayMetrics().density + .5f);
	}
	public java.util.List getManifestShortcuts() { return Collections.emptyList(); }
	public int getMaxShortcutCountPerActivity() { return 15; }
	public java.util.List getPinnedShortcuts() { return Collections.emptyList(); }
	public boolean isRateLimitingActive() { return false; }
	public boolean isRequestPinShortcutSupported() { return false; }
	public void pushDynamicShortcut(android.content.pm.ShortcutInfo a0) {}
	public void removeDynamicShortcuts(java.util.List a0) {}
	public boolean requestPinShortcut(android.content.pm.ShortcutInfo a0, android.content.IntentSender a1) { return false; }
	public boolean updateShortcuts(java.util.List a0) { return true; }
}
