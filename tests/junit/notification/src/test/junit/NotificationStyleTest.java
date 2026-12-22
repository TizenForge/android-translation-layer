package test.junit;

import android.app.Notification;
import android.graphics.Bitmap;
import android.media.session.MediaSession;
import java.util.Arrays;

public class NotificationStyleTest extends NotificationTestCase {
	private Notification styled(Notification.Style style) {
		return builder().setStyle(style).build();
	}

	private static void assertTemplate(String name, Notification n) {
		assertEquals("android.app.Notification$" + name, n.extras.getString(Notification.EXTRA_TEMPLATE));
	}

	public void testBigText() {
		Notification.Builder builder = builder();
		Notification.BigTextStyle style = new Notification.BigTextStyle(builder).bigText("big").setBigContentTitle("bigTitle").setSummaryText("summary");
		Notification n = builder.build();
		assertExtras(n, "android.bigText", "android.summaryText", "android.template", "android.title.big");
		assertTemplate("BigTextStyle", n);
		assertEquals("big", n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString());
		assertEquals("bigTitle", n.extras.getCharSequence(Notification.EXTRA_TITLE_BIG).toString());
		assertEquals("summary", n.extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT).toString());
		assertNotNull(style.build());
	}

	public void testInbox() {
		Notification n = styled(new Notification.InboxStyle().addLine("l1").addLine("l2").setBigContentTitle("inbox"));
		assertExtras(n, "android.template", "android.textLines", "android.title.big");
		assertEquals("[l1, l2]", Arrays.toString(n.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)));
	}

	public void testBigPicture() {
		Bitmap picture = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888);
		Notification n = styled(new Notification.BigPictureStyle().bigPicture(picture).bigLargeIcon((Bitmap)null).setContentDescription("desc").showBigPictureWhenCollapsed(true).setSummaryText("s"));
		assertExtras(n, "android.largeIcon.big", "android.picture", "android.pictureContentDescription", "android.pictureIcon", "android.showBigPictureWhenCollapsed", "android.summaryText", "android.template");
		assertEquals(10, ((Bitmap)n.extras.getParcelable(Notification.EXTRA_PICTURE)).getWidth());
		assertNull(n.extras.getParcelable(Notification.EXTRA_PICTURE_ICON));
		assertNull(n.extras.getParcelable(Notification.EXTRA_LARGE_ICON_BIG));
		assertTrue(n.extras.getBoolean(Notification.EXTRA_SHOW_BIG_PICTURE_WHEN_COLLAPSED));
	}

	public void testMediaSetsTheCategoryOnlyWhenItIsMissing() {
		Notification n = styled(new Notification.MediaStyle());
		assertExtras(n, "android.template");
		assertEquals(Notification.CATEGORY_TRANSPORT, n.category);
		assertEquals(Notification.CATEGORY_ALARM, builder().setCategory(Notification.CATEGORY_ALARM).setStyle(new Notification.MediaStyle()).build().category);
	}

	public void testMediaKeepsSessionAndCompactActions() {
		MediaSession session = new MediaSession(getContext(), "conf");
		Notification n = styled(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0, 1));
		session.release();
		assertTemplate("MediaStyle", n);
		assertSame(session.getSessionToken(), n.extras.getParcelable(Notification.EXTRA_MEDIA_SESSION));
		assertEquals("[0, 1]", Arrays.toString(n.extras.getIntArray(Notification.EXTRA_COMPACT_ACTIONS)));
	}

	public void testDecoratedMedia() {
		Notification n = styled(new Notification.DecoratedMediaCustomViewStyle().setShowActionsInCompactView(0));
		assertExtras(n, "android.compactActions", "android.template");
		assertTemplate("DecoratedMediaCustomViewStyle", n);
		assertEquals(Notification.CATEGORY_TRANSPORT, n.category);
	}

	public void testDecorated() {
		Notification n = styled(new Notification.DecoratedCustomViewStyle());
		assertExtras(n, "android.template");
		assertTemplate("DecoratedCustomViewStyle", n);
	}

	public void testStyleWithABuilderSetsItself() {
		Notification.Builder builder = builder();
		Notification.MediaStyle style = new Notification.MediaStyle(builder);
		assertSame(style, builder.getStyle());
		assertTemplate("MediaStyle", builder.build());
	}

	public void testNullRemovesTheStyle() {
		assertExtras(builder().setStyle(new Notification.BigTextStyle()).setStyle(null).build());
	}
}
