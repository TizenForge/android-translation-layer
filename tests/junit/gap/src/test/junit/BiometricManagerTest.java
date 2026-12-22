package test.junit;

import android.content.Context;
import android.hardware.biometrics.BiometricManager;
import android.test.InstrumentationTestCase;

public class BiometricManagerTest extends InstrumentationTestCase {
	private BiometricManager manager() {
		return (BiometricManager)getInstrumentation().getTargetContext().getSystemService(Context.BIOMETRIC_SERVICE);
	}

	public void testService() {
		assertNotNull(manager());
		assertSame(manager(), getInstrumentation().getTargetContext().getSystemService(BiometricManager.class));
	}

	private static void assertUnavailable(int result) {
		assertTrue(result == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED || result == BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE);
	}

	public void testCanAuthenticate() {
		assertUnavailable(manager().canAuthenticate());
	}

	public void testCanAuthenticateWeak() {
		assertUnavailable(manager().canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK));
	}
}
