package android.net.wifi;

import android.net.DhcpInfo;
import java.util.ArrayList;
import java.util.List;

public class WifiManager {

	public static final int WIFI_STATE_DISABLED = 1;
	public static final int WIFI_STATE_DISABLING = 0;
	public static final int WIFI_STATE_ENABLED = 3;
	public static final int WIFI_STATE_ENABLING = 2;
	public static final int WIFI_STATE_UNKNOWN = 4;

	// The radio of the TV stays on, so a lock only counts its holds as on Android.
	private static final class Holds {
		private final String name;
		private boolean referenceCounted = true;
		private int count;
		private boolean held;

		Holds(String name) {
			this.name = name;
		}

		synchronized void setReferenceCounted(boolean referenceCounted) {
			this.referenceCounted = referenceCounted;
		}

		synchronized void acquire() {
			if (referenceCounted)
				count++;
			held = true;
		}

		synchronized void release() {
			if (!referenceCounted || --count == 0)
				held = false;
			if (count < 0)
				throw new RuntimeException(name + " under-locked");
		}

		synchronized boolean isHeld() {
			return held;
		}
	}

	public class WifiLock {
		private final Holds holds = new Holds("WifiLock");

		WifiLock() {}

		public void setReferenceCounted(boolean referenceCounted) {
			holds.setReferenceCounted(referenceCounted);
		}

		public void acquire() {
			holds.acquire();
		}

		public void release() {
			holds.release();
		}

		public boolean isHeld() {
			return holds.isHeld();
		}
	}

	public class MulticastLock {
		private final Holds holds = new Holds("MulticastLock");

		MulticastLock() {}

		public void setReferenceCounted(boolean referenceCounted) {
			holds.setReferenceCounted(referenceCounted);
		}

		public void acquire() {
			holds.acquire();
		}

		public void release() {
			holds.release();
		}

		public boolean isHeld() {
			return holds.isHeld();
		}
	}

	public MulticastLock createMulticastLock(String tag) {
		return new MulticastLock();
	}

	public WifiLock createWifiLock(int lockType, String tag) {
		return new WifiLock();
	}

	public WifiLock createWifiLock(String tag) {
		return new WifiLock();
	}

	public WifiInfo getConnectionInfo() {
		return WifiInfo.read(WifiInfo.wirelessInterface());
	}

	// a wireless interface that is up means the radio is on
	public int getWifiState() {
		String iface = WifiInfo.wirelessInterface();
		return iface != null && WifiInfo.isUp(iface) ? WIFI_STATE_ENABLED : WIFI_STATE_DISABLED;
	}

	public boolean isWifiEnabled() {
		return getWifiState() == WIFI_STATE_ENABLED;
	}

	private static final int MIN_RSSI = -100;
	private static final int MAX_RSSI = -55;

	public static int calculateSignalLevel(int rssi, int numLevels) {
		if (rssi <= MIN_RSSI) {
			return 0;
		} else if (rssi >= MAX_RSSI) {
			return numLevels - 1;
		} else {
			float inputRange = (MAX_RSSI - MIN_RSSI);
			float outputRange = (numLevels - 1);
			return (int)((float)(rssi - MIN_RSSI) * outputRange / inputRange);
		}
	}

	public DhcpInfo getDhcpInfo() {
		DhcpInfo info = new DhcpInfo();
		info.ipAddress = getConnectionInfo().getIpAddress();
		return info;
	}

	// Android 10 and later give an app without the location permission no networks, and an app cannot change them.
	public List<WifiConfiguration> getConfiguredNetworks() {
		return new ArrayList<>();
	}

	public List<ScanResult> getScanResults() {
		return new ArrayList<>();
	}

	public boolean startScan() {
		return false;
	}

	public int addNetwork(WifiConfiguration config) {
		return -1;
	}

	public int updateNetwork(WifiConfiguration config) {
		return -1;
	}

	public boolean enableNetwork(int networkId, boolean attemptConnect) {
		return false;
	}

	public boolean removeNetwork(int networkId) {
		return false;
	}

	public boolean saveConfiguration() {
		return false;
	}

	public boolean reconnect() {
		return false;
	}

	// apps of API 29 and later cannot switch the radio either
	public boolean setWifiEnabled(boolean enabled) {
		return false;
	}
}
