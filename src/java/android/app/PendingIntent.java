package android.app;

import android.atl.AtlBroadcasts;
import android.atl.AtlLoadedApp;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IIntentReceiver;
import android.content.IIntentSender;
import android.content.Intent;
import android.content.IntentSender;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.Process;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.AndroidException;
import java.util.HashMap;
import java.util.Iterator;

public final class PendingIntent implements Parcelable {
	public static final int FLAG_ONE_SHOT = 1 << 30;
	public static final int FLAG_NO_CREATE = 1 << 29;
	public static final int FLAG_CANCEL_CURRENT = 1 << 28;
	public static final int FLAG_UPDATE_CURRENT = 1 << 27;
	public static final int FLAG_IMMUTABLE = 1 << 26;
	public static final int FLAG_MUTABLE = 1 << 25;
	/** @hide */
	public static final int FLAG_MUTABLE_UNAUDITED = FLAG_MUTABLE;

	private static final int REQUEST_FLAGS = FLAG_NO_CREATE | FLAG_CANCEL_CURRENT | FLAG_UPDATE_CURRENT;

	private static final class Key {
		final int type;
		final Activity owner;
		final int requestCode;
		final int flags;
		final Intent intent;
		final String who;

		Key(int type, Activity owner, String who, int requestCode, int flags, Intent intent) {
			this.who = who;
			this.type = type;
			this.owner = owner;
			this.requestCode = requestCode;
			this.flags = flags;
			this.intent = intent;
		}

		@Override
		public boolean equals(Object o) {
			if (!(o instanceof Key))
				return false;
			Key other = (Key)o;
			return type == other.type && owner == other.owner && java.util.Objects.equals(who, other.who) && requestCode == other.requestCode && flags == other.flags && intent.filterEquals(other.intent);
		}

		@Override
		public int hashCode() {
			return ((type * 31 + requestCode) * 31 + flags) * 31 + intent.filterHashCode();
		}
	}

	private interface Finished {
		void finished(Intent intent, int resultCode, String resultData, Bundle resultExtras);
	}

	private static final HashMap<Key, PendingIntent> records = new HashMap<>();

	private final Key key;
	private Intent[] intents;
	private Bundle options;
	private boolean canceled;
	private final Target target = new Target(this);

	public static final class Target extends IIntentSender.Stub {
		final PendingIntent pendingIntent;

		Target(PendingIntent pendingIntent) {
			this.pendingIntent = pendingIntent;
		}

		public ActivityManager.PendingIntentInfo getInfo() {
			return new ActivityManager.PendingIntentInfo(pendingIntent.getCreatorPackage(), pendingIntent.getCreatorUid(), pendingIntent.isImmutable(), pendingIntent.key.type);
		}

		public int sendInner(int code, Intent fillIn, final IIntentReceiver finishedReceiver, String requiredPermission, Bundle options) {
			try {
				pendingIntent.sendInner(code, fillIn, finishedReceiver == null ? null : new Finished() {
					@Override
					public void finished(Intent intent, int resultCode, String resultData, Bundle resultExtras) {
						try {
							finishedReceiver.performReceive(intent, resultCode, resultData, resultExtras, false, false, UserHandle.myUserId());
						} catch (RemoteException e) {
							throw e.rethrowFromSystemServer();
						}
					}
				}, requiredPermission, options);
				return ActivityManager.START_SUCCESS;
			} catch (CanceledException e) {
				return ActivityManager.START_CANCELED;
			}
		}

		@Override
		public void send(int code, Intent fillIn, String resolvedType, IBinder whitelistToken,
		                 IIntentReceiver finishedReceiver, String requiredPermission, Bundle options) {
			sendInner(code, fillIn, finishedReceiver, requiredPermission, options);
		}
	}

	private PendingIntent(Key key, Intent[] intents, Bundle options) {
		this.key = key;
		this.intents = intents;
		this.options = options;
	}

	private static PendingIntent get(int type, int requestCode, Intent intent, int flags) {
		return get(type, null, null, requestCode, new Intent[] {intent}, flags, null);
	}

	private static PendingIntent get(int type, Activity owner, String who, int requestCode, Intent[] intents, int flags, Bundle options) {
		Intent[] copies = new Intent[intents.length];
		for (int i = 0; i < intents.length; i++)
			copies[i] = new Intent(intents[i]);
		// The last intent identifies the request, as in PendingIntentController.
		Key key = new Key(type, owner, who, requestCode, flags & ~REQUEST_FLAGS, new Intent(copies[copies.length - 1]));
		synchronized (records) {
			PendingIntent existing = records.get(key);
			if (existing != null) {
				if ((flags & FLAG_CANCEL_CURRENT) == 0) {
					if ((flags & FLAG_UPDATE_CURRENT) != 0) {
						copies[copies.length - 1] = new Intent(existing.lastIntent()).replaceExtras(copies[copies.length - 1]);
						existing.intents = copies;
						existing.options = options;
					}
					return existing;
				}
				existing.cancel();
			}
			if ((flags & FLAG_NO_CREATE) != 0)
				return null;
			PendingIntent pendingIntent = new PendingIntent(key, copies, options);
			records.put(key, pendingIntent);
			return pendingIntent;
		}
	}

	static PendingIntent getActivityResult(Activity owner, String who, int requestCode, Intent data, int flags) {
		return get(ActivityManager.INTENT_SENDER_ACTIVITY_RESULT, owner, who, requestCode, new Intent[] {data}, flags, null);
	}

	static void cancelActivityResults(Activity owner) {
		synchronized (records) {
			for (Iterator<PendingIntent> i = records.values().iterator(); i.hasNext();) {
				PendingIntent pendingIntent = i.next();
				if (pendingIntent.key.owner == owner) {
					pendingIntent.canceled = true;
					i.remove();
				}
			}
		}
	}

	private Intent lastIntent() {
		return intents[intents.length - 1];
	}

	/** The intents to send now. A request for one use ends here. */
	private Intent[] take(Intent fillIn, int flagsMask, int flagsValues) throws CanceledException {
		synchronized (records) {
			if (canceled)
				throw new CanceledException();
			if ((key.flags & FLAG_ONE_SHOT) != 0)
				cancel();
			Intent[] sent = intents.clone();
			Intent last = new Intent(lastIntent());
			if (!isImmutable()) {
				if (fillIn != null)
					last.fillIn(fillIn, key.flags);
				flagsMask &= ~Intent.IMMUTABLE_FLAGS;
				flagsValues &= flagsMask;
				last.setFlags((last.getFlags() & ~flagsMask) | flagsValues);
			}
			sent[sent.length - 1] = last;
			return sent;
		}
	}

	private Bundle mergedOptions(Bundle sendOptions) {
		if (options == null || sendOptions == null)
			return options != null ? options : sendOptions;
		Bundle merged = new Bundle(options);
		merged.putAll(sendOptions);
		return merged;
	}

	private Intent sendInner(int code, Intent fillIn, final Finished finished, String requiredPermission, Bundle sendOptions) throws CanceledException {
		Intent[] sent = take(fillIn, 0, 0);
		final Intent last = sent[sent.length - 1];
		start(sent, code, finished, sendOptions);
		if (finished != null && !isBroadcast())
			finished.finished(last, 0, null, null);
		return last;
	}

	private void start(final Intent[] sent, final int code, final Finished finished, Bundle sendOptions) {
		Context context = AtlLoadedApp.getPrimaryApplication().getApplication();
		final Intent last = sent[sent.length - 1];
		switch (key.type) {
			case ActivityManager.INTENT_SENDER_ACTIVITY:
				// The activity manager sends the intent without an activity as its source.
				sent[0] = new Intent(sent[0]).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
				if (sent.length == 1)
					context.startActivity(sent[0], mergedOptions(sendOptions));
				else
					context.startActivities(sent, mergedOptions(sendOptions));
				break;
			case ActivityManager.INTENT_SENDER_ACTIVITY_RESULT:
				key.owner.runOnUiThread(() -> key.owner.sendResult(key.who, key.requestCode, code, last));
				break;
			case ActivityManager.INTENT_SENDER_SERVICE:
				context.startService(last);
				break;
			case ActivityManager.INTENT_SENDER_FOREGROUND_SERVICE:
				context.startForegroundService(last);
				break;
			case ActivityManager.INTENT_SENDER_BROADCAST:
				if (finished == null) {
					AtlBroadcasts.send(last, code);
					break;
				}
				BroadcastReceiver receiver = new BroadcastReceiver() {
					@Override
					public void onReceive(Context context, Intent intent) {
						finished.finished(intent, getResultCode(), getResultData(), getResultExtras(false));
					}
				};
				AtlBroadcasts.sendOrdered(context, last, receiver, new Handler(Looper.getMainLooper()), code, null, null);
				break;
		}
	}

	/** Sends the intent without an activity as its source, as Context.startIntentSender does. */
	void sendFrom(Intent fillIn, int flagsMask, int flagsValues, Bundle sendOptions) throws CanceledException {
		start(take(fillIn, flagsMask, flagsValues), 0, null, sendOptions);
	}

	/** Sends the intent of an activity with the caller as its source, as Activity.startIntentSenderForResult does. */
	void sendFrom(Activity caller, String who, int requestCode, Intent fillIn, int flagsMask, int flagsValues, Bundle sendOptions) throws CanceledException {
		Intent[] sent = take(fillIn, flagsMask, flagsValues);
		if (key.type != ActivityManager.INTENT_SENDER_ACTIVITY) {
			start(sent, 0, null, sendOptions);
			return;
		}
		Bundle merged = mergedOptions(sendOptions);
		if (sent.length > 1)
			caller.startActivities(java.util.Arrays.copyOf(sent, sent.length - 1), null);
		Intent last = sent[sent.length - 1];
		if (who != null)
			caller.startActivityForResult(who, last, requestCode, merged);
		else
			caller.startActivityForResult(last, requestCode, merged);
	}

	public static PendingIntent getActivity(Context context, int requestCode, Intent intent, int flags) {
		return getActivity(context, requestCode, intent, flags, null);
	}

	public static PendingIntent getActivity(Context context, int requestCode, Intent intent, int flags, Bundle options) {
		return get(ActivityManager.INTENT_SENDER_ACTIVITY, null, null, requestCode, new Intent[] {intent}, flags, options);
	}

	/** @hide */
	public static PendingIntent getActivityAsUser(Context context, int requestCode, Intent intent, int flags, Bundle options, UserHandle user) {
		return getActivity(context, requestCode, intent, flags, options);
	}

	public static PendingIntent getActivities(Context context, int requestCode, Intent[] intents, int flags) {
		return getActivities(context, requestCode, intents, flags, null);
	}

	public static PendingIntent getActivities(Context context, int requestCode, Intent[] intents, int flags, Bundle options) {
		return get(ActivityManager.INTENT_SENDER_ACTIVITY, null, null, requestCode, intents, flags, options);
	}

	public static PendingIntent getBroadcast(Context context, int requestCode, Intent intent, int flags) {
		return get(ActivityManager.INTENT_SENDER_BROADCAST, requestCode, intent, flags);
	}

	/** @hide */
	public static PendingIntent getBroadcastAsUser(Context context, int requestCode, Intent intent, int flags, UserHandle user) {
		return getBroadcast(context, requestCode, intent, flags);
	}

	public static PendingIntent getService(Context context, int requestCode, Intent intent, int flags) {
		return get(ActivityManager.INTENT_SENDER_SERVICE, requestCode, intent, flags);
	}

	public static PendingIntent getForegroundService(Context context, int requestCode, Intent intent, int flags) {
		return get(ActivityManager.INTENT_SENDER_FOREGROUND_SERVICE, requestCode, intent, flags);
	}

	public IntentSender getIntentSender() {
		return new IntentSender((IIntentSender)target);
	}

	public void cancel() {
		synchronized (records) {
			canceled = true;
			if (records.get(key) == this)
				records.remove(key);
		}
	}

	public interface OnFinished {
		void onSendFinished(PendingIntent pendingIntent, Intent intent, int resultCode, String resultData, Bundle resultExtras);
	}

	public void send() throws CanceledException {
		send(null, 0, null, null, null, null, null);
	}

	public void send(int code) throws CanceledException {
		send(null, code, null, null, null, null, null);
	}

	/** @hide */
	public void send(Bundle options) throws CanceledException {
		send(null, 0, null, null, null, null, options);
	}

	public void send(Context context, int code, Intent intent) throws CanceledException {
		send(context, code, intent, null, null, null, null);
	}

	public void send(int code, OnFinished onFinished, Handler handler) throws CanceledException {
		send(null, code, null, onFinished, handler, null, null);
	}

	public void send(Context context, int code, Intent intent, OnFinished onFinished, Handler handler) throws CanceledException {
		send(context, code, intent, onFinished, handler, null, null);
	}

	public void send(Context context, int code, Intent intent, OnFinished onFinished, Handler handler, String requiredPermission) throws CanceledException {
		send(context, code, intent, onFinished, handler, requiredPermission, null);
	}

	public void send(Context context, int code, Intent fillIn, final OnFinished onFinished, final Handler handler, String requiredPermission, Bundle options) throws CanceledException {
		sendInner(code, fillIn, onFinished == null ? null : new Finished() {
			@Override
			public void finished(Intent intent, int resultCode, String resultData, Bundle resultExtras) {
				Runnable report = () -> onFinished.onSendFinished(PendingIntent.this, intent, resultCode, resultData, resultExtras);
				if (handler != null)
					handler.post(report);
				else
					new Thread(report).start();
			}
		}, requiredPermission, options);
	}

	/** @hide */
	public int sendAndReturnResult(Context context, int code, Intent intent, OnFinished onFinished, Handler handler, String requiredPermission, Bundle options) throws CanceledException {
		send(context, code, intent, onFinished, handler, requiredPermission, options);
		return ActivityManager.START_SUCCESS;
	}

	@Deprecated
	public String getTargetPackage() {
		return getCreatorPackage();
	}

	public String getCreatorPackage() {
		return AtlLoadedApp.getPrimaryApplication().pkg.packageName;
	}

	public int getCreatorUid() {
		return Process.myUid();
	}

	public UserHandle getCreatorUserHandle() {
		return Process.myUserHandle();
	}

	/** @hide */
	public boolean isTargetedToPackage() {
		synchronized (records) {
			for (Intent intent : intents)
				if (intent.getPackage() == null && intent.getComponent() == null)
					return false;
			return true;
		}
	}

	public boolean isActivity() {
		return key.type == ActivityManager.INTENT_SENDER_ACTIVITY;
	}

	public boolean isForegroundService() {
		return key.type == ActivityManager.INTENT_SENDER_FOREGROUND_SERVICE;
	}

	public boolean isService() {
		return key.type == ActivityManager.INTENT_SENDER_SERVICE;
	}

	public boolean isBroadcast() {
		return key.type == ActivityManager.INTENT_SENDER_BROADCAST;
	}

	public boolean isImmutable() {
		return (key.flags & FLAG_IMMUTABLE) != 0;
	}

	/** @hide */
	public java.util.List<android.content.pm.ResolveInfo> queryIntentComponents(int flags) {
		android.content.pm.PackageManager packages = AtlLoadedApp.getPrimaryApplication().getApplication().getPackageManager();
		Intent intent = getIntent();
		switch (key.type) {
			case ActivityManager.INTENT_SENDER_ACTIVITY:
				return packages.queryIntentActivities(intent, flags);
			case ActivityManager.INTENT_SENDER_SERVICE:
			case ActivityManager.INTENT_SENDER_FOREGROUND_SERVICE:
				return packages.queryIntentServices(intent, flags);
			case ActivityManager.INTENT_SENDER_BROADCAST:
				return packages.queryBroadcastReceivers(intent, flags);
			default:
				throw new IllegalStateException("Unsupported intent sender type: " + key.type);
		}
	}

	/** @hide */
	public Intent getIntent() {
		synchronized (records) {
			return new Intent(lastIntent());
		}
	}

	/** @hide */
	public String getTag(String prefix) {
		Intent intent = key.intent;
		String tag = intent.getAction();
		if (tag == null && intent.getComponent() != null)
			tag = intent.getComponent().flattenToShortString();
		return tag != null ? prefix + tag : null;
	}

	/** @hide */
	public IIntentSender getTarget() {
		return target;
	}

	@Override
	public String toString() {
		return "PendingIntent{" + Integer.toHexString(System.identityHashCode(this)) + ": " + target + " " + key.intent + "}";
	}

	/** @hide */
	public void dumpDebug(android.util.proto.ProtoOutputStream proto, long fieldId) {
		long token = proto.start(fieldId);
		proto.write(PendingIntentProto.TARGET, target.toString());
		proto.end(token);
	}

	public static class CanceledException extends AndroidException {
		public CanceledException() {
		}

		public CanceledException(String name) {
			super(name);
		}

		public CanceledException(Exception cause) {
			super(cause);
		}
	}

	@Override
	public int describeContents() {
		return 0;
	}

	@Override
	public void writeToParcel(Parcel out, int flags) {
		out.writeStrongBinder(target);
	}

	public static final Parcelable.Creator<PendingIntent> CREATOR = new Parcelable.Creator<PendingIntent>() {
		@Override
		public PendingIntent createFromParcel(Parcel in) {
			return readPendingIntentOrNullFromParcel(in);
		}

		@Override
		public PendingIntent[] newArray(int size) {
			return new PendingIntent[size];
		}
	};

	public static void writePendingIntentOrNullToParcel(PendingIntent sender, Parcel out) {
		out.writeStrongBinder(sender != null ? sender.target : null);
	}

	public static PendingIntent readPendingIntentOrNullFromParcel(Parcel in) {
		IBinder binder = in.readStrongBinder();
		return binder != null ? ((Target)binder).pendingIntent : null;
	}
}
