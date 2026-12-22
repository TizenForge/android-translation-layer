package android.atl;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;

/** The permission page of a screen capture. The TV gives an app no screen capture, so the page refuses as a user does. */
public final class AtlScreenCapture extends Activity {
	public static boolean handles(Intent intent) {
		return MediaProjectionManager.PERMISSION_ACTIVITY.equals(intent.getComponent());
	}

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		setResult(RESULT_CANCELED);
		finish();
	}
}
