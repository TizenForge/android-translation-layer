package test.junit;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.test.AndroidTestCase;
import java.io.IOException;
import java.nio.ByteBuffer;

public class MediaCodecFormatTest extends AndroidTestCase {
	private static MediaFormat video() {
		return MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 320, 240);
	}

	private static MediaFormat audio() {
		MediaFormat format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 44100, 2);
		format.setByteBuffer("csd-0", ByteBuffer.wrap(new byte[] {0x12, 0x10}));
		return format;
	}

	private static MediaCodec configured(MediaFormat format) throws IOException {
		MediaCodec codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
		boolean done = false;
		try {
			codec.configure(format, null, null, 0);
			done = true;
			return codec;
		} finally {
			if (!done)
				codec.release();
		}
	}

	private static void assertAccepted(MediaFormat format) throws IOException {
		configured(format).release();
	}

	private static void assertRefused(MediaFormat format) throws IOException {
		try {
			configured(format).release();
		} catch (MediaCodec.CodecException expected) {
			return;
		}
		fail("configure accepts " + format);
	}

	private static void assertNeedsAnInteger(MediaFormat format, String key) throws IOException {
		format.setFloat(key, 320f);
		assertRefused(format);
		format.setLong(key, 320L);
		assertRefused(format);
		format.setString(key, "320");
		assertRefused(format);
		format.removeKey(key);
		assertRefused(format);
	}

	public void testVideoAcceptsAFloatFrameRate() throws Exception {
		MediaFormat format = video();
		format.setFloat(MediaFormat.KEY_FRAME_RATE, 23.976f);
		MediaCodec codec = configured(format);
		MediaFormat output = codec.getOutputFormat();
		assertEquals(320, output.getInteger(MediaFormat.KEY_WIDTH));
		assertEquals(240, output.getInteger(MediaFormat.KEY_HEIGHT));
		codec.release();
	}

	public void testVideoAcceptsAFrameRateOfEachType() throws Exception {
		MediaFormat format = video();
		assertAccepted(format);
		format.setInteger(MediaFormat.KEY_FRAME_RATE, 24);
		assertAccepted(format);
		format.setLong(MediaFormat.KEY_FRAME_RATE, 24L);
		assertAccepted(format);
		format.setString(MediaFormat.KEY_FRAME_RATE, "24");
		assertAccepted(format);
	}

	public void testMaxInputSizeOfAnotherTypeIsIgnored() throws Exception {
		for (MediaFormat format : new MediaFormat[] {video(), audio()}) {
			format.setLong(MediaFormat.KEY_MAX_INPUT_SIZE, 300000L);
			assertAccepted(format);
			format.setFloat(MediaFormat.KEY_MAX_INPUT_SIZE, 300000f);
			assertAccepted(format);
			format.setString(MediaFormat.KEY_MAX_INPUT_SIZE, "300000");
			assertAccepted(format);
		}
	}

	public void testMaxInputSizeSetsTheBufferSize() throws Exception {
		MediaFormat format = audio();
		format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 300000);
		MediaCodec codec = configured(format);
		codec.start();
		int index = codec.dequeueInputBuffer(5000000);
		assertTrue(index >= 0);
		assertTrue(codec.getInputBuffer(index).capacity() >= 300000);
		codec.release();
	}

	public void testVideoSizeMustBeAnInteger() throws Exception {
		assertNeedsAnInteger(video(), MediaFormat.KEY_WIDTH);
		assertNeedsAnInteger(video(), MediaFormat.KEY_HEIGHT);
	}

	public void testAudioParametersMustBeIntegers() throws Exception {
		assertNeedsAnInteger(audio(), MediaFormat.KEY_SAMPLE_RATE);
		assertNeedsAnInteger(audio(), MediaFormat.KEY_CHANNEL_COUNT);
	}

	public void testCodecCanBeConfiguredAfterARefusedFormat() throws Exception {
		MediaFormat bad = video();
		bad.setFloat(MediaFormat.KEY_WIDTH, 320f);
		MediaCodec codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
		try {
			codec.configure(bad, null, null, 0);
			fail();
		} catch (MediaCodec.CodecException expected) {
		}
		codec.reset();
		codec.configure(video(), null, null, 0);
		codec.release();
	}

	public void testReleasedCodecCannotBeReset() throws Exception {
		MediaCodec codec = configured(video());
		codec.release();
		try {
			codec.reset();
			fail();
		} catch (IllegalStateException expected) {
		}
	}

	public void testCodecStartsAgainAfterAReset() throws Exception {
		MediaCodec codec = configured(video());
		codec.start();
		codec.reset();
		codec.configure(video(), null, null, 0);
		codec.start();
		assertTrue(codec.dequeueInputBuffer(5000000) >= 0);
		codec.release();
	}
}
