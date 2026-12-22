package test.junit;

import android.media.MediaCodec;
import junit.framework.TestCase;

public class MediaCodecTest extends TestCase {
	public void testCryptoInfoSet() {
		MediaCodec.CryptoInfo info = new MediaCodec.CryptoInfo();
		int[] clear = {1, 2};
		int[] encrypted = {3, 4};
		byte[] key = new byte[16];
		byte[] iv = new byte[16];
		info.set(2, clear, encrypted, key, iv, MediaCodec.CRYPTO_MODE_AES_CTR);
		assertEquals(2, info.numSubSamples);
		assertSame(clear, info.numBytesOfClearData);
		assertSame(encrypted, info.numBytesOfEncryptedData);
		assertSame(key, info.key);
		assertSame(iv, info.iv);
		assertEquals(MediaCodec.CRYPTO_MODE_AES_CTR, info.mode);
	}

	public void testCryptoInfoPattern() {
		MediaCodec.CryptoInfo info = new MediaCodec.CryptoInfo();
		info.setPattern(new MediaCodec.CryptoInfo.Pattern(1, 9));
		assertEquals(1, info.getPattern().getEncryptBlocks());
		assertEquals(9, info.getPattern().getSkipBlocks());
		info.setPattern(null);
		assertEquals(0, info.getPattern().getEncryptBlocks());
		assertEquals(0, info.getPattern().getSkipBlocks());
	}

	public void testCryptoInfoSetResetsPattern() {
		MediaCodec.CryptoInfo info = new MediaCodec.CryptoInfo();
		info.setPattern(new MediaCodec.CryptoInfo.Pattern(1, 9));
		info.set(1, new int[] {0}, new int[] {16}, null, null, MediaCodec.CRYPTO_MODE_AES_CBC);
		assertEquals(0, info.getPattern().getEncryptBlocks());
	}
}
