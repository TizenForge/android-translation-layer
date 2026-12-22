package android.bluetooth;

import android.content.AttributionSource;
import android.os.Parcel;
import android.os.Parcelable;

public final class BluetoothDevice implements Parcelable {
	public static final String EXTRA_DEVICE = "android.bluetooth.device.extra.DEVICE";

	private final String mAddress;

	BluetoothDevice(String address) {
		mAddress = address;
	}

	public void prepareToEnterProcess(AttributionSource attributionSource) {}

	public String getAddress() {
		return mAddress;
	}

	@Override
	public int describeContents() {
		return 0;
	}

	@Override
	public void writeToParcel(Parcel out, int flags) {
		out.writeString(mAddress);
	}

	public static final Parcelable.Creator<BluetoothDevice> CREATOR = new Parcelable.Creator<BluetoothDevice>() {
		public BluetoothDevice createFromParcel(Parcel in) {
			return new BluetoothDevice(in.readString());
		}
		public BluetoothDevice[] newArray(int size) {
			return new BluetoothDevice[size];
		}
	};
}
