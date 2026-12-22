package com.android.server.media;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.util.Log;
import android.view.KeyEvent;

/** The component that gets the media keys after the session of the app ends. */
final class AtlMediaButtonReceiver {
	final String packageName;
	private final PendingIntent intent;
	private final ComponentName component;

	AtlMediaButtonReceiver(PendingIntent intent, ComponentName component, String packageName) {
		this.intent = intent;
		this.component = component;
		this.packageName = packageName;
	}

	boolean send(Context context, KeyEvent event, String callingPackage, Handler handler) {
		Intent button = new Intent(Intent.ACTION_MEDIA_BUTTON)
		                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
		                    .putExtra(Intent.EXTRA_KEY_EVENT, event)
		                    .putExtra(Intent.EXTRA_PACKAGE_NAME, callingPackage);
		if (intent == null) {
			context.sendBroadcast(button.setComponent(component));
			return true;
		}
		try {
			intent.send(context, 0, button, null, handler);
			return true;
		} catch (PendingIntent.CanceledException e) {
			Log.w("MediaSessionService", "Error sending key event to media button receiver " + intent, e);
			return false;
		}
	}
}
