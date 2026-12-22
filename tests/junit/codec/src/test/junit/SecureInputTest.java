package test.junit;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.test.InstrumentationTestCase;

public class SecureInputTest extends InstrumentationTestCase {
	private static final long LIMIT_US = 5000000;

	private MediaCodec codec;
	private AacClip clip;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		clip = new AacClip(getInstrumentation().getContext().getAssets());
		codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
		codec.configure(AacClip.format(), null, null, 0);
		codec.start();
	}

	@Override
	protected void tearDown() throws Exception {
		codec.release();
		super.tearDown();
	}

	public void testSecureInputNeedsACrypto() {
		byte[] frame = clip.frames.get(0);
		int index = codec.dequeueInputBuffer(LIMIT_US);
		codec.getInputBuffer(index).put(frame);
		MediaCodec.CryptoInfo info = new MediaCodec.CryptoInfo();
		info.set(1, new int[] {0}, new int[] {frame.length}, new byte[16], new byte[16], MediaCodec.CRYPTO_MODE_AES_CTR);
		try {
			codec.queueSecureInputBuffer(index, 0, info, 0, 0);
		} catch (RuntimeException expected) {
			return;
		}
		fail();
	}
}
