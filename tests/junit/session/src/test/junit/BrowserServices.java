package test.junit;

import android.app.Service;
import android.content.Intent;
import android.media.MediaDescription;
import android.media.browse.MediaBrowser;
import android.media.session.MediaSession;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.service.media.MediaBrowserService;
import java.util.ArrayList;
import java.util.List;

class BrowserServices {
	static MediaBrowser.MediaItem item(String id) {
		return new MediaBrowser.MediaItem(new MediaDescription.Builder().setMediaId(id).setTitle("title " + id).build(), MediaBrowser.MediaItem.FLAG_PLAYABLE);
	}

	static List<MediaBrowser.MediaItem> items(int count) {
		List<MediaBrowser.MediaItem> items = new ArrayList<MediaBrowser.MediaItem>();
		for (int i = 0; i < count; i++)
			items.add(item("c" + i));
		return items;
	}

	private static String thrownBy(Runnable code) {
		try {
			code.run();
			return null;
		} catch (RuntimeException e) {
			return e.getClass().getSimpleName();
		}
	}

	public static class Plain extends Service {
		@Override
		public IBinder onBind(Intent intent) {
			return new Binder();
		}
	}

	public static class NullBinder extends Service {
		@Override
		public IBinder onBind(Intent intent) {
			return null;
		}
	}

	public static class NoRoot extends MediaBrowserService {
		@Override
		public BrowserRoot onGetRoot(String clientPackageName, int clientUid, Bundle rootHints) {
			return null;
		}

		@Override
		public void onLoadChildren(String parentId, Result<List<MediaBrowser.MediaItem>> result) {
			result.sendResult(null);
		}
	}

	public static class NoToken extends MediaBrowserService {
		@Override
		public BrowserRoot onGetRoot(String clientPackageName, int clientUid, Bundle rootHints) {
			return new BrowserRoot("root", null);
		}

		@Override
		public void onLoadChildren(String parentId, Result<List<MediaBrowser.MediaItem>> result) {
			result.sendResult(null);
		}
	}

	public static class NoSuperCreate extends NoToken {
		private MediaSession session;

		@Override
		public void onCreate() {
			session = new MediaSession(this, "no super");
			setSessionToken(session.getSessionToken());
		}

		@Override
		public void onDestroy() {
			session.release();
		}
	}

	public static class Library extends MediaBrowserService {
		static volatile Library running;
		static List<MediaBrowser.MediaItem> sent;
		static final StringBuilder log = new StringBuilder();
		MediaSession session;

		@Override
		public void onCreate() {
			super.onCreate();
			log.setLength(0);
			session = new MediaSession(this, "library");
			setSessionToken(session.getSessionToken());
			running = this;
		}

		@Override
		public BrowserRoot onGetRoot(String clientPackageName, int clientUid, Bundle rootHints) {
			log.append("root ").append(clientPackageName);
			if (rootHints != null) {
				log.append(' ').append(rootHints.getString("hint"));
				rootHints.putString("hint", "changed");
			}
			log.append(';');
			Bundle extras = new Bundle();
			extras.putString("extra", "value");
			return new BrowserRoot("root", extras);
		}

		@Override
		public void onLoadChildren(String parentId, final Result<List<MediaBrowser.MediaItem>> result) {
			log.append("children ").append(parentId).append(';');
			if ("later".equals(parentId)) {
				result.detach();
				new Handler(Looper.getMainLooper()).post(new Runnable() {
					@Override
					public void run() {
						result.sendResult(items(2));
					}
				});
			} else if ("none".equals(parentId)) {
				result.sendResult(null);
			} else {
				sent = items(5);
				result.sendResult(sent);
			}
		}

		@Override
		public void onLoadChildren(String parentId, Result<List<MediaBrowser.MediaItem>> result, Bundle options) {
			if (!"options".equals(parentId)) {
				super.onLoadChildren(parentId, result, options);
				return;
			}
			log.append("children ").append(parentId).append(" page ").append(options.getInt(MediaBrowser.EXTRA_PAGE)).append(';');
			options.putString("service", "added");
			result.sendResult(items(2));
		}

		@Override
		public void onLoadItem(String id, Result<MediaBrowser.MediaItem> result) {
			log.append("item ").append(id).append(';');
			if ("unknown".equals(id))
				super.onLoadItem(id, result);
			else
				result.sendResult("null".equals(id) ? null : item(id));
		}

		@Override
		public void onDestroy() {
			session.release();
			running = null;
			super.onDestroy();
		}
	}

	public static class ChecksApi extends MediaBrowserService {
		static final StringBuilder log = new StringBuilder();
		private MediaSession session;

		@Override
		public void onCreate() {
			super.onCreate();
			log.setLength(0);
			log.append("hints outside ").append(thrownBy(new Runnable() {
				@Override
				public void run() {
					getBrowserRootHints();
				}
			}));
			log.append("; token ").append(getSessionToken());
			session = new MediaSession(this, "api");
			setSessionToken(session.getSessionToken());
			log.append("; token kept ").append(getSessionToken() == session.getSessionToken());
			log.append("; token again ").append(thrownBy(new Runnable() {
				@Override
				public void run() {
					setSessionToken(session.getSessionToken());
				}
			}));
			log.append("; null token ").append(thrownBy(new Runnable() {
				@Override
				public void run() {
					setSessionToken(null);
				}
			}));
		}

		@Override
		public BrowserRoot onGetRoot(String clientPackageName, int clientUid, Bundle rootHints) {
			log.append("; hints inside ").append(getBrowserRootHints().getString("hint"));
			log.append("; browser ").append(getCurrentBrowserInfo().getPackageName().equals(clientPackageName));
			return new BrowserRoot("root", null);
		}

		@Override
		public void onLoadChildren(String parentId, final Result<List<MediaBrowser.MediaItem>> result) {
			result.sendResult(items(1));
			log.append("; result again ").append(thrownBy(new Runnable() {
				@Override
				public void run() {
					result.sendResult(null);
				}
			}));
		}

		@Override
		public void onDestroy() {
			session.release();
			super.onDestroy();
		}
	}
}
