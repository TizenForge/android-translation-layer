package android.service.media;

import android.app.Service;
import android.content.Intent;
import android.media.browse.MediaBrowser;
import android.media.browse.MediaBrowserUtils;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager.RemoteUserInfo;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Process;
import android.os.ResultReceiver;
import android.util.ArrayMap;
import android.util.Log;
import android.util.Pair;
import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;

public abstract class MediaBrowserService extends Service {
	private static final String TAG = "MediaBrowserService";

	public static final String SERVICE_INTERFACE = "android.media.browse.MediaBrowserService";

	public static final String KEY_MEDIA_ITEM = "media_item";

	private static final int RESULT_FLAG_OPTION_NOT_HANDLED = 1 << 0;
	private static final int RESULT_FLAG_ON_LOAD_ITEM_NOT_IMPLEMENTED = 1 << 1;

	private static final int RESULT_ERROR = -1;
	private static final int RESULT_OK = 0;

	private final ArrayMap<IMediaBrowserServiceCallbacks, ConnectionRecord> mConnections = new ArrayMap<>();
	private ConnectionRecord mCurConnection;
	private final Handler mHandler = new Handler();
	private ServiceBinder mBinder;
	MediaSession.Token mSession;

	private class ConnectionRecord {
		String pkg;
		int pid;
		int uid;
		Bundle rootHints;
		IMediaBrowserServiceCallbacks callbacks;
		BrowserRoot root;
		HashMap<String, List<Pair<IBinder, Bundle>>> subscriptions = new HashMap<>();
	}

	public class Result<T> {
		private Object mDebug;
		private boolean mDetachCalled;
		private boolean mSendResultCalled;
		private int mFlags;

		Result(Object debug) {
			mDebug = debug;
		}

		public void sendResult(T result) {
			if (mSendResultCalled) {
				throw new IllegalStateException("sendResult() called twice for: " + mDebug);
			}
			mSendResultCalled = true;
			onResultSent(result, mFlags);
		}

		public void detach() {
			if (mDetachCalled) {
				throw new IllegalStateException("detach() called when detach() had already been called for: " + mDebug);
			}
			if (mSendResultCalled) {
				throw new IllegalStateException("detach() called when sendResult() had already been called for: " + mDebug);
			}
			mDetachCalled = true;
		}

		boolean isDone() {
			return mDetachCalled || mSendResultCalled;
		}

		void setFlags(int flags) {
			mFlags = flags;
		}

		void onResultSent(T result, int flags) {
		}
	}

	private class ServiceBinder extends Binder implements IMediaBrowserService {
		@Override
		public void connect(final String pkg, final Bundle rootHints, final IMediaBrowserServiceCallbacks callbacks) {
			final int pid = Process.myPid();
			final int uid = Process.myUid();
			mHandler.post(new Runnable() {
				@Override
				public void run() {
					mConnections.remove(callbacks);

					final ConnectionRecord connection = new ConnectionRecord();
					connection.pkg = pkg;
					connection.pid = pid;
					connection.uid = uid;
					connection.rootHints = rootHints;
					connection.callbacks = callbacks;

					mCurConnection = connection;
					connection.root = MediaBrowserService.this.onGetRoot(pkg, uid, rootHints);
					mCurConnection = null;

					if (connection.root == null) {
						Log.i(TAG, "No root for client " + pkg + " from service " + getClass().getName());
						callbacks.onConnectFailed();
					} else {
						mConnections.put(callbacks, connection);
						if (mSession != null) {
							callbacks.onConnect(connection.root.getRootId(), mSession, connection.root.getExtras());
						}
					}
				}
			});
		}

		@Override
		public void disconnect(final IMediaBrowserServiceCallbacks callbacks) {
			mHandler.post(new Runnable() {
				@Override
				public void run() {
					mConnections.remove(callbacks);
				}
			});
		}

		@Override
		public void addSubscriptionDeprecated(String id, IMediaBrowserServiceCallbacks callbacks) {
		}

		@Override
		public void addSubscription(final String id, final IBinder token, final Bundle options, final IMediaBrowserServiceCallbacks callbacks) {
			mHandler.post(new Runnable() {
				@Override
				public void run() {
					ConnectionRecord connection = mConnections.get(callbacks);
					if (connection == null) {
						Log.w(TAG, "addSubscription for callback that isn't registered id=" + id);
						return;
					}
					MediaBrowserService.this.addSubscription(id, connection, token, options);
				}
			});
		}

		@Override
		public void removeSubscriptionDeprecated(String id, IMediaBrowserServiceCallbacks callbacks) {
		}

		@Override
		public void removeSubscription(final String id, final IBinder token, final IMediaBrowserServiceCallbacks callbacks) {
			mHandler.post(new Runnable() {
				@Override
				public void run() {
					ConnectionRecord connection = mConnections.get(callbacks);
					if (connection == null) {
						Log.w(TAG, "removeSubscription for callback that isn't registered id=" + id);
						return;
					}
					if (!MediaBrowserService.this.removeSubscription(id, connection, token)) {
						Log.w(TAG, "removeSubscription called for " + id + " which is not subscribed");
					}
				}
			});
		}

		@Override
		public void getMediaItem(final String mediaId, final ResultReceiver receiver, final IMediaBrowserServiceCallbacks callbacks) {
			mHandler.post(new Runnable() {
				@Override
				public void run() {
					ConnectionRecord connection = mConnections.get(callbacks);
					if (connection == null) {
						Log.w(TAG, "getMediaItem for callback that isn't registered id=" + mediaId);
						return;
					}
					performLoadItem(mediaId, connection, receiver);
				}
			});
		}
	}

	@Override
	public void onCreate() {
		super.onCreate();
		mBinder = new ServiceBinder();
	}

	@Override
	public IBinder onBind(Intent intent) {
		if (SERVICE_INTERFACE.equals(intent.getAction())) {
			return mBinder;
		}
		return null;
	}

	@Override
	public void dump(FileDescriptor fd, PrintWriter writer, String[] args) {
	}

	public abstract BrowserRoot onGetRoot(String clientPackageName, int clientUid, Bundle rootHints);

	public abstract void onLoadChildren(String parentId, Result<List<MediaBrowser.MediaItem>> result);

	public void onLoadChildren(String parentId, Result<List<MediaBrowser.MediaItem>> result, Bundle options) {
		result.setFlags(RESULT_FLAG_OPTION_NOT_HANDLED);
		onLoadChildren(parentId, result);
	}

	public void onLoadItem(String itemId, Result<MediaBrowser.MediaItem> result) {
		result.setFlags(RESULT_FLAG_ON_LOAD_ITEM_NOT_IMPLEMENTED);
		result.sendResult(null);
	}

	public void setSessionToken(final MediaSession.Token token) {
		if (token == null) {
			throw new IllegalArgumentException("Session token may not be null.");
		}
		if (mSession != null) {
			throw new IllegalStateException("The session token has already been set.");
		}
		mSession = token;
		mHandler.post(new Runnable() {
			@Override
			public void run() {
				Iterator<ConnectionRecord> iter = mConnections.values().iterator();
				while (iter.hasNext()) {
					ConnectionRecord connection = iter.next();
					connection.callbacks.onConnect(connection.root.getRootId(), token, connection.root.getExtras());
				}
			}
		});
	}

	public MediaSession.Token getSessionToken() {
		return mSession;
	}

	public final Bundle getBrowserRootHints() {
		if (mCurConnection == null) {
			throw new IllegalStateException("This should be called inside of onGetRoot or onLoadChildren or onLoadItem methods");
		}
		return mCurConnection.rootHints == null ? null : new Bundle(mCurConnection.rootHints);
	}

	public final RemoteUserInfo getCurrentBrowserInfo() {
		if (mCurConnection == null) {
			throw new IllegalStateException("This should be called inside of onGetRoot or onLoadChildren or onLoadItem methods");
		}
		return new RemoteUserInfo(mCurConnection.pkg, mCurConnection.pid, mCurConnection.uid);
	}

	public void notifyChildrenChanged(String parentId) {
		notifyChildrenChangedInternal(parentId, null);
	}

	public void notifyChildrenChanged(String parentId, Bundle options) {
		if (options == null) {
			throw new IllegalArgumentException("options cannot be null in notifyChildrenChanged");
		}
		notifyChildrenChangedInternal(parentId, options);
	}

	private void notifyChildrenChangedInternal(final String parentId, final Bundle options) {
		if (parentId == null) {
			throw new IllegalArgumentException("parentId cannot be null in notifyChildrenChanged");
		}
		mHandler.post(new Runnable() {
			@Override
			public void run() {
				for (IMediaBrowserServiceCallbacks binder : mConnections.keySet()) {
					ConnectionRecord connection = mConnections.get(binder);
					List<Pair<IBinder, Bundle>> callbackList = connection.subscriptions.get(parentId);
					if (callbackList != null) {
						for (Pair<IBinder, Bundle> callback : callbackList) {
							if (MediaBrowserUtils.hasDuplicatedItems(options, callback.second)) {
								performLoadChildren(parentId, connection, callback.second);
							}
						}
					}
				}
			}
		});
	}

	private void addSubscription(String id, ConnectionRecord connection, IBinder token, Bundle options) {
		List<Pair<IBinder, Bundle>> callbackList = connection.subscriptions.get(id);
		if (callbackList == null) {
			callbackList = new ArrayList<>();
		}
		for (Pair<IBinder, Bundle> callback : callbackList) {
			if (token == callback.first && MediaBrowserUtils.areSameOptions(options, callback.second)) {
				return;
			}
		}
		callbackList.add(new Pair<>(token, options));
		connection.subscriptions.put(id, callbackList);
		performLoadChildren(id, connection, options);
	}

	private boolean removeSubscription(String id, ConnectionRecord connection, IBinder token) {
		if (token == null) {
			return connection.subscriptions.remove(id) != null;
		}
		boolean removed = false;
		List<Pair<IBinder, Bundle>> callbackList = connection.subscriptions.get(id);
		if (callbackList != null) {
			Iterator<Pair<IBinder, Bundle>> iter = callbackList.iterator();
			while (iter.hasNext()) {
				if (token == iter.next().first) {
					removed = true;
					iter.remove();
				}
			}
			if (callbackList.size() == 0) {
				connection.subscriptions.remove(id);
			}
		}
		return removed;
	}

	private void performLoadChildren(final String parentId, final ConnectionRecord connection, final Bundle options) {
		final Result<List<MediaBrowser.MediaItem>> result = new Result<List<MediaBrowser.MediaItem>>(parentId) {
			@Override
			void onResultSent(List<MediaBrowser.MediaItem> list, int flag) {
				if (mConnections.get(connection.callbacks) != connection) {
					return;
				}
				List<MediaBrowser.MediaItem> filteredList = (flag & RESULT_FLAG_OPTION_NOT_HANDLED) != 0 ? MediaBrowserUtils.applyPagingOptions(list, options) : list;
				connection.callbacks.onLoadChildren(parentId, filteredList, options);
			}
		};

		mCurConnection = connection;
		if (options == null) {
			onLoadChildren(parentId, result);
		} else {
			onLoadChildren(parentId, result, options);
		}
		mCurConnection = null;

		if (!result.isDone()) {
			throw new IllegalStateException("onLoadChildren must call detach() or sendResult() before returning for package=" + connection.pkg + " id=" + parentId);
		}
	}

	private void performLoadItem(String itemId, final ConnectionRecord connection, final ResultReceiver receiver) {
		final Result<MediaBrowser.MediaItem> result = new Result<MediaBrowser.MediaItem>(itemId) {
			@Override
			void onResultSent(MediaBrowser.MediaItem item, int flag) {
				if (mConnections.get(connection.callbacks) != connection) {
					return;
				}
				if ((flag & RESULT_FLAG_ON_LOAD_ITEM_NOT_IMPLEMENTED) != 0) {
					receiver.send(RESULT_ERROR, null);
					return;
				}
				Bundle bundle = new Bundle();
				bundle.putParcelable(KEY_MEDIA_ITEM, item);
				receiver.send(RESULT_OK, bundle);
			}
		};

		mCurConnection = connection;
		onLoadItem(itemId, result);
		mCurConnection = null;

		if (!result.isDone()) {
			throw new IllegalStateException("onLoadItem must call detach() or sendResult() before returning for id=" + itemId);
		}
	}

	public static final class BrowserRoot {
		public static final String EXTRA_RECENT = "android.service.media.extra.RECENT";
		public static final String EXTRA_OFFLINE = "android.service.media.extra.OFFLINE";
		public static final String EXTRA_SUGGESTED = "android.service.media.extra.SUGGESTED";

		private final String mRootId;
		private final Bundle mExtras;

		public BrowserRoot(String rootId, Bundle extras) {
			if (rootId == null) {
				throw new IllegalArgumentException("The root id in BrowserRoot cannot be null. Use null for BrowserRoot instead.");
			}
			mRootId = rootId;
			mExtras = extras;
		}

		public String getRootId() {
			return mRootId;
		}

		public Bundle getExtras() {
			return mExtras;
		}
	}
}
