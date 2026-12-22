package android.security;

import android.content.Context;
import android.text.TextUtils;
import java.math.BigInteger;
import java.security.NoSuchAlgorithmException;
import java.security.spec.AlgorithmParameterSpec;
import java.util.Date;
import javax.security.auth.x500.X500Principal;

@Deprecated
public final class KeyPairGeneratorSpec implements AlgorithmParameterSpec {
	private final Context mContext;
	private final String mKeystoreAlias;
	private final String mKeyType;
	private final int mKeySize;
	private final AlgorithmParameterSpec mSpec;
	private final X500Principal mSubjectDN;
	private final BigInteger mSerialNumber;
	private final Date mStartDate;
	private final Date mEndDate;
	private final int mFlags;

	KeyPairGeneratorSpec(Context context, String keyStoreAlias, String keyType, int keySize,
	                     AlgorithmParameterSpec spec, X500Principal subjectDN, BigInteger serialNumber,
	                     Date startDate, Date endDate, int flags) {
		if (context == null)
			throw new IllegalArgumentException("context == null");
		else if (TextUtils.isEmpty(keyStoreAlias))
			throw new IllegalArgumentException("keyStoreAlias must not be empty");
		else if (subjectDN == null)
			throw new IllegalArgumentException("subjectDN == null");
		else if (serialNumber == null)
			throw new IllegalArgumentException("serialNumber == null");
		else if (startDate == null)
			throw new IllegalArgumentException("startDate == null");
		else if (endDate == null)
			throw new IllegalArgumentException("endDate == null");
		else if (endDate.before(startDate))
			throw new IllegalArgumentException("endDate < startDate");
		mContext = context;
		mKeystoreAlias = keyStoreAlias;
		mKeyType = keyType;
		mKeySize = keySize;
		mSpec = spec;
		mSubjectDN = subjectDN;
		mSerialNumber = serialNumber;
		mStartDate = startDate;
		mEndDate = endDate;
		mFlags = flags;
	}

	public Context getContext() {
		return mContext;
	}

	public String getKeystoreAlias() {
		return mKeystoreAlias;
	}

	public String getKeyType() {
		return mKeyType;
	}

	public int getKeySize() {
		return mKeySize;
	}

	public AlgorithmParameterSpec getAlgorithmParameterSpec() {
		return mSpec;
	}

	public X500Principal getSubjectDN() {
		return mSubjectDN;
	}

	public BigInteger getSerialNumber() {
		return mSerialNumber;
	}

	public Date getStartDate() {
		return mStartDate;
	}

	public Date getEndDate() {
		return mEndDate;
	}

	public boolean isEncryptionRequired() {
		return false;
	}

	@Deprecated
	public static final class Builder {
		private final Context mContext;
		private String mKeystoreAlias;
		private String mKeyType;
		private int mKeySize = -1;
		private AlgorithmParameterSpec mSpec;
		private X500Principal mSubjectDN;
		private BigInteger mSerialNumber;
		private Date mStartDate;
		private Date mEndDate;

		public Builder(Context context) {
			if (context == null)
				throw new NullPointerException("context == null");
			mContext = context;
		}

		public Builder setAlias(String alias) {
			if (alias == null)
				throw new NullPointerException("alias == null");
			mKeystoreAlias = alias;
			return this;
		}

		public Builder setKeyType(String keyType) throws NoSuchAlgorithmException {
			if (keyType == null)
				throw new NullPointerException("keyType == null");
			if (!"RSA".equalsIgnoreCase(keyType) && !"EC".equalsIgnoreCase(keyType))
				throw new NoSuchAlgorithmException("Unsupported key type: " + keyType);
			mKeyType = keyType;
			return this;
		}

		public Builder setKeySize(int keySize) {
			if (keySize < 0)
				throw new IllegalArgumentException("keySize < 0");
			mKeySize = keySize;
			return this;
		}

		public Builder setAlgorithmParameterSpec(AlgorithmParameterSpec spec) {
			if (spec == null)
				throw new NullPointerException("spec == null");
			mSpec = spec;
			return this;
		}

		public Builder setSubject(X500Principal subject) {
			if (subject == null)
				throw new NullPointerException("subject == null");
			mSubjectDN = subject;
			return this;
		}

		public Builder setSerialNumber(BigInteger serialNumber) {
			if (serialNumber == null)
				throw new NullPointerException("serialNumber == null");
			mSerialNumber = serialNumber;
			return this;
		}

		public Builder setStartDate(Date startDate) {
			if (startDate == null)
				throw new NullPointerException("startDate == null");
			mStartDate = startDate;
			return this;
		}

		public Builder setEndDate(Date endDate) {
			if (endDate == null)
				throw new NullPointerException("endDate == null");
			mEndDate = endDate;
			return this;
		}

		public Builder setEncryptionRequired() {
			return this;
		}

		public KeyPairGeneratorSpec build() {
			return new KeyPairGeneratorSpec(mContext, mKeystoreAlias, mKeyType, mKeySize, mSpec,
			                                mSubjectDN, mSerialNumber, mStartDate, mEndDate, 0);
		}
	}
}
