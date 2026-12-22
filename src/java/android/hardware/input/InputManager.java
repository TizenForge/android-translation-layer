package android.hardware.input;

import android.app.ActivityThread;
import android.os.VibrationAttributes;
import android.os.CombinedVibration;
import android.os.VibratorManager;
import android.os.IBinder;
import android.hardware.lights.NoLightsManager;
import android.hardware.lights.LightsManager;
import android.hardware.BatteryState;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.NullVibrator;
import android.os.Vibrator;
import android.util.Log;
import android.util.SparseArray;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.VerifiedInputEvent;
import android.view.PointerIcon;
import java.util.ArrayList;
import com.android.server.input.AtlInputDispatcher;

public final class InputManager {
	private static final String TAG = "InputManager";
	private static final boolean DEBUG = false;

	private static final int MSG_DEVICE_ADDED = 1;
	private static final int MSG_DEVICE_REMOVED = 2;
	private static final int MSG_DEVICE_CHANGED = 3;

	private static InputManager sInstance;

	private final Object mInputDevicesLock = new Object();
	private SparseArray<InputDevice> mInputDevices;
	private boolean mInputDevicesChangedListener;
	private final ArrayList<InputDeviceListenerDelegate> mInputDeviceListeners = new ArrayList<InputDeviceListenerDelegate>();

	private InputManager() {
	}

	public static InputManager getInstance() {
		synchronized (InputManager.class) {
			if (sInstance == null) {
				sInstance = new InputManager();
			}
			return sInstance;
		}
	}

	public InputDevice getInputDevice(int id) {
		synchronized (mInputDevicesLock) {
			populateInputDevicesLocked();

			int index = mInputDevices.indexOfKey(id);
			if (index < 0) {
				return null;
			}

			InputDevice inputDevice = mInputDevices.valueAt(index);
			if (inputDevice == null) {
				inputDevice = nativeGetInputDevice(id);
				if (inputDevice != null) {
					mInputDevices.setValueAt(index, inputDevice);
				}
			}
			return inputDevice;
		}
	}

	public InputDevice getInputDeviceByDescriptor(String descriptor) {
		if (descriptor == null) {
			throw new IllegalArgumentException("descriptor must not be null.");
		}

		synchronized (mInputDevicesLock) {
			populateInputDevicesLocked();

			int numDevices = mInputDevices.size();
			for (int i = 0; i < numDevices; i++) {
				InputDevice inputDevice = mInputDevices.valueAt(i);
				if (inputDevice == null) {
					int id = mInputDevices.keyAt(i);
					inputDevice = nativeGetInputDevice(id);
					if (inputDevice == null) {
						continue;
					}
					mInputDevices.setValueAt(i, inputDevice);
				}
				if (descriptor.equals(inputDevice.getDescriptor())) {
					return inputDevice;
				}
			}
			return null;
		}
	}

	public int[] getInputDeviceIds() {
		synchronized (mInputDevicesLock) {
			populateInputDevicesLocked();

			final int count = mInputDevices.size();
			final int[] ids = new int[count];
			for (int i = 0; i < count; i++) {
				ids[i] = mInputDevices.keyAt(i);
			}
			return ids;
		}
	}

	public boolean isInputDeviceEnabled(int id) {
		return nativeIsInputDeviceEnabled(id);
	}

	public void registerInputDeviceListener(InputDeviceListener listener, Handler handler) {
		if (listener == null) {
			throw new IllegalArgumentException("listener must not be null");
		}

		synchronized (mInputDevicesLock) {
			populateInputDevicesLocked();
			int index = findInputDeviceListenerLocked(listener);
			if (index < 0) {
				mInputDeviceListeners.add(new InputDeviceListenerDelegate(listener, handler));
			}
		}
	}

	public void unregisterInputDeviceListener(InputDeviceListener listener) {
		if (listener == null) {
			throw new IllegalArgumentException("listener must not be null");
		}

		synchronized (mInputDevicesLock) {
			int index = findInputDeviceListenerLocked(listener);
			if (index >= 0) {
				InputDeviceListenerDelegate d = mInputDeviceListeners.get(index);
				d.removeCallbacksAndMessages(null);
				mInputDeviceListeners.remove(index);
			}
		}
	}

	private int findInputDeviceListenerLocked(InputDeviceListener listener) {
		final int numListeners = mInputDeviceListeners.size();
		for (int i = 0; i < numListeners; i++) {
			if (mInputDeviceListeners.get(i).mListener == listener) {
				return i;
			}
		}
		return -1;
	}

	public boolean[] deviceHasKeys(int[] keyCodes) {
		return deviceHasKeys(-1, keyCodes);
	}

	public boolean[] deviceHasKeys(int id, int[] keyCodes) {
		boolean[] ret = new boolean[keyCodes.length];
		nativeHasKeys(id, InputDevice.SOURCE_ANY, keyCodes, ret);
		return ret;
	}

	public void setPointerIconType(int iconId) {
	}

	public void setCustomPointerIcon(PointerIcon icon) {
	}

	public Vibrator getInputDeviceVibrator(int deviceId, int vibratorId) {
		return NullVibrator.getInstance();
	}

	public SensorManager getInputDeviceSensorManager(int deviceId) {
		return new SensorManager();
	}

	private void populateInputDevicesLocked() {
		mInputDevicesChangedListener = true;

		if (mInputDevices == null) {
			final int[] ids = nativeGetInputDeviceIds();

			mInputDevices = new SparseArray<InputDevice>();
			for (int i = 0; i < ids.length; i++) {
				mInputDevices.put(ids[i], null);
			}
		}
	}

	private static void atlInputDevicesChanged(int[] deviceIdAndGeneration) {
		InputManager instance;
		synchronized (InputManager.class) {
			instance = sInstance;
		}
		if (instance == null) {
			return;
		}
		synchronized (instance.mInputDevicesLock) {
			if (!instance.mInputDevicesChangedListener) {
				return;
			}
		}
		instance.onInputDevicesChanged(deviceIdAndGeneration);
	}

	private void onInputDevicesChanged(int[] deviceIdAndGeneration) {
		if (DEBUG) {
			Log.d(TAG, "Received input devices changed.");
		}

		synchronized (mInputDevicesLock) {
			for (int i = mInputDevices.size(); --i > 0;) {
				final int deviceId = mInputDevices.keyAt(i);
				if (!containsDeviceId(deviceIdAndGeneration, deviceId)) {
					if (DEBUG) {
						Log.d(TAG, "Device removed: " + deviceId);
					}
					mInputDevices.removeAt(i);
					sendMessageToInputDeviceListenersLocked(MSG_DEVICE_REMOVED, deviceId);
				}
			}

			for (int i = 0; i < deviceIdAndGeneration.length; i += 2) {
				final int deviceId = deviceIdAndGeneration[i];
				int index = mInputDevices.indexOfKey(deviceId);
				if (index >= 0) {
					final InputDevice device = mInputDevices.valueAt(index);
					if (device != null) {
						final int generation = deviceIdAndGeneration[i + 1];
						if (device.getGeneration() != generation) {
							if (DEBUG) {
								Log.d(TAG, "Device changed: " + deviceId);
							}
							mInputDevices.setValueAt(index, null);
							sendMessageToInputDeviceListenersLocked(MSG_DEVICE_CHANGED, deviceId);
						}
					}
				} else {
					if (DEBUG) {
						Log.d(TAG, "Device added: " + deviceId);
					}
					mInputDevices.put(deviceId, null);
					sendMessageToInputDeviceListenersLocked(MSG_DEVICE_ADDED, deviceId);
				}
			}
		}
	}

	private void sendMessageToInputDeviceListenersLocked(int what, int deviceId) {
		final int numListeners = mInputDeviceListeners.size();
		for (int i = 0; i < numListeners; i++) {
			InputDeviceListenerDelegate listener = mInputDeviceListeners.get(i);
			listener.sendMessage(listener.obtainMessage(what, deviceId, 0));
		}
	}

	private static boolean containsDeviceId(int[] deviceIdAndGeneration, int deviceId) {
		for (int i = 0; i < deviceIdAndGeneration.length; i += 2) {
			if (deviceIdAndGeneration[i] == deviceId) {
				return true;
			}
		}
		return false;
	}

	// The host sends the input events without a signature, so no event can be verified.
	public VerifiedInputEvent verifyInputEvent(InputEvent event) {
		return null;
	}

	private static native int[] nativeGetInputDeviceIds();
	private static native InputDevice nativeGetInputDevice(int deviceId);
	private static native boolean nativeHasKeys(int deviceId, int sourceMask, int[] keyCodes, boolean[] keyExists);
	private static native boolean nativeIsInputDeviceEnabled(int deviceId);

	public interface InputDeviceListener {
		void onInputDeviceAdded(int deviceId);

		void onInputDeviceRemoved(int deviceId);

		void onInputDeviceChanged(int deviceId);
	}

	private static final class InputDeviceListenerDelegate extends Handler {
		public final InputDeviceListener mListener;

		public InputDeviceListenerDelegate(InputDeviceListener listener, Handler handler) {
			super(handler != null ? handler.getLooper() : Looper.myLooper());
			mListener = listener;
		}

		@Override
		public void handleMessage(Message msg) {
			switch (msg.what) {
				case MSG_DEVICE_ADDED:
					mListener.onInputDeviceAdded(msg.arg1);
					break;
				case MSG_DEVICE_REMOVED:
					mListener.onInputDeviceRemoved(msg.arg1);
					break;
				case MSG_DEVICE_CHANGED:
					mListener.onInputDeviceChanged(msg.arg1);
					break;
			}
		}
	}

	public VibratorManager getInputDeviceVibratorManager(int deviceId) {
		return NullVibratorManager.INSTANCE;
	}

	private static final class NullVibratorManager extends VibratorManager {
		static final NullVibratorManager INSTANCE = new NullVibratorManager();

		@Override
		public int[] getVibratorIds() {
			return new int[0];
		}

		@Override
		public Vibrator getVibrator(int vibratorId) {
			return NullVibrator.getInstance();
		}

		@Override
		public Vibrator getDefaultVibrator() {
			return NullVibrator.getInstance();
		}

		@Override
		public void vibrate(int uid, String opPkg, CombinedVibration effect, String reason, VibrationAttributes attributes) {}

		@Override
		public void cancel() {}

		@Override
		public void cancel(int usageFilter) {}
	}

	private static native int[] nativeGetBattery(int deviceId);

	// As InputManager.LocalBatteryState of Android 12: the values at the time of the call.
	public BatteryState getInputDeviceBatteryState(int deviceId, boolean hasBattery) {
		final int[] values = hasBattery ? nativeGetBattery(deviceId) : null;
		return new BatteryState() {
			@Override
			public boolean isPresent() {
				return values != null;
			}

			@Override
			public int getStatus() {
				return values != null ? values[1] : BatteryState.STATUS_UNKNOWN;
			}

			@Override
			public float getCapacity() {
				return values != null && values[0] >= 0 ? values[0] / 100f : Float.NaN;
			}
		};
	}

	public LightsManager getInputDeviceLightsManager(int deviceId) {
		return new NoLightsManager(ActivityThread.currentApplication());
	}

	public void enableInputDevice(int id) {
		throw new SecurityException("Requires DISABLE_INPUT_DEVICE permission");
	}

	public void disableInputDevice(int id) {
		throw new SecurityException("Requires DISABLE_INPUT_DEVICE permission");
	}

	public void requestPointerCapture(IBinder windowToken, boolean enable) {
		AtlInputDispatcher.getInstance().requestPointerCapture(windowToken, enable);
	}
}
