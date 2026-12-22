package android.net;

import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.system.OsConstants;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.Socket;

/** Tizen gives an app no VPN. Like on an Android TV without the VPN dialog, no activity answers the intent of prepare, and establish gives null. */
public class VpnService extends Service {
	public static final String SERVICE_INTERFACE = "android.net.VpnService";
	public static final String SERVICE_META_DATA_SUPPORTS_ALWAYS_ON = "android.net.VpnService.SUPPORTS_ALWAYS_ON";

	public static Intent prepare(Context context) {
		return new Intent().setClassName("com.android.vpndialogs", "com.android.vpndialogs.ConfirmDialog");
	}

	// No VPN runs, so each socket is already outside of a VPN.
	public boolean protect(int socket) {
		return true;
	}

	public boolean protect(Socket socket) {
		return true;
	}

	public boolean protect(DatagramSocket socket) {
		return true;
	}

	public boolean addAddress(InetAddress address, int prefixLength) {
		check(address, prefixLength);
		return false;
	}

	public boolean removeAddress(InetAddress address, int prefixLength) {
		check(address, prefixLength);
		return false;
	}

	public boolean setUnderlyingNetworks(Network[] networks) {
		return false;
	}

	public final boolean isAlwaysOn() {
		return false;
	}

	public final boolean isLockdownEnabled() {
		return false;
	}

	@Override
	public IBinder onBind(Intent intent) {
		return intent != null && SERVICE_INTERFACE.equals(intent.getAction()) ? new Callback() : null;
	}

	public void onRevoke() {
		stopSelf();
	}

	private class Callback extends Binder {
		@Override
		protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
			if (code != IBinder.LAST_CALL_TRANSACTION)
				return false;
			onRevoke();
			return true;
		}
	}

	private static void check(InetAddress address, int prefixLength) {
		if (address.isLoopbackAddress())
			throw new IllegalArgumentException("Bad address");
		if (prefixLength < 0 || prefixLength > (address instanceof Inet4Address ? 32 : 128))
			throw new IllegalArgumentException("Bad prefixLength");
	}

	/** Checks the arguments as Android does. No part of ATL reads the values. */
	public class Builder {
		private boolean allowed;
		private boolean disallowed;

		public Builder setSession(String session) {
			return this;
		}

		public Builder setConfigureIntent(PendingIntent intent) {
			return this;
		}

		public Builder setMtu(int mtu) {
			if (mtu <= 0)
				throw new IllegalArgumentException("Bad mtu");
			return this;
		}

		public Builder setHttpProxy(ProxyInfo proxyInfo) {
			return this;
		}

		public Builder addAddress(InetAddress address, int prefixLength) {
			check(address, prefixLength);
			if (address.isAnyLocalAddress())
				throw new IllegalArgumentException("Bad address");
			return this;
		}

		public Builder addAddress(String address, int prefixLength) {
			return addAddress(InetAddress.parseNumericAddress(address), prefixLength);
		}

		public Builder addRoute(InetAddress address, int prefixLength) {
			check(address, prefixLength);
			byte[] bytes = address.getAddress();
			for (int bit = prefixLength; bit < bytes.length * 8; bit++) {
				if ((bytes[bit / 8] & 0x80 >> bit % 8) != 0)
					throw new IllegalArgumentException("Bad address");
			}
			return this;
		}

		public Builder addRoute(String address, int prefixLength) {
			return addRoute(InetAddress.parseNumericAddress(address), prefixLength);
		}

		public Builder addDnsServer(InetAddress address) {
			if (address.isLoopbackAddress() || address.isAnyLocalAddress())
				throw new IllegalArgumentException("Bad address");
			return this;
		}

		public Builder addDnsServer(String address) {
			return addDnsServer(InetAddress.parseNumericAddress(address));
		}

		public Builder addSearchDomain(String domain) {
			return this;
		}

		public Builder allowFamily(int family) {
			if (family != OsConstants.AF_INET && family != OsConstants.AF_INET6)
				throw new IllegalArgumentException(family + " is neither " + OsConstants.AF_INET + " nor " + OsConstants.AF_INET6);
			return this;
		}

		public Builder addAllowedApplication(String packageName) throws PackageManager.NameNotFoundException {
			if (disallowed)
				throw new UnsupportedOperationException("addDisallowedApplication already called");
			getPackageManager().getApplicationInfo(packageName, 0);
			allowed = true;
			return this;
		}

		public Builder addDisallowedApplication(String packageName) throws PackageManager.NameNotFoundException {
			if (allowed)
				throw new UnsupportedOperationException("addAllowedApplication already called");
			getPackageManager().getApplicationInfo(packageName, 0);
			disallowed = true;
			return this;
		}

		public Builder allowBypass() {
			return this;
		}

		public Builder setBlocking(boolean blocking) {
			return this;
		}

		public Builder setUnderlyingNetworks(Network[] networks) {
			return this;
		}

		public Builder setMetered(boolean isMetered) {
			return this;
		}

		public ParcelFileDescriptor establish() {
			return null;
		}
	}
}
