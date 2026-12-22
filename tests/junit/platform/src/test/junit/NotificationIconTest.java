package test.junit;

import android.R;
import android.app.Notification;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.media.AudioManager;
import android.net.Uri;
import android.test.AndroidTestCase;
import android.widget.RemoteViews;

public class NotificationIconTest extends AndroidTestCase {
	private final Bitmap bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);

	private Notification.Builder builder() {
		return new Notification.Builder(getContext(), "channel");
	}

	private static void assertResource(int id, Icon icon) {
		assertEquals(Icon.TYPE_RESOURCE, icon.getType());
		assertEquals(id, icon.getResId());
	}

	public void testSmallIconOfAResourceIsAlsoTheOldIcon() {
		Notification n = builder().setSmallIcon(R.drawable.star_on, 3).build();
		assertResource(R.drawable.star_on, n.getSmallIcon());
		assertEquals(R.drawable.star_on, n.icon);
		assertEquals(3, n.iconLevel);
	}

	public void testSmallIconOfABitmapIsNotTheOldIcon() {
		Notification n = builder().setSmallIcon(Icon.createWithBitmap(bitmap)).build();
		assertEquals(Icon.TYPE_BITMAP, n.getSmallIcon().getType());
		assertEquals(0, n.icon);
	}

	public void testLargeIconIsABitmapOrAResource() {
		assertEquals(Icon.TYPE_BITMAP, builder().setLargeIcon(bitmap).build().getLargeIcon().getType());
		assertResource(R.drawable.star_off, builder().setLargeIcon(Icon.createWithResource(getContext(), R.drawable.star_off)).build().getLargeIcon());
	}

	public void testNotificationWithoutIcons() {
		Notification n = builder().build();
		assertNull(n.getSmallIcon());
		assertNull(n.getLargeIcon());
	}

	public void testSoundKeepsItsStream() {
		Uri sound = Uri.parse("content://x/y");
		Notification n = builder().setSound(sound, AudioManager.STREAM_ALARM).build();
		assertEquals(sound, n.sound);
		assertEquals(AudioManager.STREAM_ALARM, n.audioStreamType);
	}

	public void testActionsOfAnIconNumberKeepTheirOrder() {
		Notification n = builder().addAction(R.drawable.star_on, "a", null).addAction(0, "b", null).build();
		assertEquals(2, n.actions.length);
		assertEquals("a", n.actions[0].title);
		assertEquals("b", n.actions[1].title);
	}

	public void testCustomViewsAreKept() {
		RemoteViews views = new RemoteViews(getContext().getPackageName(), R.layout.simple_list_item_1);
		Notification n = builder().setCustomContentView(views).setCustomBigContentView(views).setCustomHeadsUpContentView(views).build();
		assertSame(views, n.contentView);
		assertSame(views, n.bigContentView);
		assertSame(views, n.headsUpContentView);
	}
}
