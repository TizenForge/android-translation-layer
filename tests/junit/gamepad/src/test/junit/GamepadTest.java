package test.junit;

import android.app.NativeActivity;
import android.test.InstrumentationTestCase;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class GamepadTest extends InstrumentationTestCase {
	static {
		System.loadLibrary("confnative");
	}

	private static final int JOYSTICK = InputDevice.SOURCE_JOYSTICK;
	private static final int GAMEPAD = InputDevice.SOURCE_GAMEPAD | InputDevice.SOURCE_KEYBOARD;
	private static final int[] STICKS = {MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ};
	private static final int[] TRIGGERS = {MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_BRAKE, MotionEvent.AXIS_GAS};
	private static final int[] HATS = {MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y};

	// the device plays its events once, so all tests read the events of one activity
	private static GamepadActivity activity;
	private static NativeActivity nativeActivity;

	private static native String nativeKeys();

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		if (activity != null)
			return;
		String app = getInstrumentation().getTargetContext().getPackageName();
		final GamepadActivity launched = launchActivity(app, GamepadActivity.class, null);
		Wait.until("keys of the dialog", new Wait() {
			@Override
			boolean done() {
				return launched.dialogKeys.indexOf("-DPAD_CENTER") > 0;
			}
		});
		nativeActivity = launchActivity(app, NativeActivity.class, null);
		Wait.until("removal of the gamepad", new Wait() {
			@Override
			boolean done() {
				return launched.removed;
			}
		});
		activity = launched;
		activity.finish();
	}

	private static List<KeyEvent> keys(int... codes) {
		List<KeyEvent> found = new ArrayList<KeyEvent>();
		for (KeyEvent event : activity.keys)
			for (int code : codes)
				if (event.getKeyCode() == code)
					found.add(event);
		return found;
	}

	private static void assertKey(KeyEvent event, int scanCode, int metaState, int flags, int source) {
		assertEquals(scanCode, event.getScanCode());
		assertEquals(metaState, event.getMetaState());
		assertEquals(flags, event.getFlags());
		assertEquals(source, event.getSource());
		assertEquals(activity.pad.getId(), event.getDeviceId());
		assertEquals(0, event.getRepeatCount());
		assertEquals(0, event.getUnicodeChar());
		assertEquals(0, event.getDisplayLabel());
	}

	private static void assertAxes(MotionEvent event, float... expected) {
		int[] axes = {MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ, MotionEvent.AXIS_HAT_X,
			MotionEvent.AXIS_HAT_Y, MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_BRAKE, MotionEvent.AXIS_GAS};
		for (int i = 0; i < axes.length; i++)
			assertEquals(MotionEvent.axisToString(axes[i]), expected[i], event.getAxisValue(axes[i]), 1e-4f);
	}

	private static void assertRange(int axis, float min, float flat, float fuzz) {
		InputDevice.MotionRange range = activity.pad.getMotionRange(axis);
		String name = MotionEvent.axisToString(axis);
		assertEquals(name, axis, range.getAxis());
		assertEquals(name, JOYSTICK, range.getSource());
		assertEquals(name, min, range.getMin());
		assertEquals(name, 1f, range.getMax());
		assertEquals(name, 1f - min, range.getRange());
		assertEquals(name, flat, range.getFlat(), 1e-6f);
		assertEquals(name, fuzz, range.getFuzz(), 1e-9f);
		assertEquals(name, 0f, range.getResolution());
		assertNotNull(name, activity.pad.getMotionRange(axis, JOYSTICK));
	}

	public void testDeviceHasTheValuesOfTheHardware() {
		InputDevice pad = activity.pad;
		assertTrue(activity.padIsListed);
		assertTrue(pad.getId() > 0);
		assertEquals("Microsoft X-Box 360 pad", pad.getName());
		assertEquals(GamepadActivity.VENDOR, pad.getVendorId());
		assertEquals(0x028e, pad.getProductId());
		assertEquals(GAMEPAD | JOYSTICK, pad.getSources());
		assertEquals(40, pad.getDescriptor().length());
		assertTrue(pad.getControllerNumber() > 0);
		assertEquals(InputDevice.KEYBOARD_TYPE_NON_ALPHABETIC, pad.getKeyboardType());
		assertEquals(KeyCharacterMap.FULL, pad.getKeyCharacterMap().getKeyboardType());
		assertFalse(pad.isVirtual());
		assertTrue(pad.isExternal());
		assertTrue(activity.padIsEnabled);
		assertFalse(pad.hasMicrophone());
		assertFalse(pad.getVibrator().hasVibrator());
	}

	public void testDeviceKnowsItsKeys() {
		assertEquals("[true, true, true, true, true, false, false, false]", Arrays.toString(activity.padHasKeys));
	}

	public void testDeviceHasARangeForEachAxis() {
		for (int axis : STICKS)
			assertRange(axis, -1, 0.1250019f, 4.882887e-4f);
		for (int axis : TRIGGERS)
			assertRange(axis, 0, 0, 0);
		for (int axis : HATS)
			assertRange(axis, -1, 0, 0);
		assertEquals(STICKS.length + TRIGGERS.length + HATS.length, activity.pad.getMotionRanges().size());
	}

	public void testRemovedDeviceIsUnknown() {
		assertFalse(activity.listedAfterRemoval);
		assertFalse(activity.foundAfterRemoval);
	}

	public void testEventsComeInOrder() {
		assertEquals("+BUTTON_A +DPAD_CENTER -BUTTON_A -DPAD_CENTER +BUTTON_B -BUTTON_B +BUTTON_START -BUTTON_START "
			+ "motion +DPAD_RIGHT motion -DPAD_RIGHT motion +DPAD_UP motion -DPAD_UP motion motion motion "
			+ "+BUTTON_MODE -BUTTON_MODE motion +DPAD_RIGHT cancel -DPAD_RIGHT* ", activity.order.toString());
	}

	public void testButtonEventHasTheScanCodeOfTheButton() {
		int[][] buttons = {{KeyEvent.KEYCODE_BUTTON_A, 304}, {KeyEvent.KEYCODE_BUTTON_B, 305}, {KeyEvent.KEYCODE_BUTTON_START, 315}, {KeyEvent.KEYCODE_BUTTON_MODE, 316}};
		for (int[] button : buttons) {
			List<KeyEvent> events = keys(button[0]);
			assertEquals(2, events.size());
			for (KeyEvent event : events) {
				assertKey(event, button[1], 0, KeyEvent.FLAG_FROM_SYSTEM, GAMEPAD);
				assertTrue(KeyEvent.isGamepadButton(event.getKeyCode()));
			}
		}
	}

	public void testUnhandledButtonBecomesADirectionKey() {
		List<KeyEvent> events = keys(KeyEvent.KEYCODE_DPAD_CENTER);
		assertEquals(2, events.size());
		for (KeyEvent event : events)
			assertKey(event, 304, 0, KeyEvent.FLAG_FROM_SYSTEM, GAMEPAD);
	}

	public void testUnhandledStickAndHatBecomeDirectionKeys() {
		int num = KeyEvent.META_NUM_LOCK_ON;
		for (KeyEvent event : keys(KeyEvent.KEYCODE_DPAD_UP))
			assertKey(event, 0, num, KeyEvent.FLAG_FALLBACK, JOYSTICK);
		List<KeyEvent> right = keys(KeyEvent.KEYCODE_DPAD_RIGHT);
		assertEquals(4, right.size());
		for (int i = 0; i < 3; i++)
			assertKey(right.get(i), 0, num, KeyEvent.FLAG_FALLBACK, JOYSTICK);
		assertKey(right.get(3), 0, num, KeyEvent.FLAG_FALLBACK | KeyEvent.FLAG_CANCELED, JOYSTICK);
	}

	public void testMotionsHaveAllAxes() {
		List<MotionEvent> motions = activity.motions;
		assertEquals(9, motions.size());
		assertAxes(motions.get(0), 1, 0, 0, 0, 0, 0, 0, 0, 0, 0);
		assertAxes(motions.get(1), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
		assertAxes(motions.get(2), 0, 0, 0, 0, 0, -1, 0, 0, 0, 0);
		assertAxes(motions.get(3), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
		assertAxes(motions.get(4), 0, 0, -0.49999237f, 0.5000229f, 0, 0, 0, 0, 0, 0);
		assertAxes(motions.get(5), 0, 0, -0.49999237f, 0.5000229f, 0, 0, 1, 0.5019608f, 1, 0.5019608f);
		assertAxes(motions.get(6), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
		assertAxes(motions.get(7), 1, 0, 0, 0, 0, 0, 0, 0, 0, 0);
		assertAxes(motions.get(8), 1, 0, 0, 0, 0, 0, 0, 0, 0, 0);
	}

	public void testMotionsComeFromTheJoystick() {
		for (int i = 0; i < activity.motions.size(); i++) {
			MotionEvent event = activity.motions.get(i);
			boolean last = i == activity.motions.size() - 1;
			assertEquals(last ? MotionEvent.ACTION_CANCEL : MotionEvent.ACTION_MOVE, event.getActionMasked());
			assertEquals(last ? 0 : KeyEvent.META_NUM_LOCK_ON, event.getMetaState());
			assertEquals(JOYSTICK, event.getSource());
			assertEquals(activity.pad.getId(), event.getDeviceId());
			assertEquals(0, event.getButtonState());
			assertEquals(1, event.getPointerCount());
			assertEquals(0, event.getHistorySize());
			MotionEvent.PointerCoords coords = new MotionEvent.PointerCoords();
			event.getPointerCoords(0, coords);
			assertEquals(event.getX(), coords.x);
			assertEquals(event.getAxisValue(MotionEvent.AXIS_Z), coords.getAxisValue(MotionEvent.AXIS_Z));
		}
	}

	public void testUnhandledButtonInANativeActivityBecomesTheBackKey() {
		assertEquals("+97 +4 -97 -4 ", nativeKeys());
		assertFalse(nativeActivity.isFinishing());
	}

	public void testDialogTakesTheButtons() {
		assertEquals("+BUTTON_A +DPAD_CENTER -BUTTON_A -DPAD_CENTER ", activity.dialogKeys.toString());
	}
}
