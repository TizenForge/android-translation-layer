package test.junit;

import android.app.Notification;

public class BubbleMetadataTest extends NotificationTestCase {
	private static final int SIZE = android.R.dimen.app_icon_size;

	private Notification.BubbleMetadata.Builder bubble() {
		return new Notification.BubbleMetadata.Builder(intent, icon());
	}

	private static Notification.BubbleMetadata.Builder shortcut() {
		return new Notification.BubbleMetadata.Builder("sc");
	}

	private static void assertMissing(String message, Runnable action) {
		try {
			action.run();
		} catch (NullPointerException e) {
			assertEquals(message, e.getMessage());
			return;
		}
		fail(message);
	}

	public void testIntentBubble() {
		Notification.BubbleMetadata data = bubble().setDesiredHeight(-5).setAutoExpandBubble(true).setSuppressNotification(true).setDeleteIntent(intent).build();
		assertSame(intent, data.getIntent());
		assertEquals(PLAY, data.getIcon().getResId());
		assertSame(intent, data.getDeleteIntent());
		assertEquals(0, data.getDesiredHeight());
		assertEquals(0, data.getDesiredHeightResId());
		assertTrue(data.getAutoExpandBubble());
		assertTrue(data.isNotificationSuppressed());
		assertNull(data.getShortcutId());
	}

	public void testLastHeightWins() {
		Notification.BubbleMetadata resource = bubble().setDesiredHeight(120).setDesiredHeightResId(SIZE).build();
		assertEquals(0, resource.getDesiredHeight());
		assertEquals(SIZE, resource.getDesiredHeightResId());
		Notification.BubbleMetadata pixels = bubble().setDesiredHeightResId(SIZE).setDesiredHeight(77).build();
		assertEquals(77, pixels.getDesiredHeight());
		assertEquals(0, pixels.getDesiredHeightResId());
	}

	public void testShortcutBubble() {
		Notification.BubbleMetadata data = shortcut().setAutoExpandBubble(true).setAutoExpandBubble(false).build();
		assertEquals("sc", data.getShortcutId());
		assertNull(data.getIntent());
		assertNull(data.getIcon());
		assertFalse(data.getAutoExpandBubble());
	}

	public void testShortcutBubbleRefusesIntentAndIcon() {
		String message = "Created as a shortcut bubble, cannot set %s. Consider using BubbleMetadata.Builder(PendingIntent,Icon) instead.";
		try {
			shortcut().setIntent(intent);
			fail();
		} catch (IllegalStateException e) {
			assertEquals(String.format(message, "a PendingIntent"), e.getMessage());
		}
		try {
			shortcut().setIcon(icon());
			fail();
		} catch (IllegalStateException e) {
			assertEquals(String.format(message, "an Icon"), e.getMessage());
		}
	}

	public void testMissingValues() {
		assertMissing("Bubble requires a non-null shortcut id", new Runnable() {
			@Override
			public void run() {
				new Notification.BubbleMetadata.Builder("");
			}
		});
		assertMissing("Must supply pending intent or shortcut to bubble", new Runnable() {
			@Override
			public void run() {
				new Notification.BubbleMetadata.Builder().build();
			}
		});
		assertMissing("Must supply an icon or shortcut for the bubble", new Runnable() {
			@Override
			public void run() {
				new Notification.BubbleMetadata.Builder().setIntent(intent).build();
			}
		});
		assertMissing("Bubble requires non-null pending intent", new Runnable() {
			@Override
			public void run() {
				new Notification.BubbleMetadata.Builder(null, icon());
			}
		});
		assertMissing("Bubbles require non-null icon", new Runnable() {
			@Override
			public void run() {
				new Notification.BubbleMetadata.Builder(intent, null);
			}
		});
	}

	public void testNotificationKeepsTheBubble() {
		Notification.BubbleMetadata data = bubble().build();
		Notification n = builder().setBubbleMetadata(data).build();
		assertSame(data, n.getBubbleMetadata());
		assertEquals(0, n.flags);
		assertExtras(n);
	}

	public void testShortcutOfBubbleAndNotificationMustMatch() {
		Notification.BubbleMetadata data = shortcut().build();
		assertEquals("sc", builder().setShortcutId("sc").setBubbleMetadata(data).build().getShortcutId());
		try {
			builder().setShortcutId("other").setBubbleMetadata(data).build();
			fail();
		} catch (IllegalArgumentException e) {
			assertEquals("Notification and BubbleMetadata shortcut id's don't match, notification: other vs bubble: sc", e.getMessage());
		}
	}
}
