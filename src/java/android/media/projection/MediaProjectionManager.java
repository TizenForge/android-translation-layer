package android.media.projection;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

/** The TV gives an app no screen capture, so the permission activity always refuses and no projection exists. */
public final class MediaProjectionManager {
	/** @hide */
	public static final ComponentName PERMISSION_ACTIVITY = new ComponentName("com.android.systemui", "com.android.systemui.media.MediaProjectionPermissionActivity");

	/** @hide */
	public MediaProjectionManager(Context context) {}

	public Intent createScreenCaptureIntent() {
		return new Intent().setComponent(PERMISSION_ACTIVITY);
	}

	public MediaProjection getMediaProjection(int resultCode, Intent resultData) {
		return null;
	}
}
