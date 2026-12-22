package android.app;

import android.content.Context;
import android.content.res.Resources;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.util.Slog;
import com.android.server.notification.AtlNotificationManagerService;
import java.util.ArrayList;
import java.util.HashMap;

/**
 * Shows a notification that alerts the user as a popup of the TV. The TV has no notification list for an app, so a
 * silent, ongoing, media or progress notification stays in this process only. Main thread only.
 */
public final class AtlNotificationPopups {
	private static final String TAG = "NotificationPopups";
	private static final int MAX_BUTTONS = 6;
	// The event of onEvent that is not the index of a button and not another end of the popup.
	private static final int DISMISSED = -1;

	private static final class Content {
		final String title;
		final String text;
		final ArrayList<String> buttons = new ArrayList<>();
		final ArrayList<PendingIntent> intents = new ArrayList<>();

		Content(Context context, Notification notification) {
			Bundle extras = notification.extras;
			String title = string(extras.getCharSequence(Notification.EXTRA_TITLE));
			String text = string(extras.getCharSequence(Notification.EXTRA_TEXT));
			if (text.isEmpty())
				text = string(extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
			if (title.isEmpty() && !text.isEmpty())
				title = string(context.getApplicationInfo().loadLabel(context.getPackageManager()));
			this.title = title;
			this.text = text;
			if (notification.contentIntent != null)
				add(Resources.getSystem().getString(com.android.internal.R.string.whichViewApplicationLabel), notification.contentIntent);
			if (notification.actions == null)
				return;
			for (Notification.Action action : notification.actions) {
				RemoteInput[] inputs = action.getRemoteInputs();
				if (action.actionIntent != null && !TextUtils.isEmpty(action.title) && (inputs == null || inputs.length == 0))
					add(action.title.toString(), action.actionIntent);
			}
		}

		private void add(String button, PendingIntent intent) {
			if (buttons.size() == MAX_BUTTONS)
				return;
			buttons.add(button);
			intents.add(intent);
		}

		private static String string(CharSequence value) {
			return value == null ? "" : value.toString();
		}

		boolean looksLike(Content other) {
			return title.equals(other.title) && text.equals(other.text) && buttons.equals(other.buttons);
		}
	}

	private static final class Popup {
		final int number;
		StatusBarNotification sbn;
		Content content;

		Popup(int number) {
			this.number = number;
		}
	}

	private static final HashMap<String, Popup> popups = new HashMap<>();
	private static int lastNumber;

	private AtlNotificationPopups() {}

	/** Shows the popup of a posted notification. old is the notification that it replaces, or null. */
	public static void post(Context context, StatusBarNotification sbn, StatusBarNotification old, int importance) {
		Notification notification = sbn.getNotification();
		Popup popup = popups.get(sbn.getKey());
		String silent = silentReason(notification, importance);
		if (silent != null) {
			Slog.i(TAG, "no popup for " + sbn.getKey() + ": " + silent);
			cancel(sbn);
			return;
		}
		Content content = new Content(context, notification);
		if (content.title.isEmpty()) {
			cancel(sbn);
			return;
		}
		if (old != null && content.looksLike(new Content(context, old.getNotification()))) {
			// The same popup stays, but its buttons must send the new intents.
			if (popup != null) {
				popup.sbn = sbn;
				popup.content = content;
			}
			return;
		}
		if (old != null && popup == null && (notification.flags & Notification.FLAG_ONLY_ALERT_ONCE) != 0)
			return;
		cancel(sbn);
		popup = new Popup(++lastNumber);
		popup.sbn = sbn;
		popup.content = content;
		if (native_show(popup.number, content.title, content.text, content.buttons.toArray(new String[0])))
			popups.put(sbn.getKey(), popup);
	}

	public static void cancel(StatusBarNotification sbn) {
		Popup popup = popups.remove(sbn.getKey());
		if (popup != null)
			native_hide(popup.number);
	}

	private static String silentReason(Notification notification, int importance) {
		if (notification.isMediaNotification())
			return "media";
		if ((notification.flags & (Notification.FLAG_ONGOING_EVENT | Notification.FLAG_FOREGROUND_SERVICE)) != 0)
			return "ongoing";
		if (notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX) > 0
				|| notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
			return "progress";
		if (notification.suppressAlertingDueToGrouping())
			return "its group alerts";
		return importance < NotificationManager.IMPORTANCE_DEFAULT ? "importance " + importance : null;
	}

	// The backend calls this on the main thread when the popup ended. event is the index of the pressed button or negative.
	private static void onEvent(int number, int event) {
		Popup popup = null;
		for (Popup candidate : popups.values()) {
			if (candidate.number == number)
				popup = candidate;
		}
		if (popup == null)
			return;
		popups.remove(popup.sbn.getKey());
		StatusBarNotification sbn = popup.sbn;
		Notification notification = sbn.getNotification();
		PendingIntent intent = null;
		if (event >= 0 && event < popup.content.intents.size()) {
			intent = popup.content.intents.get(event);
			if (intent == notification.contentIntent && event == 0 && (notification.flags & Notification.FLAG_AUTO_CANCEL) != 0)
				AtlNotificationManagerService.getInstance().cancelFromSystem(sbn.getPackageName(), sbn.getTag(), sbn.getId());
		} else if (event == DISMISSED && (notification.flags & Notification.FLAG_NO_CLEAR) == 0) {
			intent = notification.deleteIntent;
			AtlNotificationManagerService.getInstance().cancelFromSystem(sbn.getPackageName(), sbn.getTag(), sbn.getId());
		}
		if (intent == null)
			return;
		try {
			intent.send();
		} catch (PendingIntent.CanceledException e) {
			Slog.w(TAG, "the intent of " + sbn.getKey() + " was cancelled", e);
		}
	}

	private static native boolean native_show(int number, String title, String text, String[] buttons);
	private static native void native_hide(int number);
}
