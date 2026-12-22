package android.security.keystore;

import java.math.BigInteger;
import java.util.Date;
import javax.security.auth.x500.X500Principal;

public class KeyGenParameterSpec {

	private String keystoreAlias;
	private int purposes;
	private int keySize;
	private String[] blockModes;
	private String[] encryptionPaddings;
	private boolean userAuthenticationRequired;
	private boolean randomizedEncryptionRequired = true;
	private int userAuthenticationSeconds;
	private boolean strongBoxBacked;

	public static class Builder {
		private KeyGenParameterSpec spec = new KeyGenParameterSpec();

		public Builder(String keystoreAlias, int purposes) {
			spec.keystoreAlias = keystoreAlias;
			spec.purposes = purposes;
		}

		public Builder setRandomizedEncryptionRequired(boolean required) {
			spec.randomizedEncryptionRequired = required;
			return this;
		}

		public Builder setKeySize(int keySize) {
			spec.keySize = keySize;
			return this;
		}

		public Builder setBlockModes(String[] blockModes) {
			spec.blockModes = blockModes;
			return this;
		}

		public Builder setEncryptionPaddings(String[] encryptionPaddings) {
			spec.encryptionPaddings = encryptionPaddings;
			return this;
		}

		public Builder setUserAuthenticationRequired(boolean userAuthenticationRequired) {
			spec.userAuthenticationRequired = userAuthenticationRequired;
			return this;
		}

		public Builder setUserAuthenticationValidityDurationSeconds(int seconds) {
			if (seconds < -1)
				throw new IllegalArgumentException("seconds must be -1 or larger");
			spec.userAuthenticationSeconds = seconds == -1 ? 0 : seconds;
			return this;
		}

		public Builder setUserAuthenticationParameters(int timeout, int type) {
			if (timeout < 0)
				throw new IllegalArgumentException("timeout must be 0 or larger");
			spec.userAuthenticationSeconds = timeout;
			return this;
		}

		public Builder setIsStrongBoxBacked(boolean strongBoxBacked) {
			spec.strongBoxBacked = strongBoxBacked;
			return this;
		}

		public Builder setCertificateSerialNumber(BigInteger serialNumber) {
			return this;
		}

		public Builder setCertificateSubject(X500Principal subject) {
			return this;
		}

		public Builder setCertificateNotBefore(Date notBefore) {
			return this;
		}

		public Builder setCertificateNotAfter(Date notAfter) {
			return this;
		}

		public Builder setDigests(String[] digests) {
			return this;
		}

		public Builder setSignaturePaddings(String[] signaturePaddings) {
			return this;
		}

		public KeyGenParameterSpec build() {
			return spec;
		}
	}

	public int getKeySize() {
		return keySize;
	}

	public String[] getBlockModes() {
		return blockModes;
	}

	public int getPurposes() {
		return purposes;
	}

	public String[] getEncryptionPaddings() {
		return encryptionPaddings;
	}

	public boolean isUserAuthenticationRequired() {
		return userAuthenticationRequired;
	}

	public int getUserAuthenticationValidityDurationSeconds() {
		return userAuthenticationSeconds;
	}

	public boolean isStrongBoxBacked() {
		return strongBoxBacked;
	}

	public boolean isRandomizedEncryptionRequired() {
		return randomizedEncryptionRequired;
	}

	public String getKeystoreAlias() {
		return keystoreAlias;
	}
}
