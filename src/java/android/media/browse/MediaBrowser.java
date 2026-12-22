package android.media.browse;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.media.MediaDescription;
import android.media.session.MediaSession;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.ResultReceiver;
import android.service.media.IMediaBrowserService;
import android.service.media.IMediaBrowserServiceCallbacks;
import android.service.media.MediaBrowserService;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.Log;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map.Entry;

public final class MediaBrowser {
	private static final String TAG = "MediaBrowser";

	public static final String EXTRA_PAGE = "android.media.browse.extra.PAGE";
	public static final String EXTRA_PAGE_SIZE = "android.media.browse.extra.PAGE_SIZE";

	private static final int CONNECT_STATE_DISCONNECTING = 0;
	private static final int CONNECT_STATE_DISCONNECTED = 1;
	private static final int CONNECT_STATE_CONNECTING = 2;
	private static final int CONNECT_STATE_CONNECTED = 3;
	private static final int CONNECT_STATE_SUSPENDED = 4;

	private final Context mContext;
	private final ComponentName mServiceComponent;
	private final ConnectionCallback mCallback;
	private final Bundle mRootHints;
	private final Handler mHandler = new Handler();
	private final ArrayMap<String, Subscription> mSubscriptions = new ArrayMap<>();

	private volatile int mState = CONNECT_STATE_DISCONNECTED;
	private volatile String mRootId;
	private volatile MediaSession.Token mMediaSessionToken;
	private volatile Bundle mExtras;

	private MediaServiceConnection mServiceConnection;
	private IMediaBrowserService mServiceBinder;
	private IMediaBrowserServiceCallbacks mServiceCallbacks;

	public MediaBrowser(Context context, ComponentName serviceComponent, ConnectionCallback callback, Bundle rootHints) {
		if (context == null) {
			throw new IllegalArgumentException("context must not be null");
		}
		if (serviceComponent == null) {
			throw new IllegalArgumentException("service component must not be null");
		}
		if (callback == null) {
			throw new IllegalArgumentException("connection callback must not be null");
		}
		mContext = context;
		mServiceComponent = serviceComponent;
		mCallback = callback;
		mRootHints = rootHints == null ? null : new Bundle(rootHints);
	}

	public void connect() {
		if (mState != CONNECT_STATE_DISCONNECTING && mState != CONNECT_STATE_DISCONNECTED) {
			throw new IllegalStateException("connect() called while neither disconnecting nor disconnected (state=" + getStateLabel(mState) + ")");
		}
		mState = CONNECT_STATE_CONNECTING;
		mHandler.post(new Runnable() {
			@Override
			public void run() {
				if (mState == CONNECT_STATE_DISCONNECTING) {
					return;
				}
				mState = CONNECT_STATE_CONNECTING;
				if (mServiceBinder != null) {
					throw new RuntimeException("mServiceBinder should be null. Instead it is " + mServiceBinder);
				}
				if (mServiceCallbacks != null) {
					throw new RuntimeException("mServiceCallbacks should be null. Instead it is " + mServiceCallbacks);
				}
				final Intent intent = new Intent(MediaBrowserService.SERVICE_INTERFACE);
				intent.setComponent(mServiceComponent);
				mServiceConnection = new MediaServiceConnection();
				boolean bound = false;
				try {
					bound = mContext.bindService(intent, mServiceConnection, Context.BIND_AUTO_CREATE | Context.BIND_INCLUDE_CAPABILITIES);
				} catch (Exception ex) {
					Log.e(TAG, "Failed binding to service " + mServiceComponent);
				}
				if (!bound) {
					forceCloseConnection();
					mCallback.onConnectionFailed();
				}
			}
		});
	}

	public void disconnect() {
		mState = CONNECT_STATE_DISCONNECTING;
		mHandler.post(new Runnable() {
			@Override
			public void run() {
				if (mServiceCallbacks != null && mServiceBinder != null) {
					mServiceBinder.disconnect(mServiceCallbacks);
				}
				int state = mState;
				forceCloseConnection();
				if (state != CONNECT_STATE_DISCONNECTING) {
					mState = state;
				}
			}
		});
	}

	private void forceCloseConnection() {
		if (mServiceConnection != null) {
			try {
				mContext.unbindService(mServiceConnection);
			} catch (IllegalArgumentException e) {
			}
		}
		mState = CONNECT_STATE_DISCONNECTED;
		mServiceConnection = null;
		mServiceBinder = null;
		mServiceCallbacks = null;
		mRootId = null;
		mMediaSessionToken = null;
	}

	public boolean isConnected() {
		return mState == CONNECT_STATE_CONNECTED;
	}

	public ComponentName getServiceComponent() {
		if (!isConnected()) {
			throw new IllegalStateException("getServiceComponent() called while not connected (state=" + mState + ")");
		}
		return mServiceComponent;
	}

	public String getRoot() {
		if (!isConnected()) {
			throw new IllegalStateException("getRoot() called while not connected (state=" + getStateLabel(mState) + ")");
		}
		return mRootId;
	}

	public Bundle getExtras() {
		if (!isConnected()) {
			throw new IllegalStateException("getExtras() called while not connected (state=" + getStateLabel(mState) + ")");
		}
		return mExtras;
	}

	public MediaSession.Token getSessionToken() {
		if (!isConnected()) {
			throw new IllegalStateException("getSessionToken() called while not connected (state=" + mState + ")");
		}
		return mMediaSessionToken;
	}

	public void subscribe(String parentId, SubscriptionCallback callback) {
		subscribeInternal(parentId, null, callback);
	}

	public void subscribe(String parentId, Bundle options, SubscriptionCallback callback) {
		if (options == null) {
			throw new IllegalArgumentException("options cannot be null");
		}
		subscribeInternal(parentId, new Bundle(options), callback);
	}

	public void unsubscribe(String parentId) {
		unsubscribeInternal(parentId, null);
	}

	public void unsubscribe(String parentId, SubscriptionCallback callback) {
		if (callback == null) {
			throw new IllegalArgumentException("callback cannot be null");
		}
		unsubscribeInternal(parentId, callback);
	}

	public void getItem(final String mediaId, final ItemCallback cb) {
		if (TextUtils.isEmpty(mediaId)) {
			throw new IllegalArgumentException("mediaId cannot be empty.");
		}
		if (cb == null) {
			throw new IllegalArgumentException("cb cannot be null.");
		}
		if (mState != CONNECT_STATE_CONNECTED) {
			Log.i(TAG, "Not connected, unable to retrieve the MediaItem.");
			mHandler.post(new Runnable() {
				@Override
				public void run() {
					cb.onError(mediaId);
				}
			});
			return;
		}
		ResultReceiver receiver = new ResultReceiver(mHandler) {
			@Override
			protected void onReceiveResult(int resultCode, Bundle resultData) {
				if (!isConnected()) {
					return;
				}
				if (resultCode != 0 || resultData == null || !resultData.containsKey(MediaBrowserService.KEY_MEDIA_ITEM)) {
					cb.onError(mediaId);
					return;
				}
				Parcelable item = resultData.getParcelable(MediaBrowserService.KEY_MEDIA_ITEM);
				if (item != null && !(item instanceof MediaItem)) {
					cb.onError(mediaId);
					return;
				}
				cb.onItemLoaded((MediaItem)item);
			}
		};
		mServiceBinder.getMediaItem(mediaId, receiver, mServiceCallbacks);
	}

	private void subscribeInternal(String parentId, Bundle options, SubscriptionCallback callback) {
		if (TextUtils.isEmpty(parentId)) {
			throw new IllegalArgumentException("parentId cannot be empty.");
		}
		if (callback == null) {
			throw new IllegalArgumentException("callback cannot be null");
		}
		Subscription sub = mSubscriptions.get(parentId);
		if (sub == null) {
			sub = new Subscription();
			mSubscriptions.put(parentId, sub);
		}
		sub.putCallback(mContext, options, callback);
		if (isConnected()) {
			if (options == null) {
				mServiceBinder.addSubscriptionDeprecated(parentId, mServiceCallbacks);
			}
			mServiceBinder.addSubscription(parentId, callback.mToken, options, mServiceCallbacks);
		}
	}

	private void unsubscribeInternal(String parentId, SubscriptionCallback callback) {
		if (TextUtils.isEmpty(parentId)) {
			throw new IllegalArgumentException("parentId cannot be empty.");
		}
		Subscription sub = mSubscriptions.get(parentId);
		if (sub == null) {
			return;
		}
		if (callback == null) {
			if (isConnected()) {
				mServiceBinder.removeSubscriptionDeprecated(parentId, mServiceCallbacks);
				mServiceBinder.removeSubscription(parentId, null, mServiceCallbacks);
			}
		} else {
			final List<SubscriptionCallback> callbacks = sub.getCallbacks();
			final List<Bundle> optionsList = sub.getOptionsList();
			for (int i = callbacks.size() - 1; i >= 0; --i) {
				if (callbacks.get(i) == callback) {
					if (isConnected()) {
						mServiceBinder.removeSubscription(parentId, callback.mToken, mServiceCallbacks);
					}
					callbacks.remove(i);
					optionsList.remove(i);
				}
			}
		}
		if (sub.isEmpty() || callback == null) {
			mSubscriptions.remove(parentId);
		}
	}

	private static String getStateLabel(int state) {
		switch (state) {
			case CONNECT_STATE_DISCONNECTING:
				return "CONNECT_STATE_DISCONNECTING";
			case CONNECT_STATE_DISCONNECTED:
				return "CONNECT_STATE_DISCONNECTED";
			case CONNECT_STATE_CONNECTING:
				return "CONNECT_STATE_CONNECTING";
			case CONNECT_STATE_CONNECTED:
				return "CONNECT_STATE_CONNECTED";
			case CONNECT_STATE_SUSPENDED:
				return "CONNECT_STATE_SUSPENDED";
			default:
				return "UNKNOWN/" + state;
		}
	}

	private void onServiceConnected(final IMediaBrowserServiceCallbacks callback, final String root, final MediaSession.Token session, final Bundle extra) {
		mHandler.post(new Runnable() {
			@Override
			public void run() {
				if (!isCurrent(callback, "onConnect")) {
					return;
				}
				if (mState != CONNECT_STATE_CONNECTING) {
					Log.w(TAG, "onConnect from service while mState=" + getStateLabel(mState) + "... ignoring");
					return;
				}
				mRootId = root;
				mMediaSessionToken = session;
				mExtras = extra;
				mState = CONNECT_STATE_CONNECTED;
				mCallback.onConnected();
				for (Entry<String, Subscription> subscriptionEntry : mSubscriptions.entrySet()) {
					String id = subscriptionEntry.getKey();
					Subscription sub = subscriptionEntry.getValue();
					List<SubscriptionCallback> callbackList = sub.getCallbacks();
					List<Bundle> optionsList = sub.getOptionsList();
					for (int i = 0; i < callbackList.size(); ++i) {
						mServiceBinder.addSubscription(id, callbackList.get(i).mToken, optionsList.get(i), mServiceCallbacks);
					}
				}
			}
		});
	}

	private void onConnectionFailed(final IMediaBrowserServiceCallbacks callback) {
		mHandler.post(new Runnable() {
			@Override
			public void run() {
				Log.e(TAG, "onConnectFailed for " + mServiceComponent);
				if (!isCurrent(callback, "onConnectFailed")) {
					return;
				}
				if (mState != CONNECT_STATE_CONNECTING) {
					Log.w(TAG, "onConnect from service while mState=" + getStateLabel(mState) + "... ignoring");
					return;
				}
				forceCloseConnection();
				mCallback.onConnectionFailed();
			}
		});
	}

	private void onLoadChildren(final IMediaBrowserServiceCallbacks callback, final String parentId, final List<MediaItem> list, final Bundle options) {
		mHandler.post(new Runnable() {
			@Override
			public void run() {
				if (!isCurrent(callback, "onLoadChildren")) {
					return;
				}
				final Subscription subscription = mSubscriptions.get(parentId);
				if (subscription != null) {
					SubscriptionCallback subscriptionCallback = subscription.getCallback(mContext, options);
					if (subscriptionCallback != null) {
						if (options == null) {
							if (list == null) {
								subscriptionCallback.onError(parentId);
							} else {
								subscriptionCallback.onChildrenLoaded(parentId, list);
							}
						} else {
							if (list == null) {
								subscriptionCallback.onError(parentId, options);
							} else {
								subscriptionCallback.onChildrenLoaded(parentId, list, options);
							}
						}
					}
				}
			}
		});
	}

	private boolean isCurrent(IMediaBrowserServiceCallbacks callback, String funcName) {
		if (mServiceCallbacks != callback || mState == CONNECT_STATE_DISCONNECTING || mState == CONNECT_STATE_DISCONNECTED) {
			if (mState != CONNECT_STATE_DISCONNECTING && mState != CONNECT_STATE_DISCONNECTED) {
				Log.i(TAG, funcName + " for " + mServiceComponent + " with mServiceConnection=" + mServiceCallbacks + " this=" + this);
			}
			return false;
		}
		return true;
	}

	public static class MediaItem implements Parcelable {
		public static final int FLAG_BROWSABLE = 1;
		public static final int FLAG_PLAYABLE = 2;

		private final int flags;
		private final MediaDescription description;

		public MediaItem(MediaDescription description, int flags) {
			if (description == null) {
				throw new IllegalArgumentException("description cannot be null");
			}
			if (TextUtils.isEmpty(description.getMediaId())) {
				throw new IllegalArgumentException("description must have a non-empty media id");
			}
			this.description = description;
			this.flags = flags;
		}

		private MediaItem(Parcel in) {
			this.flags = in.readInt();
			this.description = MediaDescription.CREATOR.createFromParcel(in);
		}

		public int getFlags() {
			return flags;
		}

		public boolean isBrowsable() {
			return (flags & FLAG_BROWSABLE) != 0;
		}

		public boolean isPlayable() {
			return (flags & FLAG_PLAYABLE) != 0;
		}

		public MediaDescription getDescription() {
			return description;
		}

		public String getMediaId() {
			return description.getMediaId();
		}

		@Override
		public int describeContents() {
			return 0;
		}

		@Override
		public void writeToParcel(Parcel out, int flags) {
			out.writeInt(this.flags);
			description.writeToParcel(out, flags);
		}

		@Override
		public String toString() {
			final StringBuilder sb = new StringBuilder("MediaItem{");
			sb.append("mFlags=").append(flags);
			sb.append(", mDescription=").append(description);
			sb.append('}');
			return sb.toString();
		}

		public static final Parcelable.Creator<MediaItem> CREATOR = new Parcelable.Creator<MediaItem>() {
			public MediaItem createFromParcel(Parcel in) {
				return new MediaItem(in);
			}

			public MediaItem[] newArray(int size) {
				return new MediaItem[size];
			}
		};
	}

	public static class ConnectionCallback {
		public void onConnected() {}

		public void onConnectionSuspended() {}

		public void onConnectionFailed() {}
	}

	public static abstract class SubscriptionCallback {
		Binder mToken;

		public SubscriptionCallback() {
			mToken = new Binder();
		}

		public void onChildrenLoaded(String parentId, List<MediaItem> children) {}

		public void onChildrenLoaded(String parentId, List<MediaItem> children, Bundle options) {}

		public void onError(String parentId) {}

		public void onError(String parentId, Bundle options) {}
	}

	public static abstract class ItemCallback {
		public void onItemLoaded(MediaItem item) {}

		public void onError(String mediaId) {}
	}

	private class MediaServiceConnection implements ServiceConnection {
		@Override
		public void onServiceConnected(final ComponentName name, final IBinder binder) {
			postOrRun(new Runnable() {
				@Override
				public void run() {
					if (!isCurrent()) {
						return;
					}
					mServiceCallbacks = new ServiceCallbacks(MediaBrowser.this);
					mState = CONNECT_STATE_CONNECTING;
					// a binder of another kind ignores the oneway connect call, as in AOSP
					if (!(binder instanceof IMediaBrowserService)) {
						Log.w(TAG, "the service of " + name + " is not a MediaBrowserService");
						return;
					}
					mServiceBinder = (IMediaBrowserService)binder;
					mServiceBinder.connect(mContext.getPackageName(), mRootHints, mServiceCallbacks);
				}
			});
		}

		@Override
		public void onServiceDisconnected(final ComponentName name) {
			postOrRun(new Runnable() {
				@Override
				public void run() {
					if (!isCurrent()) {
						return;
					}
					mServiceBinder = null;
					mServiceCallbacks = null;
					mState = CONNECT_STATE_SUSPENDED;
					mCallback.onConnectionSuspended();
				}
			});
		}

		private void postOrRun(Runnable r) {
			if (Thread.currentThread() == mHandler.getLooper().getThread()) {
				r.run();
			} else {
				mHandler.post(r);
			}
		}

		private boolean isCurrent() {
			return mServiceConnection == this && mState != CONNECT_STATE_DISCONNECTING && mState != CONNECT_STATE_DISCONNECTED;
		}
	}

	private static class ServiceCallbacks implements IMediaBrowserServiceCallbacks {
		private WeakReference<MediaBrowser> mMediaBrowser;

		ServiceCallbacks(MediaBrowser mediaBrowser) {
			mMediaBrowser = new WeakReference<MediaBrowser>(mediaBrowser);
		}

		@Override
		public void onConnect(String root, MediaSession.Token session, final Bundle extras) {
			MediaBrowser mediaBrowser = mMediaBrowser.get();
			if (mediaBrowser != null) {
				mediaBrowser.onServiceConnected(this, root, session, extras);
			}
		}

		@Override
		public void onConnectFailed() {
			MediaBrowser mediaBrowser = mMediaBrowser.get();
			if (mediaBrowser != null) {
				mediaBrowser.onConnectionFailed(this);
			}
		}

		@Override
		public void onLoadChildren(String parentId, List<MediaItem> list, Bundle options) {
			MediaBrowser mediaBrowser = mMediaBrowser.get();
			if (mediaBrowser != null) {
				mediaBrowser.onLoadChildren(this, parentId, list, options);
			}
		}
	}

	private static class Subscription {
		private final List<SubscriptionCallback> mCallbacks = new ArrayList<>();
		private final List<Bundle> mOptionsList = new ArrayList<>();

		public boolean isEmpty() {
			return mCallbacks.isEmpty();
		}

		public List<Bundle> getOptionsList() {
			return mOptionsList;
		}

		public List<SubscriptionCallback> getCallbacks() {
			return mCallbacks;
		}

		public SubscriptionCallback getCallback(Context context, Bundle options) {
			if (options != null) {
				options.setClassLoader(context.getClassLoader());
			}
			for (int i = 0; i < mOptionsList.size(); ++i) {
				if (MediaBrowserUtils.areSameOptions(mOptionsList.get(i), options)) {
					return mCallbacks.get(i);
				}
			}
			return null;
		}

		public void putCallback(Context context, Bundle options, SubscriptionCallback callback) {
			if (options != null) {
				options.setClassLoader(context.getClassLoader());
			}
			for (int i = 0; i < mOptionsList.size(); ++i) {
				if (MediaBrowserUtils.areSameOptions(mOptionsList.get(i), options)) {
					mCallbacks.set(i, callback);
					return;
				}
			}
			mCallbacks.add(callback);
			mOptionsList.add(options);
		}
	}
}
