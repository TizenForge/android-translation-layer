package test.junit;

import android.hardware.lights.LightState;
import android.hardware.lights.LightsRequest;
import android.test.InstrumentationTestCase;
import android.view.InputDevice;

public class LightsTest extends InstrumentationTestCase {
	public void testLightStateKeepsTheLastValueKind() {
		LightState color = new LightState.Builder().setPlayerId(3).setColor(0xff102030).build();
		assertEquals(0xff102030, color.getColor());
		assertEquals(0, color.getPlayerId());
		LightState player = new LightState.Builder().setColor(0xff102030).setPlayerId(3).build();
		assertEquals(0, player.getColor());
		assertEquals(3, player.getPlayerId());
	}

	public void testEmptyRequest() {
		assertTrue(new LightsRequest.Builder().build().getLightsAndStates().isEmpty());
	}

	public void testKeyboardHasNoGamepadParts() {
		InputDevice device = InputDevice.getDevice(InputDevice.getDeviceIds()[0]);
		assertTrue(device.getLightsManager().getLights().isEmpty());
		assertFalse(device.getBatteryState().isPresent());
		assertEquals(0, device.getVibratorManager().getVibratorIds().length);
	}
}
