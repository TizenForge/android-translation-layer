package android.net;

import android.app.ActivityThread;
import android.app.PendingIntent;
import android.content.Intent;
import android.net.NetworkInfo.DetailedState;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.util.Log;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;

public class ConnectivityManager {
	public static final String CONNECTIVITY_ACTION = "android.net.conn.CONNECTIVITY_CHANGE";
	public static final String ACTION_CAPTIVE_PORTAL_SIGN_IN = "android.net.conn.CAPTIVE_PORTAL";
	public static final String EXTRA_NETWORK_INFO = "networkInfo";
	public static final String EXTRA_NETWORK_TYPE = "networkType";
	public static final String EXTRA_IS_FAILOVER = "isFailover";
	public static final String EXTRA_OTHER_NETWORK_INFO = "otherNetwork";
	public static final String EXTRA_NO_CONNECTIVITY = "noConnectivity";
	public static final String EXTRA_REASON = "reason";
	public static final String EXTRA_EXTRA_INFO = "extraInfo";
	public static final String EXTRA_INET_CONDITION = "inetCondition";
	public static final String EXTRA_CAPTIVE_PORTAL = "android.net.extra.CAPTIVE_PORTAL";
	public static final String EXTRA_CAPTIVE_PORTAL_URL = "android.net.extra.CAPTIVE_PORTAL_URL";
	public static final String EXTRA_CAPTIVE_PORTAL_PROBE_SPEC = "android.net.extra.CAPTIVE_PORTAL_PROBE_SPEC";
	public static final String EXTRA_CAPTIVE_PORTAL_USER_AGENT = "android.net.extra.CAPTIVE_PORTAL_USER_AGENT";
	public static final String ACTION_DATA_ACTIVITY_CHANGE = "android.net.conn.DATA_ACTIVITY_CHANGE";
	public static final String EXTRA_DEVICE_TYPE = "deviceType";
	public static final String EXTRA_IS_ACTIVE = "isActive";
	public static final String EXTRA_REALTIME_NS = "tsNanos";
	public static final String ACTION_BACKGROUND_DATA_SETTING_CHANGED = "android.net.conn.BACKGROUND_DATA_SETTING_CHANGED";
	public static final String ACTION_CAPTIVE_PORTAL_TEST_COMPLETED = "android.net.conn.CAPTIVE_PORTAL_TEST_COMPLETED";
	public static final String EXTRA_IS_CAPTIVE_PORTAL = "captivePortal";
	public static final String ACTION_PROMPT_UNVALIDATED = "android.net.action.PROMPT_UNVALIDATED";
	public static final String ACTION_PROMPT_LOST_VALIDATION = "android.net.action.PROMPT_LOST_VALIDATION";
	public static final String ACTION_PROMPT_PARTIAL_CONNECTIVITY = "android.net.action.PROMPT_PARTIAL_CONNECTIVITY";
	public static final String ACTION_CLEAR_DNS_CACHE = "android.net.action.CLEAR_DNS_CACHE";
	public static final int TYPE_NONE = -1;
	public static final int TYPE_MOBILE = 0;
	public static final int TYPE_WIFI = 1;
	public static final int TYPE_MOBILE_MMS = 2;
	public static final int TYPE_MOBILE_SUPL = 3;
	public static final int TYPE_MOBILE_DUN = 4;
	public static final int TYPE_MOBILE_HIPRI = 5;
	public static final int TYPE_WIMAX = 6;
	public static final int TYPE_BLUETOOTH = 7;
	public static final int TYPE_DUMMY = 8;
	public static final int TYPE_ETHERNET = 9;
	public static final int TYPE_MOBILE_FOTA = 10;
	public static final int TYPE_MOBILE_IMS = 11;
	public static final int TYPE_MOBILE_CBS = 12;
	public static final int TYPE_WIFI_P2P = 13;
	public static final int TYPE_MOBILE_IA = 14;
	public static final int TYPE_MOBILE_EMERGENCY = 15;
	public static final int TYPE_PROXY = 16;
	public static final int TYPE_VPN = 17;
	public static final int TYPE_TEST = 18;
	public static final int DEFAULT_NETWORK_PREFERENCE = TYPE_WIFI;
	public static final int REQUEST_ID_UNSET = 0;
	public static final int NETID_UNSET = 0;
	public static final String EXTRA_NETWORK = "android.net.extra.NETWORK";
	public static final String EXTRA_NETWORK_REQUEST = "android.net.extra.NETWORK_REQUEST";
	public static final int MULTIPATH_PREFERENCE_HANDOVER = 1 << 0;
	public static final int MULTIPATH_PREFERENCE_RELIABILITY = 1 << 1;
	public static final int MULTIPATH_PREFERENCE_PERFORMANCE = 1 << 2;
	public static final int MULTIPATH_PREFERENCE_UNMETERED = MULTIPATH_PREFERENCE_HANDOVER | MULTIPATH_PREFERENCE_RELIABILITY | MULTIPATH_PREFERENCE_PERFORMANCE;
	public static final int RESTRICT_BACKGROUND_STATUS_DISABLED = 1;
	public static final int RESTRICT_BACKGROUND_STATUS_WHITELISTED = 2;
	public static final int RESTRICT_BACKGROUND_STATUS_ENABLED = 3;
	public static final String ACTION_RESTRICT_BACKGROUND_CHANGED = "android.net.conn.RESTRICT_BACKGROUND_CHANGED";


	private static final String TAG = "ConnectivityManager";
	private static final int POLL_MS = 2000;
	private static final int NETWORK_ID = 100;
	private static final NetworkRequest DEFAULT_REQUEST = new NetworkRequest.Builder().clearCapabilities().build();
	private static final NetworkRequest ALREADY_UNREGISTERED = new NetworkRequest.Builder().clearCapabilities().build();
	private static final ArrayList<Registration> sCallbacks = new ArrayList<Registration>();
	private static final ConnectivityManager sPoller = new ConnectivityManager();
	private static final HashMap<PendingIntent, IntentCallback> intentCallbacks = new HashMap<PendingIntent, IntentCallback>();
	private static Handler sDefaultHandler;
	private static int sPolledType = TYPE_NONE;
	private static final Runnable sPoll = new Runnable() {
		@Override
		public void run() {
			poll();
		}
	};

	public static class NetworkCallback {
		public static final int FLAG_INCLUDE_LOCATION_INFO = 1;

		private NetworkRequest networkRequest;

		public NetworkCallback() {}

		public NetworkCallback(int flags) {
			if ((flags & FLAG_INCLUDE_LOCATION_INFO) != flags)
				throw new IllegalArgumentException("Invalid flags");
		}

		/** @hide */
		public void onAvailable(Network network, NetworkCapabilities networkCapabilities, LinkProperties linkProperties, boolean blocked) {
			onAvailable(network);
			onCapabilitiesChanged(network, networkCapabilities);
			onLinkPropertiesChanged(network, linkProperties);
		}

		public void onAvailable(Network network) {}

		public void onLosing(Network network, int maxMsToLive) {}

		public void onLost(Network network) {}

		public void onUnavailable() {}

		public void onCapabilitiesChanged(Network network, NetworkCapabilities networkCapabilities) {}

		public void onLinkPropertiesChanged(Network network, LinkProperties linkProperties) {}

		public void onBlockedStatusChanged(Network network, boolean blocked) {}
	}

	// Sends the intent of an app for each network that satisfies the request.
	private class IntentCallback extends NetworkCallback {
		final PendingIntent operation;
		final NetworkRequest request;
		final boolean once;

		IntentCallback(PendingIntent operation, NetworkRequest request, boolean once) {
			this.operation = operation;
			this.request = request;
			this.once = once;
		}

		@Override
		public void onAvailable(Network network) {
			Intent intent = new Intent().putExtra(EXTRA_NETWORK, network).putExtra(EXTRA_NETWORK_REQUEST, request);
			try {
				operation.send(ActivityThread.currentApplication(), 0, intent);
			} catch (PendingIntent.CanceledException e) {
				unregisterNetworkCallback(operation);
				return;
			}
			if (once)
				unregisterNetworkCallback(operation);
		}
	}

	private static class Registration {
		final NetworkCallback callback;
		final Handler handler;
		final NetworkRequest request;
		boolean registered = true;

		Registration(NetworkRequest request, NetworkCallback callback, Handler handler) {
			this.request = request;
			this.callback = callback;
			this.handler = handler;
		}
	}

	private static synchronized Handler getDefaultHandler() {
		if (sDefaultHandler == null) {
			HandlerThread thread = new HandlerThread("ConnectivityThread");
			thread.start();
			sDefaultHandler = new Handler(thread.getLooper());
		}
		return sDefaultHandler;
	}

	private static boolean isRegistered(Registration registration) {
		synchronized (sCallbacks) {
			return registration.registered;
		}
	}

	public static String getNetworkTypeName(int type) {
		switch (type) {
		case TYPE_NONE:
				return "NONE";
			case TYPE_MOBILE:
				return "MOBILE";
			case TYPE_WIFI:
				return "WIFI";
			case TYPE_MOBILE_MMS:
				return "MOBILE_MMS";
			case TYPE_MOBILE_SUPL:
				return "MOBILE_SUPL";
			case TYPE_MOBILE_DUN:
				return "MOBILE_DUN";
			case TYPE_MOBILE_HIPRI:
				return "MOBILE_HIPRI";
			case TYPE_WIMAX:
				return "WIMAX";
			case TYPE_BLUETOOTH:
				return "BLUETOOTH";
			case TYPE_DUMMY:
				return "DUMMY";
			case TYPE_ETHERNET:
				return "ETHERNET";
			case TYPE_MOBILE_FOTA:
				return "MOBILE_FOTA";
			case TYPE_MOBILE_IMS:
				return "MOBILE_IMS";
			case TYPE_MOBILE_CBS:
				return "MOBILE_CBS";
			case TYPE_WIFI_P2P:
				return "WIFI_P2P";
			case TYPE_MOBILE_IA:
				return "MOBILE_IA";
			case TYPE_MOBILE_EMERGENCY:
				return "MOBILE_EMERGENCY";
			case TYPE_PROXY:
				return "PROXY";
			case TYPE_VPN:
				return "VPN";
			default:
				return Integer.toString(type);
		}
	}

	private static String defaultRouteInterface() {
		String best = null;
		long bestMetric = Long.MAX_VALUE;
		try (BufferedReader reader = new BufferedReader(new FileReader("/proc/net/route"))) {
			reader.readLine();
			String line;
			while ((line = reader.readLine()) != null) {
				String[] f = line.trim().split("\\s+");
				if (f.length < 8 || !"00000000".equals(f[1]) || !"00000000".equals(f[7]))
					continue;
				if ((Integer.parseInt(f[3], 16) & 1) == 0)
					continue;
				long metric = Long.parseLong(f[6]);
				if (metric < bestMetric) {
					best = f[0];
					bestMetric = metric;
				}
			}
		} catch (IOException | NumberFormatException e) {
			return null;
		}
		return best;
	}

	private int getActiveType() {
		if (!nativeGetNetworkAvailable())
			return TYPE_NONE;
		String iface = defaultRouteInterface();
		if (iface == null || new File("/sys/class/net/" + iface + "/wireless").exists()
		    || new File("/sys/class/net/" + iface + "/phy80211").exists())
			return TYPE_WIFI;
		return TYPE_ETHERNET;
	}

	private static NetworkInfo createNetworkInfo(int type, DetailedState state) {
		NetworkInfo info = new NetworkInfo(type, state == DetailedState.CONNECTED ? TYPE_NONE : 0, getNetworkTypeName(type), "");
		info.setDetailedState(state, null, null);
		info.setIsAvailable(true);
		return info;
	}

	private NetworkCapabilities createCapabilities(int type) {
		NetworkCapabilities capabilities = new NetworkCapabilities();
		capabilities.addTransportType(type == TYPE_ETHERNET ? NetworkCapabilities.TRANSPORT_ETHERNET : NetworkCapabilities.TRANSPORT_WIFI);
		capabilities.addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
		if (!isActiveNetworkMetered())
			capabilities.addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
		capabilities.addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
		capabilities.addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING);
		capabilities.addCapability(NetworkCapabilities.NET_CAPABILITY_FOREGROUND);
		capabilities.addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_CONGESTED);
		capabilities.addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED);
		capabilities.addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VCN_MANAGED);
		return capabilities;
	}

	public NetworkInfo getNetworkInfo(int networkType) {
		int type = getActiveType();
		if (networkType == type)
			return createNetworkInfo(type, DetailedState.CONNECTED);
		if (networkType == TYPE_WIFI || networkType == TYPE_ETHERNET)
			return createNetworkInfo(networkType, DetailedState.DISCONNECTED);
		return null;
	}

	// Only an active VPN app gets the owner of a connection.
	public int getConnectionOwnerUid(int protocol, InetSocketAddress local, InetSocketAddress remote) {
		return Process.INVALID_UID;
	}

	public NetworkInfo getNetworkInfo(Network network) {
		if (network == null || !network.equals(new Network(NETWORK_ID)))
			return null;
		return getActiveNetworkInfo();
	}

	public NetworkInfo getActiveNetworkInfo() {
		int type = getActiveType();
		return type == TYPE_NONE ? null : createNetworkInfo(type, DetailedState.CONNECTED);
	}

	// Tizen does not mark Wi-Fi or Ethernet as metered, and the TV has no cellular modem
	public boolean isActiveNetworkMetered() {
		return false;
	}

	protected native boolean nativeGetNetworkAvailable();

	public NetworkInfo[] getAllNetworkInfo() {
		NetworkInfo info = getActiveNetworkInfo();
		return info == null ? new NetworkInfo[0] : new NetworkInfo[] {info};
	}

	public Network getActiveNetwork() {
		return nativeGetNetworkAvailable() ? new Network(NETWORK_ID) : null;
	}

	public Network[] getAllNetworks() {
		Network network = getActiveNetwork();
		return network == null ? new Network[0] : new Network[] {network};
	}

	public NetworkCapabilities getNetworkCapabilities(Network network) {
		if (network == null || !network.equals(new Network(NETWORK_ID)))
			return null;
		int type = getActiveType();
		return type == TYPE_NONE ? null : createCapabilities(type);
	}

	private static boolean satisfies(int type, Registration registration) {
		return type != TYPE_NONE && registration.request.canBeSatisfiedBy(sPoller.createCapabilities(type));
	}

	private static void dispatchAvailable(final Registration registration, final int type) {
		final NetworkCapabilities capabilities = sPoller.createCapabilities(type);
		registration.handler.post(new Runnable() {
			@Override
			public void run() {
				if (!isRegistered(registration))
					return;
				Network network = new Network(NETWORK_ID);
				registration.callback.onAvailable(network, capabilities, AtlLinkProperties.read(), false);
				registration.callback.onBlockedStatusChanged(network, false);
			}
		});
	}

	private static void dispatchLost(final Registration registration) {
		registration.handler.post(new Runnable() {
			@Override
			public void run() {
				if (!isRegistered(registration))
					return;
				registration.callback.onLost(new Network(NETWORK_ID));
			}
		});
	}

	private static void poll() {
		int type = sPoller.getActiveType();
		int previous;
		ArrayList<Registration> registrations;
		synchronized (sCallbacks) {
			if (sCallbacks.isEmpty())
				return;
			registrations = new ArrayList<Registration>(sCallbacks);
			previous = sPolledType;
			sPolledType = type;
			getDefaultHandler().postDelayed(sPoll, POLL_MS);
		}
		if (type == previous)
			return;
		for (Registration registration : registrations) {
			if (satisfies(previous, registration))
				dispatchLost(registration);
			if (satisfies(type, registration))
				dispatchAvailable(registration, type);
		}
	}

	private void register(NetworkRequest request, NetworkCallback callback, Handler handler) {
		register(request, callback, handler, 0);
	}

	private void register(NetworkRequest request, final NetworkCallback callback, Handler handler, int timeoutMs) {
		if (callback == null)
			throw new IllegalArgumentException("null NetworkCallback");
		if (request == null)
			throw new IllegalArgumentException("null NetworkRequest");
		if (handler == null)
			handler = getDefaultHandler();
		int type = getActiveType();
		final Registration registration = new Registration(request, callback, handler);
		synchronized (sCallbacks) {
			if (callback.networkRequest != null && callback.networkRequest != ALREADY_UNREGISTERED)
				Log.e(TAG, "NetworkCallback was already registered");
			callback.networkRequest = request;
			if (sCallbacks.isEmpty()) {
				sPolledType = type;
				getDefaultHandler().postDelayed(sPoll, POLL_MS);
			}
			sCallbacks.add(registration);
		}
		if (satisfies(type, registration)) {
			dispatchAvailable(registration, type);
		} else if (timeoutMs > 0) {
			handler.postDelayed(new Runnable() {
				@Override
				public void run() {
					if (!isRegistered(registration) || satisfies(sPoller.getActiveType(), registration))
						return;
					unregisterNetworkCallback(callback);
					callback.onUnavailable();
				}
			}, timeoutMs);
		}
	}

	public void registerNetworkCallback(NetworkRequest request, NetworkCallback callback) {
		register(request, callback, null);
	}

	public void registerNetworkCallback(NetworkRequest request, NetworkCallback callback, Handler handler) {
		register(request, callback, handler);
	}

	public void registerDefaultNetworkCallback(NetworkCallback callback) {
		register(DEFAULT_REQUEST, callback, null);
	}

	public void registerDefaultNetworkCallback(NetworkCallback callback, Handler handler) {
		register(DEFAULT_REQUEST, callback, handler);
	}

	public void requestNetwork(NetworkRequest request, NetworkCallback callback) {
		register(request, callback, null);
	}

	public void requestNetwork(NetworkRequest request, NetworkCallback callback, Handler handler) {
		register(request, callback, handler);
	}

	private static int checkTimeout(int timeoutMs) {
		if (timeoutMs <= 0)
			throw new IllegalArgumentException("timeoutMs must be strictly positive.");
		return timeoutMs;
	}

	public void requestNetwork(NetworkRequest request, NetworkCallback callback, int timeoutMs) {
		register(request, callback, null, checkTimeout(timeoutMs));
	}

	public void requestNetwork(NetworkRequest request, NetworkCallback callback, Handler handler, int timeoutMs) {
		register(request, callback, handler, checkTimeout(timeoutMs));
	}

	public void registerBestMatchingNetworkCallback(NetworkRequest request, NetworkCallback callback, Handler handler) {
		register(request, callback, handler);
	}

	private void register(NetworkRequest request, PendingIntent operation, boolean once) {
		if (operation == null)
			throw new IllegalArgumentException("PendingIntent cannot be null.");
		IntentCallback callback = new IntentCallback(operation, request, once);
		IntentCallback old;
		synchronized (intentCallbacks) {
			old = intentCallbacks.put(operation, callback);
		}
		if (old != null)
			unregisterNetworkCallback(old);
		register(request, callback, null);
	}

	public void registerNetworkCallback(NetworkRequest request, PendingIntent operation) {
		register(request, operation, false);
	}

	public void requestNetwork(NetworkRequest request, PendingIntent operation) {
		register(request, operation, true);
	}

	public void unregisterNetworkCallback(PendingIntent operation) {
		if (operation == null)
			throw new IllegalArgumentException("PendingIntent cannot be null.");
		IntentCallback callback;
		synchronized (intentCallbacks) {
			callback = intentCallbacks.remove(operation);
		}
		if (callback != null)
			unregisterNetworkCallback(callback);
	}

	public void releaseNetworkRequest(PendingIntent operation) {
		unregisterNetworkCallback(operation);
	}

	public void unregisterNetworkCallback(NetworkCallback callback) {
		if (callback == null)
			throw new IllegalArgumentException("null NetworkCallback");
		synchronized (sCallbacks) {
			if (callback.networkRequest == null)
				throw new IllegalArgumentException("NetworkCallback was not registered");
			if (callback.networkRequest == ALREADY_UNREGISTERED) {
				Log.d(TAG, "NetworkCallback was already unregistered");
				return;
			}
			Iterator<Registration> it = sCallbacks.iterator();
			while (it.hasNext()) {
				Registration registration = it.next();
				if (registration.callback == callback) {
					registration.registered = false;
					it.remove();
				}
			}
			callback.networkRequest = ALREADY_UNREGISTERED;
			if (sCallbacks.isEmpty())
				getDefaultHandler().removeCallbacks(sPoll);
		}
	}

	static ConnectivityManager getInstanceOrNull() {
		return sPoller;
	}

	/** @hide */
	public ProxyInfo getProxyForNetwork(Network network) {
		return systemProxy();
	}

	public ProxyInfo getDefaultProxy() {
		return systemProxy();
	}

	// The proxy of the TV network, as "host:port" with an optional "http://" in front.
	static ProxyInfo systemProxy() {
		String text = android.os.SystemProperties.native_setting(android.os.SystemProperties.SETTING_PROXY);
		if (text == null)
			return null;
		text = text.trim();
		int scheme = text.indexOf("://");
		if (scheme >= 0)
			text = text.substring(scheme + 3);
		if (text.endsWith("/"))
			text = text.substring(0, text.length() - 1);
		int colon = text.lastIndexOf(':');
		int port = 80;
		String host = text;
		if (colon > 0 && text.indexOf(']', colon) < 0) {
			try {
				port = Integer.parseInt(text.substring(colon + 1));
				host = text.substring(0, colon);
			} catch (NumberFormatException e) {
				return null;
			}
		}
		if (host.isEmpty() || port <= 0 || port > 65535)
			return null;
		return ProxyInfo.buildDirectProxy(host, port);
	}

	/** @hide As Proxy.setHttpProxySystemProperty, so that the Java HTTP clients use the proxy of the TV. */
	public static void applySystemProxy() {
		ProxyInfo proxy = systemProxy();
		if (proxy == null)
			return;
		String port = Integer.toString(proxy.getPort());
		System.setProperty("http.proxyHost", proxy.getHost());
		System.setProperty("http.proxyPort", port);
		System.setProperty("https.proxyHost", proxy.getHost());
		System.setProperty("https.proxyPort", port);
		Log.i("ConnectivityManager", "proxy " + proxy.getHost() + ":" + port);
	}

	public LinkProperties getLinkProperties(Network network) {
		if (network == null || !network.equals(getActiveNetwork()))
			return null;
		return AtlLinkProperties.read();
	}

	public interface OnNetworkActiveListener {
		void onNetworkActive();
	}

	private final java.util.Set<OnNetworkActiveListener> activeListeners = new java.util.HashSet<>();

	public void addDefaultNetworkActiveListener(OnNetworkActiveListener l) {
		synchronized (activeListeners) {
			activeListeners.add(l);
		}
	}

	public void removeDefaultNetworkActiveListener(OnNetworkActiveListener l) {
		synchronized (activeListeners) {
			if (!activeListeners.remove(l))
				throw new IllegalArgumentException("Listener was not registered.");
		}
	}


	public boolean bindProcessToNetwork(Network network) {
		return setProcessDefaultNetwork(network);
	}

	public Network getBoundNetworkForProcess() {
		return getProcessDefaultNetwork();
	}

	@Deprecated
	public static boolean setProcessDefaultNetwork(Network network) {
		return NetworkUtils.bindProcessToNetwork(network == null ? NETID_UNSET : network.netId);
	}

	@Deprecated
	public static Network getProcessDefaultNetwork() {
		int id = NetworkUtils.getBoundNetworkForProcess();
		return id == NETID_UNSET ? null : new Network(id);
	}

	public static boolean isNetworkTypeValid(int networkType) {
		return networkType >= TYPE_MOBILE && networkType <= TYPE_TEST;
	}

	@Deprecated
	public void setNetworkPreference(int preference) {}

	@Deprecated
	public int getNetworkPreference() {
		return TYPE_NONE;
	}

	@Deprecated
	public boolean getBackgroundDataSetting() {
		return true;
	}

	public int getMultipathPreference(Network network) {
		return MULTIPATH_PREFERENCE_UNMETERED;
	}

	public boolean requestBandwidthUpdate(Network network) {
		return network != null && network.equals(getActiveNetwork());
	}

	@Deprecated
	public void reportBadNetwork(Network network) {}

	public int getRestrictBackgroundStatus() {
		return RESTRICT_BACKGROUND_STATUS_DISABLED;
	}

	public boolean isDefaultNetworkActive() {
		return nativeGetNetworkAvailable();
	}

	public void reportNetworkConnectivity(Network network, boolean hasConnectivity) {}
}
