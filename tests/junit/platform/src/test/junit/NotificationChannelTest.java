package test.junit;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.test.AndroidTestCase;

public class NotificationChannelTest extends AndroidTestCase {
	public void testBubblesNeedPermissionOfTheChannel() {
		NotificationChannel channel = new NotificationChannel("a", "A", NotificationManager.IMPORTANCE_LOW);
		assertFalse(channel.canBubble());
		channel.setAllowBubbles(true);
		assertTrue(channel.canBubble());
		channel.setAllowBubbles(false);
		assertFalse(channel.canBubble());
	}
}
