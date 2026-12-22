package test.junit;

import android.content.Context;
import android.hardware.input.InputManager;
import android.test.AndroidTestCase;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import java.util.Arrays;

public class InputManagerTest extends AndroidTestCase {
	private static final int[] KEYS = {
		KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ENTER,
		KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_C, KeyEvent.KEYCODE_BUTTON_X,
		KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_MODE, KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_SEARCH,
		KeyEvent.KEYCODE_POWER,
	};

	private InputManager manager;

	@Override
	protected void setUp() {
		manager = (InputManager) getContext().getSystemService(Context.INPUT_SERVICE);
	}

	private void checkKeyboard(int id, String name, int vendor, int product, String keys) {
		InputDevice device = manager.getInputDevice(id);
		assertSame(device, manager.getInputDevice(id));
		assertEquals(name, device.getName());
		assertEquals(vendor, device.getVendorId());
		assertEquals(product, device.getProductId());
		assertEquals(40, device.getDescriptor().length());
		assertEquals(0, device.getControllerNumber());
		assertFalse(device.isExternal());
		assertTrue(device.isEnabled());
		assertFalse(device.hasMicrophone());
		assertFalse(device.getVibrator().hasVibrator());
		StringBuilder has = new StringBuilder();
		for (boolean key : device.hasKeys(KEYS))
			has.append(key ? '1' : '0');
		assertEquals(keys, has.toString());
	}

	public void testVirtualKeyboard() {
		checkKeyboard(KeyCharacterMap.VIRTUAL_KEYBOARD, "Virtual", 0, 0, "1111111101000011");
	}

	public void testBuiltInKeyboard() {
		checkKeyboard(KeyCharacterMap.BUILT_IN_KEYBOARD, "qwerty2", 0x0627, 1, "1111110000000011");
	}

	public void testListIsTheListOfInputDevice() {
		int[] ids = manager.getInputDeviceIds();
		int[] same = InputDevice.getDeviceIds();
		Arrays.sort(ids);
		Arrays.sort(same);
		assertTrue(Arrays.equals(ids, same));
	}
}
