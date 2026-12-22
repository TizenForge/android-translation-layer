package android.media;

import java.util.Arrays;

/** The data of an encrypted packet for the DRM service. */
final class AtlCrypto {
	private static final int BLOCK = 16;

	// The codes of src/backend/host.h.
	private static final int NO_KEY = -2;
	private static final int BAD_REQUEST = -3;
	private static final int UNAVAILABLE = -4;
	private static final int OUTPUT_NOT_ALLOWED = -5;

	private AtlCrypto() {}

	/** Checks the data and copies it, because an app uses one CryptoInfo for all its packets. */
	static MediaCodec.CryptoInfo copy(MediaCodec.CryptoInfo info) {
		int count = info.numSubSamples;
		if (count <= 0)
			throw new MediaCodec.CryptoException(MediaDrm.ErrorCodes.ERROR_ZERO_SUBSAMPLES, "the packet has no subsamples");
		int[] clear = sizes(info.numBytesOfClearData, count);
		int[] encrypted = sizes(info.numBytesOfEncryptedData, count);
		MediaCodec.CryptoInfo.Pattern pattern = info.getPattern();
		if (info.mode == MediaCodec.CRYPTO_MODE_UNENCRYPTED) {
			for (int i = 0; i < count; i++)
				clear[i] += encrypted[i];
			encrypted = new int[count];
		} else if (info.mode != MediaCodec.CRYPTO_MODE_AES_CTR || pattern.getEncryptBlocks() != 0 || pattern.getSkipBlocks() != 0) {
			throw new MediaCodec.CryptoException(MediaCodec.CryptoException.ERROR_UNSUPPORTED_OPERATION, "the device decrypts only the scheme cenc");
		}
		MediaCodec.CryptoInfo copy = new MediaCodec.CryptoInfo();
		copy.set(count, clear, encrypted, block(info.key), block(info.iv), info.mode);
		return copy;
	}

	static int size(MediaCodec.CryptoInfo info) {
		int size = 0;
		for (int i = 0; i < info.numSubSamples; i++)
			size += info.numBytesOfClearData[i] + info.numBytesOfEncryptedData[i];
		return size;
	}

	static MediaCodec.CryptoException exception(int code) {
		switch (code) {
			case NO_KEY:
				return new MediaCodec.CryptoException(MediaCodec.CryptoException.ERROR_NO_KEY, "Crypto key not available");
			case OUTPUT_NOT_ALLOWED:
				return new MediaCodec.CryptoException(MediaCodec.CryptoException.ERROR_INSUFFICIENT_OUTPUT_PROTECTION, "Required output protections are not active");
			case UNAVAILABLE:
				return new MediaCodec.CryptoException(MediaCodec.CryptoException.ERROR_SESSION_NOT_OPENED, "Attempted to use a closed session");
			case BAD_REQUEST:
			default:
				return new MediaCodec.CryptoException(MediaCodec.CryptoException.ERROR_UNSUPPORTED_OPERATION, "Operation not supported in this configuration");
		}
	}

	private static int[] sizes(int[] sizes, int count) {
		if (sizes == null)
			return new int[count];
		if (sizes.length < count)
			throw new IllegalArgumentException("the sizes of the subsamples are missing");
		return Arrays.copyOf(sizes, count);
	}

	private static byte[] block(byte[] value) {
		return value == null ? new byte[BLOCK] : Arrays.copyOf(value, BLOCK);
	}
}
