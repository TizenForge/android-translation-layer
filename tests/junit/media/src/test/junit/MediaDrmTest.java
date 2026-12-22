package test.junit;

import android.media.MediaCodec;
import android.media.MediaCrypto;
import android.media.MediaCryptoException;
import android.media.MediaDrm;
import android.media.MediaDrmException;
import android.media.NotProvisionedException;
import android.media.ResourceBusyException;
import android.media.UnsupportedSchemeException;
import java.util.UUID;
import junit.framework.TestCase;

public class MediaDrmTest extends TestCase {
	private static final UUID UNKNOWN = new UUID(0x0123456789abcdefL, 0x0fedcba987654321L);

	public void testUnknownSchemeIsNotSupported() {
		assertFalse(MediaDrm.isCryptoSchemeSupported(UNKNOWN));
	}

	public void testConstructorRejectsAnUnknownScheme() {
		try {
			new MediaDrm(UNKNOWN);
		} catch (UnsupportedSchemeException expected) {
			return;
		}
		fail();
	}

	public void testCryptoRejectsAnUnknownScheme() {
		assertFalse(MediaCrypto.isCryptoSchemeSupported(UNKNOWN));
		try {
			new MediaCrypto(UNKNOWN, new byte[4]);
		} catch (MediaCryptoException expected) {
			return;
		}
		fail();
	}

	public void testCryptoExceptionKeepsItsCode() {
		MediaCodec.CryptoException e = new MediaCodec.CryptoException(MediaCodec.CryptoException.ERROR_NO_KEY, "no key");
		assertEquals(1, MediaCodec.CryptoException.ERROR_NO_KEY);
		assertEquals(MediaCodec.CryptoException.ERROR_NO_KEY, e.getErrorCode());
		assertEquals("no key", e.getMessage());
	}

	public void testExceptionsOfASession() {
		assertTrue(MediaDrmException.class.isAssignableFrom(NotProvisionedException.class));
		assertTrue(MediaDrmException.class.isAssignableFrom(ResourceBusyException.class));
		assertTrue(MediaDrmException.class.isAssignableFrom(UnsupportedSchemeException.class));
	}

	public void testCryptoInfoKeepsItsPattern() {
		MediaCodec.CryptoInfo info = new MediaCodec.CryptoInfo();
		assertEquals(0, info.getPattern().getEncryptBlocks());
		info.setPattern(new MediaCodec.CryptoInfo.Pattern(1, 9));
		info.set(1, new int[] {4}, new int[] {32}, new byte[16], new byte[16], MediaCodec.CRYPTO_MODE_AES_CBC);
		assertEquals(1, info.getPattern().getEncryptBlocks());
		assertEquals(9, info.getPattern().getSkipBlocks());
		assertEquals(MediaCodec.CRYPTO_MODE_AES_CBC, info.mode);
		assertEquals(32, info.numBytesOfEncryptedData[0]);
	}
}
