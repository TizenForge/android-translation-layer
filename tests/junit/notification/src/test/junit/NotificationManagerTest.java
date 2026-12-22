package test.junit;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationChannelGroup;
import android.app.NotificationManager;
import android.content.LocusId;
import android.os.Parcel;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;

public class NotificationManagerTest extends NotificationTestCase {
	private static final String CHANNEL = "manager";
	private static final String GROUP = "people";
	private NotificationManager manager;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		manager = (NotificationManager)getContext().getSystemService("notification");
		manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Manager", NotificationManager.IMPORTANCE_LOW));
	}

	@Override
	protected void tearDown() throws Exception {
		manager.cancelAll();
		assertActive(0);
		manager.deleteNotificationChannelGroup(GROUP);
		manager.deleteNotificationChannel(CHANNEL);
		super.tearDown();
	}

	private Notification.Builder posted() {
		return new Notification.Builder(getContext(), CHANNEL).setSmallIcon(PLAY).setContentTitle("title");
	}

	private void assertActive(int count) {
		long end = SystemClock.uptimeMillis() + 5000;
		while (manager.getActiveNotifications().length != count && SystemClock.uptimeMillis() < end)
			SystemClock.sleep(50);
		assertEquals(count, manager.getActiveNotifications().length);
	}

	public void testChannelKeepsItsFirstImportance() {
		manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Other name", NotificationManager.IMPORTANCE_HIGH));
		NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
		assertEquals("Other name", channel.getName().toString());
		assertEquals(NotificationManager.IMPORTANCE_LOW, channel.getImportance());
	}

	public void testChannelIsACopy() {
		manager.getNotificationChannel(CHANNEL).setDescription("changed");
		assertNull(manager.getNotificationChannel(CHANNEL).getDescription());
	}

	public void testDeletedChannelComesBackWithItsValues() {
		NotificationChannel channel = new NotificationChannel(CHANNEL, "Manager", NotificationManager.IMPORTANCE_LOW);
		channel.setDescription("first");
		manager.createNotificationChannel(channel);
		manager.deleteNotificationChannel(CHANNEL);
		assertNull(manager.getNotificationChannel(CHANNEL));
		manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Manager", NotificationManager.IMPORTANCE_HIGH));
		assertEquals(NotificationManager.IMPORTANCE_LOW, manager.getNotificationChannel(CHANNEL).getImportance());
	}

	public void testGroupHasItsChannels() {
		manager.createNotificationChannelGroup(new NotificationChannelGroup(GROUP, "People"));
		NotificationChannel member = new NotificationChannel("member", "Member", NotificationManager.IMPORTANCE_LOW);
		member.setGroup(GROUP);
		manager.createNotificationChannel(member);
		NotificationChannelGroup group = manager.getNotificationChannelGroup(GROUP);
		assertEquals(1, group.getChannels().size());
		assertEquals("member", group.getChannels().get(0).getId());
		manager.deleteNotificationChannelGroup(GROUP);
		assertNull(manager.getNotificationChannelGroup(GROUP));
		assertNull(manager.getNotificationChannel("member"));
	}

	public void testChannelOfAnUnknownGroupIsRefused() {
		NotificationChannel member = new NotificationChannel("lost", "Lost", NotificationManager.IMPORTANCE_LOW);
		member.setGroup("absent");
		try {
			manager.createNotificationChannel(member);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testNotificationWithoutSmallIconIsRefused() {
		try {
			manager.notify(1, new Notification.Builder(getContext(), CHANNEL).setContentTitle("title").build());
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testUnknownChannelShowsNothing() {
		manager.notify(1, new Notification.Builder(getContext(), "absent").setSmallIcon(PLAY).build());
		manager.notify(2, posted().build());
		assertActive(1);
		assertEquals(2, manager.getActiveNotifications()[0].getId());
	}

	public void testActiveNotificationHasItsValues() {
		manager.notify("tag", 7, posted().setGroup("g").build());
		assertActive(1);
		StatusBarNotification active = manager.getActiveNotifications()[0];
		assertEquals(7, active.getId());
		assertEquals("tag", active.getTag());
		assertEquals(getContext().getPackageName(), active.getPackageName());
		assertTrue(active.isClearable());
		assertTrue(active.isGroup());
		assertEquals("title", active.getNotification().extras.getCharSequence(Notification.EXTRA_TITLE).toString());
		manager.cancel(7);
		assertActive(1);
		manager.cancel("tag", 7);
		assertActive(0);
	}

	public void testGroupSummaryTakesItsChildrenAway() {
		manager.notify(1, posted().setGroup("g").setGroupSummary(true).build());
		manager.notify(2, posted().setGroup("g").build());
		manager.notify(3, posted().build());
		assertActive(3);
		manager.cancel(1);
		assertActive(1);
		assertEquals(3, manager.getActiveNotifications()[0].getId());
	}

	public void testTimeoutCancelsTheNotification() {
		manager.notify(1, posted().setTimeoutAfter(500).build());
		manager.notify(2, posted().build());
		assertActive(2);
		assertActive(1);
		assertEquals(2, manager.getActiveNotifications()[0].getId());
	}

	public void testDeletedChannelTakesItsNotificationsAway() {
		manager.notify(1, posted().build());
		assertActive(1);
		manager.deleteNotificationChannel(CHANNEL);
		assertActive(0);
	}

	public void testParcelKeepsActionsAndPublicVersion() {
		Notification.Action action = new Notification.Action.Builder(icon(), "act", intent)
		                                 .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY).setAllowGeneratedReplies(false).setContextual(true).build();
		Notification n = posted().addAction(action).setPublicVersion(builder().setContentTitle("pub").build()).setLocusId(new LocusId("locus"))
		                     .setBubbleMetadata(new Notification.BubbleMetadata.Builder(intent, icon()).setDesiredHeight(40).setAutoExpandBubble(true).build()).build();
		Parcel parcel = Parcel.obtain();
		n.writeToParcel(parcel, 0);
		parcel.setDataPosition(0);
		Notification copy = Notification.CREATOR.createFromParcel(parcel);
		parcel.recycle();
		assertEquals(1, copy.actions.length);
		assertEquals("act", copy.actions[0].title.toString());
		assertEquals(Notification.Action.SEMANTIC_ACTION_REPLY, copy.actions[0].getSemanticAction());
		assertFalse(copy.actions[0].getAllowGeneratedReplies());
		assertTrue(copy.actions[0].isContextual());
		assertEquals(intent, copy.actions[0].actionIntent);
		assertEquals(PLAY, copy.actions[0].getIcon().getResId());
		assertEquals("pub", copy.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString());
		assertEquals("locus", copy.getLocusId().getId());
		assertEquals(40, copy.getBubbleMetadata().getDesiredHeight());
		assertTrue(copy.getBubbleMetadata().getAutoExpandBubble());
	}
}
