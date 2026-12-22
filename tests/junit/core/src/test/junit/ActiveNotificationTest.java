package test.junit;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.test.InstrumentationTestCase;

import java.util.TreeSet;

public class ActiveNotificationTest extends InstrumentationTestCase {
	private NotificationManager manager;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		manager = getInstrumentation().getTargetContext().getSystemService(NotificationManager.class);
		manager.createNotificationChannel(new NotificationChannel("channel", "Channel", NotificationManager.IMPORTANCE_LOW));
	}

	@Override
	protected void tearDown() throws Exception {
		manager.cancelAll();
		super.tearDown();
	}

	private void post(String tag, int id, String title) {
		Notification notification = new Notification.Builder(getInstrumentation().getTargetContext(), "channel").setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(title).build();
		manager.notify(tag, id, notification);
	}

	private String active() {
		TreeSet<String> rows = new TreeSet<String>();
		for (StatusBarNotification active : manager.getActiveNotifications())
			rows.add(active.getId() + "/" + active.getTag() + "/" + active.getNotification().extras.getString(Notification.EXTRA_TITLE));
		return rows.toString();
	}

	private void waitForActive(String rows) {
		long end = SystemClock.uptimeMillis() + 10000;
		while (!active().equals(rows) && SystemClock.uptimeMillis() < end)
			SystemClock.sleep(50);
		assertEquals(rows, active());
	}

	public void testPostedNotificationsAreActiveUntilCancel() {
		post(null, 1, "One");
		post("tag", 2, "Two");
		waitForActive("[1/null/One, 2/tag/Two]");
		post(null, 1, "New");
		waitForActive("[1/null/New, 2/tag/Two]");
		manager.cancel(2);
		manager.cancel(1);
		waitForActive("[2/tag/Two]");
		manager.cancel("tag", 2);
		waitForActive("[]");
	}

	public void testCancelAll() {
		post(null, 1, "One");
		post("tag", 2, "Two");
		waitForActive("[1/null/One, 2/tag/Two]");
		manager.cancelAll();
		waitForActive("[]");
	}
}
