package test.junit;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.test.AndroidTestCase;

public class UnknownUriTest extends AndroidTestCase {
	public void testUriWithoutAnAppHasNoActivity() {
		Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("atltvconf://open/x")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		try {
			getContext().startActivity(intent);
		} catch (ActivityNotFoundException e) {
			assertTrue(e.getMessage().startsWith("No Activity found to handle Intent"));
			return;
		}
		fail();
	}

	public void testAppDetailsSettingsHasAnActivity() {
		Intent intent = new Intent("android.settings.APPLICATION_DETAILS_SETTINGS", Uri.parse("package:" + getContext().getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		getContext().startActivity(intent);
	}
}
