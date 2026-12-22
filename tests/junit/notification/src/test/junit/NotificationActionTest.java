package test.junit;

import android.app.Notification;
import android.graphics.drawable.Icon;
import android.os.Bundle;

public class NotificationActionTest extends NotificationTestCase {
	private Notification.Action contextual() {
		Bundle extras = new Bundle();
		extras.putInt("k", 1);
		return new Notification.Action.Builder(icon(), "Ctx", intent).setContextual(true).setAuthenticationRequired(true)
		    .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY).setAllowGeneratedReplies(false).addExtras(extras).addExtras(null).build();
	}

	public void testOldConstructorHasDefaults() {
		Notification.Action action = new Notification.Action(PLAY, "Old", intent);
		assertEquals(PLAY, action.icon);
		assertEquals(Icon.TYPE_RESOURCE, action.getIcon().getType());
		assertEquals(PLAY, action.getIcon().getResId());
		assertEquals("", action.getIcon().getResPackage());
		assertSame(intent, action.actionIntent);
		assertTrue(action.getExtras().isEmpty());
		assertEquals(Notification.Action.SEMANTIC_ACTION_NONE, action.getSemanticAction());
		assertFalse(action.isContextual());
		assertFalse(action.isAuthenticationRequired());
		assertTrue(action.getAllowGeneratedReplies());
		assertNull(action.getRemoteInputs());
	}

	public void testActionWithoutValues() {
		Notification.Action action = new Notification.Action.Builder((Icon)null, null, null).build();
		assertEquals(0, action.icon);
		assertNull(action.getIcon());
		assertNull(action.title);
	}

	public void testBuilderFromAnActionDropsContextual() {
		Notification.Action action = contextual();
		Notification.Action copy = new Notification.Action.Builder(action).build();
		assertFalse(copy.isContextual());
		assertTrue(copy.isAuthenticationRequired());
		assertEquals(Notification.Action.SEMANTIC_ACTION_REPLY, copy.getSemanticAction());
		assertFalse(copy.getAllowGeneratedReplies());
		assertKeys(copy.getExtras(), "k");
		assertNotSame(action.getExtras(), copy.getExtras());
	}

	public void testCloneKeepsContextual() {
		Notification.Action action = contextual();
		Notification.Action copy = action.clone();
		assertTrue(copy.isContextual());
		assertTrue(copy.isAuthenticationRequired());
		assertNotSame(action.getExtras(), copy.getExtras());
	}

	public void testContextualActionNeedsIconAndIntent() {
		try {
			new Notification.Action.Builder((Icon)null, "x", intent).setContextual(true).build();
			fail();
		} catch (NullPointerException e) {
			assertEquals("Contextual Actions must contain a valid icon", e.getMessage());
		}
		try {
			new Notification.Action.Builder(icon(), "x", null).setContextual(true).build();
			fail();
		} catch (NullPointerException e) {
			assertEquals("Contextual Actions must contain a valid PendingIntent", e.getMessage());
		}
	}

	public void testNotificationSkipsNullActions() {
		Notification n = builder().addAction(null).addAction(PLAY, "Dep", intent).addAction(contextual()).build();
		assertEquals(2, n.actions.length);
		assertEquals("Dep", n.actions[0].title.toString());
		assertTrue(n.actions[0].getExtras().isEmpty());
	}

	public void testSetActionsReplacesTheActions() {
		Notification n = builder().addAction(contextual()).setActions(null, contextual(), contextual()).build();
		assertEquals(2, n.actions.length);
	}
}
