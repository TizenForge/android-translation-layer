package android.net.wifi;

import java.io.File;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Enumeration;
import libcore.io.IoUtils;

/* The Wi-Fi connection of the TV from the Linux wireless interface. Android gives an app without the location
   permission the same placeholder SSID, BSSID and MAC address. */
public class WifiInfo {
	public static final String UNKNOWN_SSID = "<unknown ssid>";
	/** @hide */
	public static final String DEFAULT_MAC_ADDRESS = "02:00:00:00:00:00";
	public static final int LINK_SPEED_UNKNOWN = -1;
	public static final int INVALID_RSSI = -127;

	private int mRssi = INVALID_RSSI;
	private int mIpAddress;
	private boolean mConnected;

	public WifiInfo() {}

	static String wirelessInterface() {
		String[] names = new File("/sys/class/net").list();
		if (names == null)
			return null;
		for (String name : names) {
			if (new File("/sys/class/net/" + name + "/wireless").exists() || new File("/sys/class/net/" + name + "/phy80211").exists())
				return name;
		}
		return null;
	}

	static boolean isUp(String iface) {
		try {
			return (Integer.decode(IoUtils.readFileAsString("/sys/class/net/" + iface + "/flags").trim()) & 1) != 0;
		} catch (IOException | NumberFormatException e) {
			return false;
		}
	}

	static WifiInfo read(String iface) {
		WifiInfo info = new WifiInfo();
		if (iface == null)
			return info;
		// /proc/net/wireless: "wlan0: 0000   54.  -56.  -256 ..." with the level in dBm
		try {
			for (String line : IoUtils.readFileAsString("/proc/net/wireless").split("\n")) {
				String[] f = line.trim().split("\\s+");
				if (f.length >= 4 && f[0].equals(iface + ":")) {
					int level = (int)Float.parseFloat(f[3]);
					// some drivers give the dBm level as an unsigned byte, for example 188 for -68
					info.mRssi = level > 0 ? level - 256 : level;
				}
			}
		} catch (IOException | NumberFormatException e) {
		}
		try {
			NetworkInterface network = NetworkInterface.getByName(iface);
			Enumeration<InetAddress> addresses = network == null ? null : network.getInetAddresses();
			while (addresses != null && addresses.hasMoreElements()) {
				InetAddress address = addresses.nextElement();
				if (address instanceof Inet4Address) {
					byte[] b = address.getAddress();
					// Android packs the address in the byte order of the network
					info.mIpAddress = (b[0] & 0xff) | (b[1] & 0xff) << 8 | (b[2] & 0xff) << 16 | (b[3] & 0xff) << 24;
				}
			}
		} catch (java.net.SocketException e) {
		}
		info.mConnected = info.mIpAddress != 0;
		if (!info.mConnected)
			info.mRssi = INVALID_RSSI;
		return info;
	}

	public String getSSID() {
		return UNKNOWN_SSID;
	}

	public String getBSSID() {
		return mConnected ? DEFAULT_MAC_ADDRESS : null;
	}

	public String getMacAddress() {
		return DEFAULT_MAC_ADDRESS;
	}

	public int getRssi() {
		return mRssi;
	}

	public int getIpAddress() {
		return mIpAddress;
	}

	public int getNetworkId() {
		return -1;
	}

	public int getLinkSpeed() {
		return LINK_SPEED_UNKNOWN;
	}

	public int getFrequency() {
		return -1;
	}

	public boolean getHiddenSSID() {
		return false;
	}
}
