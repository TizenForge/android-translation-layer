package test.junit;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

// On the desktop build, actions.txt presses the second button, presses the first button and dismisses the popup at fixed times.
// The emulator has no popups of the TV, so the test does nothing there.
public class NotificationPopupTest extends InstrumentationTestCase {
	private static final int WAIT_MILLIS = 40000;

	private final List<String> received = Collections.synchronizedList(new ArrayList<String>());
	private Context context;
	private NotificationManager manager;

	private static boolean hasPopups() {
		try {
			Class.forName("android.app.AtlNotificationPopups");
			return true;
		} catch (ClassNotFoundException e) {
			return false;
		}
	}

	private PendingIntent intent(String action) {
		return PendingIntent.getBroadcast(context, 0, new Intent("test.junit." + action).setPackage(context.getPackageName()), PendingIntent.FLAG_IMMUTABLE);
	}

	private void post(String channel, int id, String title) {
		Notification.Action action = new Notification.Action.Builder(null, "Act", intent("ACT")).build();
		Notification notification = new Notification.Builder(context, channel).setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(title).setContentText("Text").setContentIntent(intent("OPEN")).setDeleteIntent(intent("DELETE")).setAutoCancel(true).addAction(action).build();
		manager.notify(id, notification);
	}

	private void waitFor(int active, String... expected) {
		long end = SystemClock.uptimeMillis() + WAIT_MILLIS;
		while ((received.size() < expected.length || manager.getActiveNotifications().length != active) && SystemClock.uptimeMillis() < end)
			SystemClock.sleep(20);
		assertEquals(Arrays.asList(expected), new ArrayList<String>(received));
		assertEquals(active, manager.getActiveNotifications().length);
	}

	public void testPopupEventsReachTheApp() {
		if (!hasPopups())
			return;
		context = getInstrumentation().getTargetContext();
		manager = context.getSystemService(NotificationManager.class);
		manager.createNotificationChannel(new NotificationChannel("alert", "Alert", NotificationManager.IMPORTANCE_DEFAULT));
		manager.createNotificationChannel(new NotificationChannel("silent", "Silent", NotificationManager.IMPORTANCE_LOW));
		BroadcastReceiver receiver = new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				received.add(intent.getAction().substring("test.junit.".length()));
			}
		};
		IntentFilter filter = new IntentFilter("test.junit.ACT");
		filter.addAction("test.junit.OPEN");
		filter.addAction("test.junit.DELETE");
		context.registerReceiver(receiver, filter);
		try {
			post("alert", 1, "One");
			// The silent notification has no popup, so the events go to the first one.
			post("silent", 2, "Silent");
			waitFor(2, "ACT");
			// A changed text alerts again, and the content intent cancels the notification.
			post("alert", 1, "Two");
			waitFor(1, "ACT", "OPEN");
			post("alert", 3, "Three");
			waitFor(1, "ACT", "OPEN", "DELETE");
		} finally {
			context.unregisterReceiver(receiver);
			manager.cancelAll();
		}
	}
}
