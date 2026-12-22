package test.junit;

import android.content.Context;
import android.security.KeyPairGeneratorSpec;
import android.test.InstrumentationTestCase;
import java.math.BigInteger;
import java.security.NoSuchAlgorithmException;
import java.util.Date;
import javax.security.auth.x500.X500Principal;

@SuppressWarnings("deprecation")
public class KeyPairGeneratorSpecTest extends InstrumentationTestCase {
	private static final X500Principal SUBJECT = new X500Principal("CN=test");

	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	private KeyPairGeneratorSpec.Builder builder() {
		return new KeyPairGeneratorSpec.Builder(context())
		    .setAlias("alias")
		    .setSubject(SUBJECT)
		    .setSerialNumber(BigInteger.TEN)
		    .setStartDate(new Date(1000))
		    .setEndDate(new Date(2000));
	}

	public void testBuild() {
		KeyPairGeneratorSpec spec = builder().build();
		assertSame(context(), spec.getContext());
		assertEquals("alias", spec.getKeystoreAlias());
		assertEquals(SUBJECT, spec.getSubjectDN());
		assertEquals(BigInteger.TEN, spec.getSerialNumber());
		assertEquals(1000, spec.getStartDate().getTime());
		assertEquals(2000, spec.getEndDate().getTime());
		assertNull(spec.getKeyType());
		assertEquals(-1, spec.getKeySize());
		assertNull(spec.getAlgorithmParameterSpec());
		assertFalse(spec.isEncryptionRequired());
	}

	public void testKeyType() throws Exception {
		KeyPairGeneratorSpec spec = builder().setKeyType("EC").setKeySize(256).build();
		assertEquals("EC", spec.getKeyType());
		assertEquals(256, spec.getKeySize());
		assertEquals("rsa", builder().setKeyType("rsa").build().getKeyType());
	}

	public void testUnsupportedKeyType() {
		try {
			builder().setKeyType("DSA");
			fail();
		} catch (NoSuchAlgorithmException e) {
			assertEquals("Unsupported key type: DSA", e.getMessage());
		}
	}

	public void testNullArguments() {
		try {
			new KeyPairGeneratorSpec.Builder(null);
			fail();
		} catch (NullPointerException e) {
			assertEquals("context == null", e.getMessage());
		}
		try {
			builder().setAlias(null);
			fail();
		} catch (NullPointerException e) {
			assertEquals("alias == null", e.getMessage());
		}
		try {
			builder().setSubject(null);
			fail();
		} catch (NullPointerException e) {
			assertEquals("subject == null", e.getMessage());
		}
		try {
			builder().setStartDate(null);
			fail();
		} catch (NullPointerException e) {
			assertEquals("startDate == null", e.getMessage());
		}
	}

	public void testMissingAlias() {
		try {
			new KeyPairGeneratorSpec.Builder(context()).setSubject(SUBJECT).setSerialNumber(BigInteger.ONE)
			    .setStartDate(new Date(1000)).setEndDate(new Date(2000)).build();
			fail();
		} catch (IllegalArgumentException e) {
			assertEquals("keyStoreAlias must not be empty", e.getMessage());
		}
	}

	public void testEndBeforeStart() {
		try {
			builder().setEndDate(new Date(500)).build();
			fail();
		} catch (IllegalArgumentException e) {
			assertEquals("endDate < startDate", e.getMessage());
		}
	}

	public void testNegativeKeySize() {
		try {
			builder().setKeySize(-2);
			fail();
		} catch (IllegalArgumentException e) {
			assertEquals("keySize < 0", e.getMessage());
		}
	}
}
