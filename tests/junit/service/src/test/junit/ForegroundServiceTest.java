package test.junit;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.service.notification.StatusBarNotification;
import android.test.InstrumentationTestCase;

public class ForegroundServiceTest extends InstrumentationTestCase {
	private static final int FOREGROUND = Notification.FLAG_FOREGROUND_SERVICE | Notification.FLAG_ONGOING_EVENT | Notification.FLAG_NO_CLEAR;

	public static class MediaService extends Service {
		static volatile MediaService current;

		@Override
		public int onStartCommand(Intent intent, int flags, int startId) {
			current = this;
			return START_NOT_STICKY;
		}

		@Override
		public IBinder onBind(Intent intent) {
			return null;
		}

		@Override
		public void onDestroy() {
			current = null;
			super.onDestroy();
		}
	}

	private Context context;
	private NotificationManager manager;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		manager = (NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
		manager.createNotificationChannel(new NotificationChannel("conf", "Conf", NotificationManager.IMPORTANCE_LOW));
		context.startService(new Intent(context, MediaService.class));
		new Condition() {
			@Override
			boolean met() {
				return MediaService.current != null;
			}
		}.await();
	}

	@Override
	protected void tearDown() throws Exception {
		stopService();
		manager.cancelAll();
		super.tearDown();
	}

	private void stopService() {
		context.stopService(new Intent(context, MediaService.class));
		new Condition() {
			@Override
			boolean met() {
				return MediaService.current == null;
			}
		}.await();
	}

	private Notification notification(String title) {
		return new Notification.Builder(context, "conf").setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(title).build();
	}

	private StatusBarNotification find(int id) {
		for (StatusBarNotification active : manager.getActiveNotifications()) {
			if (active.getId() == id)
				return active;
		}
		return null;
	}

	private String describe(int id) {
		StatusBarNotification active = find(id);
		if (active == null)
			return "none";
		Notification notification = active.getNotification();
		return notification.extras.getCharSequence(Notification.EXTRA_TITLE) + ":" + (notification.flags & FOREGROUND);
	}

	private void awaitActive(final int id, String title, int flags) {
		final String expected = title + ":" + flags;
		new Condition() {
			@Override
			boolean met() {
				return expected.equals(describe(id));
			}
		}.metInTime();
		assertEquals(expected, describe(id));
	}

	private void awaitGone(final int id) {
		new Condition() {
			@Override
			boolean met() {
				return find(id) == null;
			}
		}.await();
	}

	public void testForegroundNotificationCannotBeCancelled() {
		Notification notification = notification("A");
		MediaService.current.startForeground(11, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
		awaitActive(11, "A", FOREGROUND);
		assertEquals(0, notification.flags);
		manager.cancel(11);
		manager.cancelAll();
		manager.notify(12, notification("B"));
		awaitActive(12, "B", 0);
		awaitActive(11, "A", FOREGROUND);
	}

	public void testTypeMustBeInTheManifest() {
		MediaService.current.startForeground(11, notification("A"));
		awaitActive(11, "A", FOREGROUND);
		try {
			MediaService.current.startForeground(11, notification("A2"), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
			fail();
		} catch (IllegalArgumentException e) {
			assertEquals("foregroundServiceType 0x00000008 is not a subset of foregroundServiceType attribute 0x00000002 in service element of manifest file", e.getMessage());
		}
		awaitActive(11, "A", FOREGROUND);
	}

	public void testKeptNotificationGoesWithTheService() {
		MediaService.current.startForeground(11, notification("A"));
		awaitActive(11, "A", FOREGROUND);
		MediaService.current.stopForeground(false);
		awaitActive(11, "A", 0);
		stopService();
		awaitGone(11);
	}

	public void testDetachedNotificationStaysAfterTheService() {
		MediaService.current.startForeground(12, notification("B"), ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST);
		awaitActive(12, "B", FOREGROUND);
		MediaService.current.stopForeground(Service.STOP_FOREGROUND_DETACH);
		awaitActive(12, "B", 0);
		stopService();
		getInstrumentation().waitForIdleSync();
		awaitActive(12, "B", 0);
		manager.cancel(12);
		awaitGone(12);
	}

	public void testStopForegroundRemovesTheNotification() {
		MediaService.current.startForeground(13, notification("C"));
		awaitActive(13, "C", FOREGROUND);
		MediaService.current.stopForeground(true);
		awaitGone(13);
	}

	public void testNewIdReplacesTheOldNotification() {
		MediaService.current.startForeground(14, notification("D"));
		awaitActive(14, "D", FOREGROUND);
		MediaService.current.startForeground(15, notification("E"));
		awaitActive(15, "E", FOREGROUND);
		awaitGone(14);
	}

	public void testNotifyChangesTheForegroundNotification() {
		MediaService.current.startForeground(15, notification("E"));
		awaitActive(15, "E", FOREGROUND);
		manager.notify(15, notification("E2"));
		awaitActive(15, "E2", FOREGROUND);
		stopService();
		awaitGone(15);
	}

	public void testPlainNotification() {
		manager.notify(16, notification("F"));
		awaitActive(16, "F", 0);
		manager.cancel(16);
		awaitGone(16);
	}
}
