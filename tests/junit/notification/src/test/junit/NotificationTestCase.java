package test.junit;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.test.AndroidTestCase;
import java.util.Arrays;
import java.util.TreeSet;

public abstract class NotificationTestCase extends AndroidTestCase {
	static final int PLAY = android.R.drawable.ic_media_play;
	PendingIntent intent;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		intent = PendingIntent.getActivity(getContext(), 0, new Intent("test.junit.NONE"), PendingIntent.FLAG_IMMUTABLE);
	}

	Notification.Builder builder() {
		return new Notification.Builder(getContext(), "conf");
	}

	Icon icon() {
		return Icon.createWithResource(getContext(), PLAY);
	}

	static void assertKeys(Bundle bundle, String... keys) {
		assertEquals(new TreeSet<String>(Arrays.asList(keys)), new TreeSet<String>(bundle.keySet()));
	}

	static void assertExtras(Notification notification, String... keys) {
		TreeSet<String> all = new TreeSet<String>(Arrays.asList(keys));
		all.add("android.appInfo");
		all.add("android.reduced.images");
		assertEquals(all, new TreeSet<String>(notification.extras.keySet()));
	}
}
