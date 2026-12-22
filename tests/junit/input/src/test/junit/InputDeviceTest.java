package test.junit;

import android.test.AndroidTestCase;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import java.util.Arrays;

public class InputDeviceTest extends AndroidTestCase {
	private static void assertRemote(InputDevice device) {
		assertEquals(InputDevice.SOURCE_KEYBOARD | InputDevice.SOURCE_DPAD, device.getSources());
		assertTrue(device.supportsSource(InputDevice.SOURCE_DPAD));
		assertFalse(device.supportsSource(InputDevice.SOURCE_TOUCHSCREEN));
		assertFalse(device.supportsSource(InputDevice.SOURCE_JOYSTICK));
		assertEquals(InputDevice.KEYBOARD_TYPE_ALPHABETIC, device.getKeyboardType());
		assertTrue(device.getMotionRanges().isEmpty());
		assertNull(device.getMotionRange(0));
	}

	public void testVirtualDeviceIsAKeyboardWithArrows() {
		InputDevice device = InputDevice.getDevice(KeyCharacterMap.VIRTUAL_KEYBOARD);
		assertTrue(device.isVirtual());
		assertEquals(KeyCharacterMap.VIRTUAL_KEYBOARD, device.getId());
		assertRemote(device);
	}

	public void testBuiltInDeviceIsAKeyboardWithArrows() {
		InputDevice device = InputDevice.getDevice(0);
		assertFalse(device.isVirtual());
		assertEquals(0, device.getId());
		assertRemote(device);
	}

	public void testUnknownDeviceIsNull() {
		assertNull(InputDevice.getDevice(12345));
	}

	public void testListHasTheFixedDevices() {
		int[] ids = InputDevice.getDeviceIds();
		Arrays.sort(ids);
		assertTrue(Arrays.binarySearch(ids, KeyCharacterMap.VIRTUAL_KEYBOARD) >= 0);
		assertTrue(Arrays.binarySearch(ids, 0) >= 0);
	}

	public void testKeyEventKnowsItsDevice() {
		KeyEvent event = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A);
		assertEquals(KeyCharacterMap.VIRTUAL_KEYBOARD, event.getDevice().getId());
		KeyEvent builtIn = new KeyEvent(1, 1, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A, 0, 0, 0, 30);
		assertEquals(0, builtIn.getDevice().getId());
	}

	public void testVirtualKeyboardMakesCharacters() {
		int alt = KeyEvent.META_ALT_ON;
		int shift = KeyEvent.META_SHIFT_ON;
		KeyCharacterMap map = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD);
		assertEquals(KeyCharacterMap.FULL, map.getKeyboardType());
		assertEquals('a', map.get(KeyEvent.KEYCODE_A, 0));
		assertEquals('A', map.get(KeyEvent.KEYCODE_A, shift));
		assertEquals('z', map.get(KeyEvent.KEYCODE_Z, KeyEvent.META_CAPS_LOCK_ON | shift));
		assertEquals('!', map.get(KeyEvent.KEYCODE_1, shift));
		assertEquals(0xe7, map.get(KeyEvent.KEYCODE_C, alt));
		assertEquals(0xc7, map.get(KeyEvent.KEYCODE_C, alt | shift));
		assertEquals(KeyCharacterMap.COMBINING_ACCENT | 0xb4, map.get(KeyEvent.KEYCODE_E, alt));
		assertEquals('\n', map.get(KeyEvent.KEYCODE_NUMPAD_ENTER, 0));
		assertEquals(0, map.get(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON));
		assertEquals('5', map.get(KeyEvent.KEYCODE_NUMPAD_5, KeyEvent.META_NUM_LOCK_ON));
		assertEquals(0, map.get(KeyEvent.KEYCODE_DPAD_UP, 0));
		assertEquals('A', map.getDisplayLabel(KeyEvent.KEYCODE_A));
	}
}
