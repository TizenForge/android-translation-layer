package test.junit;

import android.content.Context;
import android.os.VibratorManager;
import android.test.InstrumentationTestCase;

public class VibratorManagerTest extends InstrumentationTestCase {
	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	public void testServiceNameAndClassGiveAManager() {
		assertTrue(context().getSystemService(Context.VIBRATOR_MANAGER_SERVICE) instanceof VibratorManager);
		assertNotNull(context().getSystemService(VibratorManager.class));
	}

	public void testDefaultVibratorAgreesWithTheIds() {
		VibratorManager manager = context().getSystemService(VibratorManager.class);
		assertNotNull(manager.getDefaultVibrator());
		assertEquals(manager.getDefaultVibrator().hasVibrator(), manager.getVibratorIds().length > 0);
	}

	public void testUnknownIdGivesAVibratorWithoutFunction() {
		VibratorManager manager = context().getSystemService(VibratorManager.class);
		assertFalse(manager.getVibrator(1234).hasVibrator());
	}
}
