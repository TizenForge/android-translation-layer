package test.junit;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Person;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;
import android.test.InstrumentationTestCase;

public class NotificationTest extends InstrumentationTestCase {
	private Notification.Builder builder() {
		return new Notification.Builder(getInstrumentation().getTargetContext(), "channel").setSmallIcon(android.R.drawable.ic_dialog_info);
	}

	private PendingIntent intent(int code) {
		return PendingIntent.getBroadcast(getInstrumentation().getTargetContext(), code, new Intent("test.junit.CALL"), PendingIntent.FLAG_IMMUTABLE);
	}

	private Person person(String name) {
		return new Person.Builder().setName(name).build();
	}

	public void testMessage() {
		Notification.MessagingStyle.Message message = new Notification.MessagingStyle.Message("hello", 42, person("Ann"));
		message.setData("image/png", Uri.parse("content://test/1"));
		assertEquals("hello", message.getText().toString());
		assertEquals(42, message.getTimestamp());
		assertEquals("Ann", message.getSender().toString());
		assertEquals("image/png", message.getDataMimeType());
		assertEquals("content://test/1", message.getDataUri().toString());
		assertNull(new Notification.MessagingStyle.Message("hi", 1, (CharSequence)null).getSender());
	}

	public void testMessagingStyle() {
		Notification.MessagingStyle style = new Notification.MessagingStyle(person("Me"));
		style.setConversationTitle("Team").setGroupConversation(true);
		style.addMessage(new Notification.MessagingStyle.Message("first", 1, "Ann"));
		style.addMessage(new Notification.MessagingStyle.Message("second", 2, (CharSequence)null));
		style.addHistoricMessage(new Notification.MessagingStyle.Message("old", 0, "Bob"));
		assertEquals("Me", style.getUserDisplayName().toString());
		assertEquals("Team", style.getConversationTitle().toString());
		assertTrue(style.isGroupConversation());
		assertEquals(2, style.getMessages().size());
		assertEquals(1, style.getHistoricMessages().size());
	}

	public void testMessagingStyleLimit() {
		Notification.MessagingStyle style = new Notification.MessagingStyle("Me");
		for (int i = 0; i < 30; i++)
			style.addMessage(new Notification.MessagingStyle.Message("m" + i, i, "Ann"));
		assertEquals(Notification.MessagingStyle.MAXIMUM_RETAINED_MESSAGES, style.getMessages().size());
		assertEquals("m5", style.getMessages().get(0).getText().toString());
	}

	public void testMessagingStyleExtras() {
		Notification.MessagingStyle style = new Notification.MessagingStyle(person("Me"));
		style.addMessage(new Notification.MessagingStyle.Message("first", 1, "Ann"));
		style.addMessage(new Notification.MessagingStyle.Message("mine", 2, (CharSequence)null));
		Bundle extras = builder().setStyle(style).build().extras;
		assertEquals("Ann", extras.getCharSequence(Notification.EXTRA_TITLE).toString());
		assertEquals("first", extras.getCharSequence(Notification.EXTRA_TEXT).toString());
		assertEquals("Me", extras.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME).toString());
		Parcelable[] messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES);
		assertEquals(2, messages.length);
		assertEquals("mine", ((Bundle)messages[1]).getCharSequence("text").toString());
		assertFalse(extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION));
	}

	public void testCallStyleIncoming() {
		Notification.CallStyle style = Notification.CallStyle.forIncomingCall(person("Ann"), intent(1), intent(2));
		style.setIsVideo(true).setVerificationText("Verified").setAnswerButtonColorHint(0xff00ff00).setDeclineButtonColorHint(0xffff0000);
		Bundle extras = builder().setStyle(style).build().extras;
		assertEquals(1, extras.getInt("android.callType"));
		assertTrue(extras.getBoolean(Notification.EXTRA_CALL_IS_VIDEO));
		assertEquals("Verified", extras.getCharSequence(Notification.EXTRA_VERIFICATION_TEXT).toString());
		assertEquals(0xff00ff00, extras.getInt(Notification.EXTRA_ANSWER_COLOR));
		assertEquals(0xffff0000, extras.getInt(Notification.EXTRA_DECLINE_COLOR));
		assertEquals("Ann", extras.getCharSequence(Notification.EXTRA_TITLE).toString());
		assertEquals("Incoming call", extras.getCharSequence(Notification.EXTRA_TEXT).toString());
	}

	public void testCallStyleOngoing() {
		Bundle extras = builder().setStyle(Notification.CallStyle.forOngoingCall(person("Ann"), intent(3))).build().extras;
		assertEquals(2, extras.getInt("android.callType"));
		assertEquals("Ongoing call", extras.getCharSequence(Notification.EXTRA_TEXT).toString());
	}

	public void testCallStyleScreening() {
		Bundle extras = builder().setStyle(Notification.CallStyle.forScreeningCall(person("Ann"), intent(4), intent(5))).build().extras;
		assertEquals(3, extras.getInt("android.callType"));
	}

	public void testCallStyleNeedsName() {
		try {
			Notification.CallStyle.forOngoingCall(new Person.Builder().build(), intent(6));
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testCallStyleNeedsIntent() {
		try {
			Notification.CallStyle.forIncomingCall(person("Ann"), null, intent(7));
			fail();
		} catch (NullPointerException expected) {
		}
	}

	public void testParcel() {
		Notification n = builder()
		    .setContentTitle("title")
		    .setContentText("text")
		    .setWhen(4242)
		    .setNumber(3)
		    .setCategory(Notification.CATEGORY_MESSAGE)
		    .setOngoing(true)
		    .setContentIntent(intent(7))
		    .setColor(0xff112233)
		    .setTimeoutAfter(9000)
		    .build();
		Parcel parcel = Parcel.obtain();
		Notification copy;
		try {
			n.writeToParcel(parcel, 0);
			parcel.setDataPosition(0);
			copy = Notification.CREATOR.createFromParcel(parcel);
		} finally {
			parcel.recycle();
		}
		assertEquals(4242, copy.when);
		assertEquals(3, copy.number);
		assertEquals(Notification.CATEGORY_MESSAGE, copy.category);
		assertEquals(n.flags, copy.flags);
		assertTrue((copy.flags & Notification.FLAG_ONGOING_EVENT) != 0);
		assertEquals(0xff112233, copy.color);
		assertEquals("channel", copy.getChannelId());
		assertEquals(9000, copy.getTimeoutAfter());
		assertEquals("title", copy.extras.getCharSequence(Notification.EXTRA_TITLE).toString());
		assertEquals("text", copy.extras.getCharSequence(Notification.EXTRA_TEXT).toString());
		assertEquals(n.contentIntent, copy.contentIntent);
		assertEquals(android.R.drawable.ic_dialog_info, copy.getSmallIcon().getResId());
		assertEquals(2, Notification.CREATOR.newArray(2).length);
	}
}
