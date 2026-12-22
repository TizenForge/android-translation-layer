package android.bluetooth;

public class BluetoothProfile {
	public static final int STATE_DISCONNECTED = 0;
	public static final int STATE_CONNECTING = 1;
	public static final int STATE_CONNECTED = 2;
	public static final int STATE_DISCONNECTING = 3;

	public interface ServiceListener {}
}
