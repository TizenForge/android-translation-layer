package test.junit;

import android.app.Notification;
import android.content.LocusId;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Bundle;
import java.util.Arrays;

public class NotificationTest extends NotificationTestCase {
	private static final String DEFAULT_TEXT = "Notification(channel=null shortcut=null contentView=null vibrate=null sound=null defaults=0x0 flags=0x0 color=0x00000000 vis=PRIVATE)";

	private static void assertDefaults(Notification n) {
		assertEquals(0, n.flags);
		assertEquals(0, n.defaults);
		assertEquals(Notification.PRIORITY_DEFAULT, n.priority);
		assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility);
		assertEquals(0, n.color);
		assertEquals(0, n.icon);
		assertEquals(-1, n.audioStreamType);
		assertEquals(Notification.AUDIO_ATTRIBUTES_DEFAULT, n.audioAttributes);
		assertNull(n.category);
		assertNull(n.getSmallIcon());
		assertNull(n.getLargeIcon());
		assertNull(n.getChannelId());
		assertNull(n.getShortcutId());
		assertNull(n.getSettingsText());
		assertNull(n.getGroup());
		assertNull(n.getSortKey());
		assertNull(n.getLocusId());
		assertNull(n.getBubbleMetadata());
		assertNull(n.contentIntent);
		assertNull(n.deleteIntent);
		assertNull(n.fullScreenIntent);
		assertNull(n.tickerText);
		assertNull(n.sound);
		assertNull(n.vibrate);
		assertNull(n.contentView);
		assertNull(n.publicVersion);
		assertNull(n.actions);
		assertEquals(0, n.getTimeoutAfter());
		assertEquals(Notification.BADGE_ICON_NONE, n.getBadgeIconType());
		assertEquals(Notification.GROUP_ALERT_ALL, n.getGroupAlertBehavior());
		assertTrue(n.getAllowSystemGeneratedContextualActions());
		assertEquals(DEFAULT_TEXT, n.toString());
	}

	private Notification.Builder full(Bundle extras) {
		char[] title = new char[2000];
		Arrays.fill(title, 'a');
		return builder().setExtras(extras).setContentTitle(new String(title)).setColor(0x123456)
		    .setLights(0xff00ff00, 100, 200).setDefaults(Notification.DEFAULT_LIGHTS).setTimeoutAfter(5000)
		    .setShortcutId("sc").setLocusId(new LocusId("locus")).setSettingsText("settings")
		    .setBadgeIconType(Notification.BADGE_ICON_SMALL).setGroup("g").setSortKey("s").setGroupSummary(true)
		    .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN).setOngoing(true).setAutoCancel(true)
		    .setLocalOnly(true).setOnlyAlertOnce(true).setFullScreenIntent(intent, true).setDeleteIntent(intent)
		    .setTicker("tick").setNumber(3).setSmallIcon(PLAY, 4).setUsesChronometer(true).setChronometerCountDown(true)
		    .setColorized(true).setSubText("sub").setRemoteInputHistory(new CharSequence[] {"a", "b"})
		    .setSound(Uri.parse("content://conf/sound"), Notification.AUDIO_ATTRIBUTES_DEFAULT).setVibrate(new long[] {1, 2})
		    .setVisibility(Notification.VISIBILITY_SECRET).setAllowSystemGeneratedContextualActions(false).setChannelId("other")
		    .addPerson("tel:123").setCategory(Notification.CATEGORY_CALL).setPriority(Notification.PRIORITY_MAX);
	}

	public void testNewNotificationHasDefaults() {
		Notification fresh = new Notification();
		assertDefaults(fresh);
		assertTrue(fresh.extras.isEmpty());
	}

	public void testBuilderWithoutValuesMakesDefaults() {
		Notification built = new Notification.Builder(getContext()).build();
		assertDefaults(built);
		assertTrue(built.when != 0);
		assertExtras(built);
		ApplicationInfo app = built.extras.getParcelable("android.appInfo");
		assertEquals(getContext().getPackageName(), app.packageName);
	}

	public void testBuilderSetsTheFields() {
		Notification n = full(new Bundle()).build();
		assertEquals(0x39b, n.flags);
		assertEquals(Notification.DEFAULT_LIGHTS, n.defaults);
		assertEquals(Notification.PRIORITY_MAX, n.priority);
		assertEquals(Notification.VISIBILITY_SECRET, n.visibility);
		assertEquals(Notification.CATEGORY_CALL, n.category);
		assertEquals(0xff123456, n.color);
		assertEquals(3, n.number);
		assertEquals(PLAY, n.icon);
		assertEquals(4, n.iconLevel);
		assertEquals(PLAY, n.getSmallIcon().getResId());
		assertEquals(getContext().getPackageName(), n.getSmallIcon().getResPackage());
		assertEquals("other", n.getChannelId());
		assertEquals("sc", n.getShortcutId());
		assertEquals("locus", n.getLocusId().getId());
		assertEquals(5000, n.getTimeoutAfter());
		assertEquals(Notification.BADGE_ICON_SMALL, n.getBadgeIconType());
		assertEquals("settings", n.getSettingsText());
		assertEquals(Notification.GROUP_ALERT_CHILDREN, n.getGroupAlertBehavior());
		assertEquals("g", n.getGroup());
		assertEquals("s", n.getSortKey());
		assertFalse(n.getAllowSystemGeneratedContextualActions());
		assertSame(intent, n.deleteIntent);
		assertSame(intent, n.fullScreenIntent);
		assertNull(n.contentIntent);
		assertEquals("tick", n.tickerText.toString());
		assertEquals(Uri.parse("content://conf/sound"), n.sound);
		assertEquals("[1, 2]", Arrays.toString(n.vibrate));
		assertEquals(0xff00ff00, n.ledARGB);
		assertEquals(100, n.ledOnMS);
		assertEquals(200, n.ledOffMS);
	}

	public void testBuilderSetsTheExtras() {
		Bundle user = new Bundle();
		user.putString(Notification.EXTRA_TITLE, "user");
		user.putString("conf.user", "u");
		Bundle more = new Bundle();
		more.putInt("conf.more", 2);
		Notification.Builder builder = full(user).addExtras(null).addExtras(more);
		assertSame(user, builder.getExtras());
		assertKeys(user, "android.title", "conf.more", "conf.user");
		Bundle extras = builder.build().extras;
		assertEquals("u", extras.getString("conf.user"));
		assertEquals(2, extras.getInt("conf.more"));
		assertEquals(1024, extras.getCharSequence(Notification.EXTRA_TITLE).length());
		assertEquals("sub", extras.getCharSequence(Notification.EXTRA_SUB_TEXT).toString());
		assertEquals("[a, b]", Arrays.toString(extras.getCharSequenceArray(Notification.EXTRA_REMOTE_INPUT_HISTORY)));
		assertEquals(1, extras.getParcelableArrayList(Notification.EXTRA_PEOPLE_LIST).size());
		assertTrue(extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER));
		assertTrue(extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN));
		assertTrue(extras.getBoolean(Notification.EXTRA_COLORIZED));
	}

	public void testTextDescribesTheNotification() {
		assertEquals("Notification(channel=other shortcut=sc contentView=null vibrate=[1,2] sound=content://conf/sound tick defaults=0x4 flags=0x39b color=0xff123456 category=call groupKey=g sortKey=s vis=SECRET publicVersion=Notification(channel=conf shortcut=null contentView=null vibrate=null sound=null defaults=0x0 flags=0x0 color=0x00000000 vis=PRIVATE) locusId=LocusId[5_chars])",
		             full(new Bundle()).setPublicVersion(builder().build()).build().toString());
	}

	public void testPublicVersionIsACopy() {
		Notification visible = builder().setContentTitle("pub").build();
		Notification n = builder().setPublicVersion(visible).build();
		assertNotSame(visible, n.publicVersion);
		assertEquals("pub", n.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString());
	}

	public void testBuilderReturnsTheSameNotification() {
		Notification.Builder builder = builder();
		assertSame(builder.build(), builder.build());
	}

	public void testCloneCopiesTheExtras() {
		Notification n = full(new Bundle()).build();
		Notification copy = n.clone();
		assertNotSame(n, copy);
		assertNotSame(n.extras, copy.extras);
		assertEquals(n.extras.keySet(), copy.extras.keySet());
		assertEquals(0x39b, copy.flags);
		assertEquals("other", copy.getChannelId());
		assertEquals(n.toString(), copy.toString());
	}

	public void testRecoveredBuilderKeepsTheNotification() {
		Notification.Builder recovered = Notification.Builder.recoverBuilder(getContext(), full(new Bundle()).build());
		assertNull(recovered.getStyle());
		assertTrue(recovered.getExtras().isEmpty());
	}

	public void testOldConstructorKeepsIconTickerAndTime() {
		Notification old = new Notification(PLAY, "tick", 42);
		assertEquals(PLAY, old.icon);
		assertEquals("tick", old.tickerText.toString());
		assertEquals(42, old.when);
		assertNull(old.getSmallIcon());
	}

	public void testLargeIconIsScaledToItsPlace() {
		int size = getContext().getResources().getDimensionPixelSize(getContext().getResources().getIdentifier("notification_right_icon_size", "dimen", "android"));
		Notification n = builder().setLargeIcon(Icon.createWithBitmap(Bitmap.createBitmap(size * 2, size, Bitmap.Config.ARGB_8888))).build();
		Bitmap scaled = ((BitmapDrawable)n.getLargeIcon().loadDrawable(getContext())).getBitmap();
		assertEquals(size, scaled.getWidth());
		assertEquals(size / 2, scaled.getHeight());
		assertNull(n.largeIcon);
		assertTrue(n.extras.containsKey(Notification.EXTRA_LARGE_ICON));
	}

	public void testValuesOfACompatLibrary() {
		Notification n = builder().setSmallIcon(PLAY).setOnlyAlertOnce(true).setContentTitle("Title").setContentText("Text")
		                     .setContentInfo(null).setSubText(null).setProgress(0, 0, false).setUsesChronometer(false).setShowWhen(false)
		                     .setRemoteInputHistory(null).setContentIntent(intent).setVisibility(Notification.VISIBILITY_PUBLIC)
		                     .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE).build();
		assertEquals(Notification.FLAG_ONLY_ALERT_ONCE, n.flags);
		assertSame(intent, n.contentIntent);
		assertExtras(n, "android.infoText", "android.progress", "android.progressIndeterminate", "android.progressMax", "android.remoteInputHistory",
		             "android.showChronometer", "android.showWhen", "android.subText", "android.text", "android.title");
	}
}
