package test.junit;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.test.InstrumentationTestCase;
import java.util.Arrays;

public class SensorManagerTest extends InstrumentationTestCase {
	private final float[] nine = new float[9];
	private final float[] sixteen = new float[16];

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		SensorManager.getRotationMatrixFromVector(nine, new float[] {0.1f, 0.2f, 0.3f});
		SensorManager.getRotationMatrixFromVector(sixteen, new float[] {0.1f, -0.2f, 0.3f, 0.5f});
	}

	private static void assertValues(String expected, float[] actual) {
		assertEquals(expected, Arrays.toString(actual));
	}

	public void testListAgreesWithTheDefaultSensor() {
		SensorManager manager = (SensorManager)getInstrumentation().getTargetContext().getSystemService(Context.SENSOR_SERVICE);
		int[] types = {Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GYROSCOPE, Sensor.TYPE_MAGNETIC_FIELD, Sensor.TYPE_ORIENTATION,
			Sensor.TYPE_HEART_RATE, Sensor.TYPE_STEP_COUNTER};
		for (int type : types)
			assertEquals("type " + type, manager.getSensorList(type).isEmpty(), manager.getDefaultSensor(type) == null);
		assertNull(manager.getDefaultSensor(Sensor.TYPE_HEART_RATE));
	}

	public void testRotationMatrixOfAVector() {
		assertValues("[0.74, -0.5164171, 0.43094474, 0.5964171, 0.8, -0.065472364, -0.31094474, 0.30547237, 0.90000004]", nine);
		assertValues("[0.74, -0.34, -0.14, 0.0, 0.26000002, 0.8, -0.22, 0.0, 0.26, -0.020000003, 0.90000004, 0.0, 0.0, 0.0, 0.0, 1.0]", sixteen);
	}

	public void testOrientation() {
		float[] values = new float[3];
		assertSame(values, SensorManager.getOrientation(nine, values));
		assertValues("[-0.5732203, -0.3104345, 0.33265507]", values);
		assertValues("[-0.40187064, 0.020001337, -0.28123218]", SensorManager.getOrientation(sixteen, values));
	}

	public void testRemapCoordinateSystem() {
		float[] out = new float[9];
		assertTrue(SensorManager.remapCoordinateSystem(nine, SensorManager.AXIS_X, SensorManager.AXIS_Z, out));
		assertValues("[0.74, -0.43094474, -0.5164171, 0.5964171, 0.065472364, 0.8, -0.31094474, -0.90000004, 0.30547237]", out);
		out = new float[16];
		assertTrue(SensorManager.remapCoordinateSystem(sixteen, SensorManager.AXIS_MINUS_Y, SensorManager.AXIS_X, out));
		assertValues("[-0.34, -0.74, -0.14, 0.0, 0.8, -0.26000002, -0.22, 0.0, -0.020000003, -0.26, 0.90000004, 0.0, 0.0, 0.0, 0.0, 1.0]", out);
	}

	public void testRemapRefusesBadInput() {
		assertFalse(SensorManager.remapCoordinateSystem(nine, SensorManager.AXIS_X, SensorManager.AXIS_MINUS_X, new float[9]));
		assertFalse(SensorManager.remapCoordinateSystem(nine, SensorManager.AXIS_X, SensorManager.AXIS_Y, new float[16]));
	}
}
