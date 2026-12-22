package test.junit;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import junit.framework.TestCase;

public class KeyGenParameterSpecTest extends TestCase {
	private KeyGenParameterSpec.Builder builder() {
		return new KeyGenParameterSpec.Builder("alias", KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT);
	}

	public void testRandomizedEncryptionDefault() {
		assertTrue(builder().build().isRandomizedEncryptionRequired());
	}

	public void testRandomizedEncryptionDisabled() {
		KeyGenParameterSpec spec = builder().setRandomizedEncryptionRequired(false).build();
		assertFalse(spec.isRandomizedEncryptionRequired());
		assertEquals("alias", spec.getKeystoreAlias());
	}
}
