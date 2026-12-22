package test.junit;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.test.InstrumentationTestCase;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class NotificationListenerTest extends InstrumentationTestCase {
	private static final String CHANNEL = "badge";

	public static class Listener extends NotificationListenerService {
		static volatile Listener connected;
		static final List<String> events = new CopyOnWriteArrayList<>();

		@Override
		public void onListenerConnected() {
			connected = this;
		}

		@Override
		public void onListenerDisconnected() {
			connected = null;
		}

		private boolean own(StatusBarNotification sbn) {
			return sbn.getPackageName().equals(getPackageName());
		}

		@Override
		public void onNotificationPosted(StatusBarNotification sbn, RankingMap map) {
			if (!own(sbn))
				return;
			Ranking ranking = new Ranking();
			boolean ranked = map.getRanking(sbn.getKey(), ranking);
			events.add("posted " + sbn.getId() + " " + ranked + " " + ranking.canShowBadge() + " " + ranking.getChannel().getId());
		}

		@Override
		public void onNotificationRemoved(StatusBarNotification sbn, RankingMap map, int reason) {
			if (own(sbn))
				events.add("removed " + sbn.getId() + " " + reason);
		}
	}

	private Context context;
	private NotificationManager manager;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getContext();
		manager = (NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
		manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Badge", NotificationManager.IMPORTANCE_LOW));
		Listener.events.clear();
		Access.allowListener(getInstrumentation(), Listener.class, true);
		assertTrue("connected", Access.waitFor(new Access.Condition() {
			@Override
			public boolean met() {
				return Listener.connected != null;
			}
		}));
	}

	@Override
	protected void tearDown() throws Exception {
		manager.cancelAll();
		Access.allowListener(getInstrumentation(), Listener.class, false);
		assertTrue("disconnected", Access.waitFor(new Access.Condition() {
			@Override
			public boolean met() {
				return Listener.connected == null;
			}
		}));
		super.tearDown();
	}

	private void post(int id, boolean ongoing) {
		int seen = Listener.events.size();
		manager.notify(id, new Notification.Builder(context, CHANNEL).setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("title").setOngoing(ongoing).build());
		assertTrue(Access.waitFor(new Access.Condition() {
			@Override
			public boolean met() {
				return Listener.events.size() > seen;
			}
		}));
	}

	public void testAccessIsGranted() {
		assertTrue(manager.isNotificationListenerAccessGranted(new ComponentName(context, Listener.class)));
	}

	public void testPostAndCancel() {
		post(7, false);
		assertEquals("posted 7 true true badge", Listener.events.get(0));
		manager.cancel(7);
		assertTrue(Access.waitFor(new Access.Condition() {
			@Override
			public boolean met() {
				return Listener.events.size() == 2;
			}
		}));
		assertEquals("removed 7 " + NotificationListenerService.REASON_APP_CANCEL, Listener.events.get(1));
	}

	public void testListenerCancelsOnlyAClearableNotification() {
		post(8, true);
		post(9, false);
		Listener.connected.cancelNotifications(new String[] {key(8), key(9)});
		assertTrue(Access.waitFor(new Access.Condition() {
			@Override
			public boolean met() {
				return Listener.events.size() == 3;
			}
		}));
		assertEquals("removed 9 " + NotificationListenerService.REASON_LISTENER_CANCEL, Listener.events.get(2));
		assertNotNull(key(8));
	}

	private String key(int id) {
		for (StatusBarNotification sbn : Listener.connected.getActiveNotifications()) {
			if (sbn.getPackageName().equals(context.getPackageName()) && sbn.getId() == id)
				return sbn.getKey();
		}
		return null;
	}

	public void testListenerGetsTheActiveSessions() {
		MediaSessionManager sessions = (MediaSessionManager)context.getSystemService(Context.MEDIA_SESSION_SERVICE);
		ComponentName listener = new ComponentName(context, Listener.class);
		MediaSession session = new MediaSession(context, "listener");
		assertEquals(0, own(sessions.getActiveSessions(listener)));
		session.setActive(true);
		assertTrue(Access.waitFor(new Access.Condition() {
			@Override
			public boolean met() {
				return own(sessions.getActiveSessions(listener)) == 1;
			}
		}));
		session.release();
		assertTrue(Access.waitFor(new Access.Condition() {
			@Override
			public boolean met() {
				return own(sessions.getActiveSessions(listener)) == 0;
			}
		}));
	}

	private int own(List<MediaController> controllers) {
		int count = 0;
		for (MediaController controller : controllers) {
			if (controller.getPackageName().equals(context.getPackageName()))
				count++;
		}
		return count;
	}
}
