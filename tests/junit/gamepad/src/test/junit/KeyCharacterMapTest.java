package test.junit;

import android.test.AndroidTestCase;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;

public class KeyCharacterMapTest extends AndroidTestCase {
	private static final int VIRTUAL = KeyCharacterMap.VIRTUAL_KEYBOARD;

	private final KeyCharacterMap virtual = KeyCharacterMap.load(VIRTUAL);
	private final KeyCharacterMap builtIn = KeyCharacterMap.load(KeyCharacterMap.BUILT_IN_KEYBOARD);

	private static String events(KeyCharacterMap map, String text, int device) {
		StringBuilder list = new StringBuilder();
		for (KeyEvent event : map.getEvents(text.toCharArray())) {
			assertEquals(device, event.getDeviceId());
			list.append(event.getAction() == KeyEvent.ACTION_DOWN ? '+' : '-').append(event.getKeyCode());
			if (event.getMetaState() != 0)
				list.append('/').append(Integer.toHexString(event.getMetaState()));
			list.append(' ');
		}
		return list.toString();
	}

	public void testUnknownDeviceHasTheVirtualMap() {
		assertEquals(KeyCharacterMap.FULL, virtual.getKeyboardType());
		assertEquals(KeyCharacterMap.ALPHA, builtIn.getKeyboardType());
		assertEquals(KeyCharacterMap.FULL, KeyCharacterMap.load(4242).getKeyboardType());
		assertTrue(virtual.equals(KeyCharacterMap.load(VIRTUAL)));
		assertFalse(virtual.equals(builtIn));
	}

	public void testBuiltInKeyboardMakesCharacters() {
		assertEquals('A', builtIn.get(KeyEvent.KEYCODE_A, KeyEvent.META_CAPS_LOCK_ON));
		assertEquals(0xe4, builtIn.get(KeyEvent.KEYCODE_Q, KeyEvent.META_ALT_ON));
		assertEquals('.', builtIn.getDisplayLabel(KeyEvent.KEYCODE_PERIOD));
	}

	public void testNumberOfALetterKeyDependsOnTheKeyboard() {
		assertEquals(0, virtual.getNumber(KeyEvent.KEYCODE_W));
		assertEquals('9', builtIn.getNumber(KeyEvent.KEYCODE_W));
		assertEquals('2', builtIn.getNumber(KeyEvent.KEYCODE_2));
	}

	public void testMatchFindsTheFirstCharacterOfAKey() {
		assertEquals('A', virtual.getMatch(KeyEvent.KEYCODE_A, new char[] {'A', 'b'}));
		assertEquals('!', virtual.getMatch(KeyEvent.KEYCODE_1, new char[] {'!'}, 0));
	}

	public void testOnlyCharacterKeysPrint() {
		assertTrue(virtual.isPrintingKey(KeyEvent.KEYCODE_A));
		assertFalse(virtual.isPrintingKey(KeyEvent.KEYCODE_DPAD_UP));
	}

	public void testTextBecomesKeyEvents() {
		assertEquals("+59/41 +36/41 -36/41 -59 +37 -37 +59/41 +8/41 -8/41 -59 ", events(virtual, "Hi!", VIRTUAL));
		assertEquals("+29 -29 +59/41 +9/41 -9/41 -59 ", events(builtIn, "a@", KeyCharacterMap.BUILT_IN_KEYBOARD));
		assertNull(virtual.getEvents(new char[] {0x20ac}));
	}

	public void testKeyDataHasAllCharactersOfAKey() {
		KeyCharacterMap.KeyData data = new KeyCharacterMap.KeyData();
		assertTrue(builtIn.getKeyData(KeyEvent.KEYCODE_A, data));
		assertEquals('A', data.displayLabel);
		assertEquals('2', data.number);
		assertEquals('a', data.meta[0]);
		assertEquals('A', data.meta[1]);
		assertEquals(0xe1, data.meta[2]);
		assertEquals(0xc1, data.meta[3]);
	}

	public void testAccentCombinesWithALetter() {
		assertEquals(0xe0, KeyCharacterMap.getDeadChar('`', 'a'));
		assertEquals(0x1e91, KeyCharacterMap.getDeadChar('^', 'z'));
	}

	public void testKeyEventUsesTheVirtualMap() {
		assertEquals('B', new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_B).getUnicodeChar(KeyEvent.META_SHIFT_ON));
		assertEquals(';', new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SEMICOLON).getUnicodeChar());
	}
}
