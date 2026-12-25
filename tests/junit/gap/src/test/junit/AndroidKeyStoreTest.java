package test.junit;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.Collections;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import junit.framework.TestCase;

public class AndroidKeyStoreTest extends TestCase {
	private static final String ALIAS = "test key";
	private KeyStore store;

	@Override
	protected void setUp() throws Exception {
		store = KeyStore.getInstance("AndroidKeyStore");
		store.load(null);
		store.deleteEntry(ALIAS);
	}

	@Override
	protected void tearDown() throws Exception {
		store.deleteEntry(ALIAS);
	}

	private static SecretKey generate(String algorithm, KeyGenParameterSpec.Builder builder) throws Exception {
		KeyGenerator generator = KeyGenerator.getInstance(algorithm, "AndroidKeyStore");
		generator.init(builder.build());
		return generator.generateKey();
	}

	public void testAesKeyStaysInTheStore() throws Exception {
		SecretKey key = generate(KeyProperties.KEY_ALGORITHM_AES,
		                         new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
		                             .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
		                             .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
		                             .setKeySize(256));
		byte[] text = "a secret".getBytes("UTF-8");
		Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
		cipher.init(Cipher.ENCRYPT_MODE, key);
		byte[] encrypted = cipher.doFinal(text);
		byte[] iv = cipher.getIV();
		assertTrue(store.containsAlias(ALIAS));
		assertTrue(Collections.list(store.aliases()).contains(ALIAS));
		Cipher decipher = Cipher.getInstance("AES/GCM/NoPadding");
		decipher.init(Cipher.DECRYPT_MODE, store.getKey(ALIAS, null), new GCMParameterSpec(128, iv));
		assertTrue(Arrays.equals(text, decipher.doFinal(encrypted)));
		KeyStore.SecretKeyEntry entry = (KeyStore.SecretKeyEntry)store.getEntry(ALIAS, null);
		assertEquals("AES", entry.getSecretKey().getAlgorithm());
	}

	public void testHmacKey() throws Exception {
		SecretKey key = generate(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN));
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(key);
		byte[] first = mac.doFinal(new byte[10]);
		mac.init(store.getKey(ALIAS, null));
		assertTrue(Arrays.equals(first, mac.doFinal(new byte[10])));
	}

	public void testDeletedKeyIsAbsent() throws Exception {
		generate(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN));
		store.deleteEntry(ALIAS);
		assertFalse(store.containsAlias(ALIAS));
		assertNull(store.getKey(ALIAS, null));
	}
}
