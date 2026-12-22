package android.bluetooth;

import java.util.Collections;
import java.util.Set;

/**
 * An adapter that is always off. Apps get it from BluetoothManager, and ATL gives apps no access to the Bluetooth of
 * the TV.
 */
public class BluetoothAdapter {
	public static final String ACTION_STATE_CHANGED = "android.bluetooth.adapter.action.STATE_CHANGED";
	public static final String ACTION_REQUEST_ENABLE = "android.bluetooth.adapter.action.REQUEST_ENABLE";
	public static final String EXTRA_STATE = "android.bluetooth.adapter.extra.STATE";
	public static final String EXTRA_PREVIOUS_STATE = "android.bluetooth.adapter.extra.PREVIOUS_STATE";
	public static final int ERROR = Integer.MIN_VALUE;
	public static final int STATE_OFF = 10;
	public static final int STATE_TURNING_ON = 11;
	public static final int STATE_ON = 12;
	public static final int STATE_TURNING_OFF = 13;
	public static final int SCAN_MODE_NONE = 20;

	public static BluetoothAdapter getDefaultAdapter() {
		return null;
	}

	public boolean isEnabled() {
		return false;
	}

	public int getState() {
		return STATE_OFF;
	}

	public boolean enable() {
		return false;
	}

	public boolean disable() {
		return false;
	}

	public int getScanMode() {
		return SCAN_MODE_NONE;
	}

	public boolean isDiscovering() {
		return false;
	}

	public boolean startDiscovery() {
		return false;
	}

	public boolean cancelDiscovery() {
		return false;
	}

	public Set<BluetoothDevice> getBondedDevices() {
		return Collections.emptySet();
	}

	public boolean isMultipleAdvertisementSupported() {
		return false;
	}

	public boolean isLe2MPhySupported() {
		return false;
	}

	public boolean isLeExtendedAdvertisingSupported() {
		return false;
	}

	// The Android address that apps get without the permission to read the real address.
	public String getAddress() {
		return "02:00:00:00:00:00";
	}

	public String getName() {
		return null;
	}

	public int getProfileConnectionState(int profile) {
		return BluetoothProfile.STATE_DISCONNECTED;
	}
}
