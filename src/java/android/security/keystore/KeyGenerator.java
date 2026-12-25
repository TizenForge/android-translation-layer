package android.security.keystore;

import java.security.InvalidAlgorithmParameterException;
import java.security.NoSuchAlgorithmException;
import java.security.ProviderException;
import java.security.SecureRandom;
import java.security.spec.AlgorithmParameterSpec;
import javax.crypto.KeyGeneratorSpi;
import javax.crypto.SecretKey;

/** Makes a key with the default provider and keeps it in {@link AndroidKeyStore}. */
public abstract class KeyGenerator extends KeyGeneratorSpi {

	private final javax.crypto.KeyGenerator generator;
	private String alias;

	private KeyGenerator(String algorithm) {
		try {
			generator = javax.crypto.KeyGenerator.getInstance(algorithm);
		} catch (NoSuchAlgorithmException e) {
			throw new ProviderException(e);
		}
	}

	public static class AES extends KeyGenerator {
		public AES() {
			super("AES");
		}
	}

	public static class HmacSHA256 extends KeyGenerator {
		public HmacSHA256() {
			super("HmacSHA256");
		}
	}

	public static class HmacSHA512 extends KeyGenerator {
		public HmacSHA512() {
			super("HmacSHA512");
		}
	}

	@Override
	protected void engineInit(AlgorithmParameterSpec params, SecureRandom random) throws InvalidAlgorithmParameterException {
		if (!(params instanceof KeyGenParameterSpec))
			throw new InvalidAlgorithmParameterException("Cannot initialize without a " + KeyGenParameterSpec.class.getName() + " parameter");
		KeyGenParameterSpec spec = (KeyGenParameterSpec)params;
		if (spec.getKeySize() > 0)
			generator.init(spec.getKeySize());
		alias = spec.getKeystoreAlias();
	}

	@Override
	protected SecretKey engineGenerateKey() {
		if (alias == null)
			throw new IllegalStateException("Not initialized");
		SecretKey key = generator.generateKey();
		new AndroidKeyStore().engineSetKeyEntry(alias, key, null, null);
		return key;
	}

	@Override
	protected void engineInit(SecureRandom random) {
		throw new UnsupportedOperationException("Cannot initialize without a " + KeyGenParameterSpec.class.getName() + " parameter");
	}

	@Override
	protected void engineInit(int keysize, SecureRandom random) {
		engineInit(random);
	}
}
