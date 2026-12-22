package android.webkit;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import java.io.OutputStream;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;

/* Gives the objects of the WebView provider to the classes of Android. The engine of the TV has no access to the cookies
   of one URL, the storage of one origin, the position and the service workers. */
final class WebViewFactory {
	private static Provider provider;

	private WebViewFactory() {}

	static synchronized Provider getProvider() {
		if (provider == null)
			provider = new Provider();
		return provider;
	}

	// As on Android, the callback runs later on the thread of the caller.
	static <T> void answer(final ValueCallback<T> callback, final T value) {
		if (callback == null)
			return;
		new Handler().post(new Runnable() {
			@Override
			public void run() {
				callback.onReceiveValue(value);
			}
		});
	}

	static final class Statics {
		String getDefaultUserAgent(Context context) {
			return AtlWebSettings.USER_AGENT;
		}

		Uri[] parseFileChooserResult(int resultCode, Intent intent) {
			if (resultCode != android.app.Activity.RESULT_OK || intent == null || intent.getData() == null)
				return null;
			return new Uri[] {intent.getData()};
		}
	}

	static final class Provider {
		private final Statics statics = new Statics();
		private final AtlCookieManager cookies = new AtlCookieManager();
		private final Storage storage = new Storage();
		private final Geolocation geolocation = new Geolocation();
		private final Database database = new Database();
		private final ServiceWorkers serviceWorkers = new ServiceWorkers();
		private final Tracing tracing = new Tracing();

		Statics getStatics() {
			return statics;
		}

		AtlCookieManager getCookieManager() {
			return cookies;
		}

		WebStorage getWebStorage() {
			return storage;
		}

		GeolocationPermissions getGeolocationPermissions() {
			return geolocation;
		}

		WebViewDatabase getWebViewDatabase(Context context) {
			return database;
		}

		ServiceWorkerController getServiceWorkerController() {
			return serviceWorkers;
		}

		TracingController getTracingController() {
			return tracing;
		}
	}

	private static final class Storage extends WebStorage {
		@Override
		public void getOrigins(ValueCallback<Map> callback) {
			answer(callback, (Map)new HashMap<String, Origin>());
		}

		@Override
		public void getUsageForOrigin(String origin, ValueCallback<Long> callback) {
			answer(callback, 0L);
		}

		@Override
		public void getQuotaForOrigin(String origin, ValueCallback<Long> callback) {
			answer(callback, 0L);
		}
	}

	private static final class Geolocation extends GeolocationPermissions {
		@Override
		public void getOrigins(ValueCallback<Set<String>> callback) {
			answer(callback, Collections.<String>emptySet());
		}

		@Override
		public void getAllowed(String origin, ValueCallback<Boolean> callback) {
			answer(callback, false);
		}
	}

	private static final class Database extends WebViewDatabase {
		private final Map<String, String[]> passwords = new HashMap<String, String[]>();

		@Override
		public boolean hasUsernamePassword() {
			return false;
		}

		@Override
		public void clearUsernamePassword() {}

		@Override
		public synchronized boolean hasHttpAuthUsernamePassword() {
			return !passwords.isEmpty();
		}

		@Override
		public synchronized void clearHttpAuthUsernamePassword() {
			passwords.clear();
		}

		@Override
		public synchronized void setHttpAuthUsernamePassword(String host, String realm, String username, String password) {
			passwords.put(host + "\n" + realm, new String[] {username, password});
		}

		@Override
		public synchronized String[] getHttpAuthUsernamePassword(String host, String realm) {
			return passwords.get(host + "\n" + realm);
		}

		@Override
		public boolean hasFormData() {
			return false;
		}

		@Override
		public void clearFormData() {}
	}

	private static final class ServiceWorkers extends ServiceWorkerController {
		private final ServiceWorkerWebSettings settings = new WorkerSettings();

		@Override
		public ServiceWorkerWebSettings getServiceWorkerWebSettings() {
			return settings;
		}

		@Override
		public void setServiceWorkerClient(ServiceWorkerClient client) {}
	}

	private static final class WorkerSettings extends ServiceWorkerWebSettings {
		private int cacheMode = WebSettings.LOAD_DEFAULT;
		private boolean contentAccess = true;
		private boolean fileAccess = true;
		private boolean blockLoads;

		@Override
		public void setCacheMode(int mode) {
			cacheMode = mode;
		}

		@Override
		public int getCacheMode() {
			return cacheMode;
		}

		@Override
		public void setAllowContentAccess(boolean allow) {
			contentAccess = allow;
		}

		@Override
		public boolean getAllowContentAccess() {
			return contentAccess;
		}

		@Override
		public void setAllowFileAccess(boolean allow) {
			fileAccess = allow;
		}

		@Override
		public boolean getAllowFileAccess() {
			return fileAccess;
		}

		@Override
		public void setBlockNetworkLoads(boolean flag) {
			blockLoads = flag;
		}

		@Override
		public boolean getBlockNetworkLoads() {
			return blockLoads;
		}
	}

	private static final class Tracing extends TracingController {
		@Override
		public void start(TracingConfig config) {}

		@Override
		public boolean stop(OutputStream output, Executor executor) {
			return false;
		}

		@Override
		public boolean isTracing() {
			return false;
		}
	}
}
