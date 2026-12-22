package test.junit;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import android.test.AndroidTestCase;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.atomic.AtomicInteger;

public class AudioTrackModesTest extends AndroidTestCase {
	private static final int RATE = 48000;
	private static final int FRAMES = RATE / 10;

	private AudioTrack track;

	@Override
	protected void tearDown() throws Exception {
		if (track != null)
			track.release();
		super.tearDown();
	}

	private static AudioFormat format(int encoding) {
		return new AudioFormat.Builder().setSampleRate(RATE).setEncoding(encoding).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build();
	}

	private AudioTrack make(int encoding, int frameBytes, int mode) {
		track = new AudioTrack.Builder()
				.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
				.setAudioFormat(format(encoding))
				.setBufferSizeInBytes(FRAMES * frameBytes)
				.setTransferMode(mode)
				.build();
		return track;
	}

	private void waitForHead(final int frames) throws Exception {
		Wait.until("head position " + frames, new Wait() {
			@Override
			boolean done() {
				return track.getPlaybackHeadPosition() >= frames;
			}
		});
	}

	public void testFloatTrackTakesOnlyFloatArrays() throws Exception {
		make(AudioFormat.ENCODING_PCM_FLOAT, 8, AudioTrack.MODE_STREAM);
		assertEquals(AudioFormat.ENCODING_PCM_FLOAT, track.getAudioFormat());
		assertEquals(AudioTrack.ERROR_INVALID_OPERATION, track.write(new byte[64], 0, 64));
		assertEquals(AudioTrack.ERROR_INVALID_OPERATION, track.write(new short[64], 0, 64));
		assertEquals(FRAMES * 2, track.write(new float[FRAMES * 2], 0, FRAMES * 2, AudioTrack.WRITE_NON_BLOCKING));
		track.play();
		waitForHead(1);
	}

	public void testByteTrackTakesNoFloatArray() throws Exception {
		make(AudioFormat.ENCODING_PCM_8BIT, 2, AudioTrack.MODE_STREAM);
		byte[] silence = new byte[FRAMES * 2];
		java.util.Arrays.fill(silence, (byte)128);
		assertEquals(AudioTrack.ERROR_INVALID_OPERATION, track.write(new float[64], 0, 64, AudioTrack.WRITE_NON_BLOCKING));
		assertEquals(silence.length, track.write(silence, 0, silence.length));
		track.play();
		waitForHead(1);
	}

	public void testWideIntegersPlay() throws Exception {
		int[] encodings = {AudioFormat.ENCODING_PCM_24BIT_PACKED, AudioFormat.ENCODING_PCM_32BIT};
		int[] bytes = {6, 8};
		for (int i = 0; i < encodings.length; i++) {
			make(encodings[i], bytes[i], AudioTrack.MODE_STREAM);
			ByteBuffer data = ByteBuffer.allocateDirect(FRAMES * bytes[i]).order(ByteOrder.nativeOrder());
			assertEquals(data.capacity(), track.write(data, data.capacity(), AudioTrack.WRITE_NON_BLOCKING));
			assertEquals(data.capacity(), data.position());
			track.play();
			waitForHead(1);
			track.release();
		}
	}

	public void testWriteChecksItsArguments() {
		make(AudioFormat.ENCODING_PCM_16BIT, 4, AudioTrack.MODE_STREAM);
		byte[] data = new byte[64];
		assertEquals(AudioTrack.ERROR_BAD_VALUE, track.write(data, -1, 4));
		assertEquals(AudioTrack.ERROR_BAD_VALUE, track.write(data, 0, -4));
		assertEquals(AudioTrack.ERROR_BAD_VALUE, track.write(data, 32, 64));
		assertEquals(AudioTrack.ERROR_BAD_VALUE, track.write(data, 0, 4, 7));
		assertEquals(AudioTrack.ERROR_BAD_VALUE, track.write((byte[])null, 0, 4));
		assertEquals(AudioTrack.ERROR_BAD_VALUE, track.write(ByteBuffer.allocate(4), 8, AudioTrack.WRITE_BLOCKING));
		track.release();
		assertEquals(AudioTrack.ERROR_INVALID_OPERATION, track.write(data, 0, 64));
	}

	public void testStaticTrackNeedsDataAndLoops() throws Exception {
		make(AudioFormat.ENCODING_PCM_16BIT, 4, AudioTrack.MODE_STATIC);
		assertEquals(AudioTrack.STATE_NO_STATIC_DATA, track.getState());
		assertEquals(AudioTrack.SUCCESS, track.setLoopPoints(0, FRAMES, 1));
		assertEquals(FRAMES * 4, track.write(new byte[FRAMES * 4], 0, FRAMES * 4));
		assertEquals(AudioTrack.STATE_INITIALIZED, track.getState());
		assertEquals(AudioTrack.ERROR_BAD_VALUE, track.setLoopPoints(0, FRAMES * 2, 1));
		assertEquals(AudioTrack.ERROR_BAD_VALUE, track.setPlaybackHeadPosition(FRAMES * 2));
		assertEquals(AudioTrack.SUCCESS, track.setLoopPoints(0, FRAMES, 2));
		track.play();
		waitForHead(FRAMES * 3);
		assertEquals(FRAMES * 3, track.getPlaybackHeadPosition());
		track.stop();
		assertEquals(AudioTrack.SUCCESS, track.reloadStaticData());
		track.play();
		waitForHead(1);
	}

	public void testStreamTrackHasNoLoops() {
		make(AudioFormat.ENCODING_PCM_16BIT, 4, AudioTrack.MODE_STREAM);
		assertEquals(AudioTrack.ERROR_INVALID_OPERATION, track.setLoopPoints(0, 100, 1));
		assertEquals(AudioTrack.ERROR_INVALID_OPERATION, track.setPlaybackHeadPosition(0));
		assertEquals(AudioTrack.ERROR_INVALID_OPERATION, track.reloadStaticData());
	}

	public void testMarkerAndPeriodAreReported() throws Exception {
		make(AudioFormat.ENCODING_PCM_16BIT, 4, AudioTrack.MODE_STATIC);
		track.write(new byte[FRAMES * 4], 0, FRAMES * 4);
		final AtomicInteger markers = new AtomicInteger(), periods = new AtomicInteger();
		track.setPlaybackPositionUpdateListener(new AudioTrack.OnPlaybackPositionUpdateListener() {
			@Override
			public void onMarkerReached(AudioTrack from) {
				markers.incrementAndGet();
			}

			@Override
			public void onPeriodicNotification(AudioTrack from) {
				periods.incrementAndGet();
			}
		}, new Handler(Looper.getMainLooper()));
		assertEquals(AudioTrack.SUCCESS, track.setNotificationMarkerPosition(FRAMES / 2));
		assertEquals(AudioTrack.SUCCESS, track.setPositionNotificationPeriod(FRAMES / 4));
		assertEquals(FRAMES / 2, track.getNotificationMarkerPosition());
		assertEquals(FRAMES / 4, track.getPositionNotificationPeriod());
		track.setLoopPoints(0, FRAMES, 1);
		track.play();
		Wait.until("the notifications", new Wait() {
			@Override
			boolean done() {
				return markers.get() >= 1 && periods.get() >= 7;
			}
		});
		assertEquals(1, markers.get());
	}

	public void testBuilderRefusesWrongValues() {
		AudioTrack.Builder builder = new AudioTrack.Builder();
		try {
			builder.setAudioAttributes(null);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		try {
			builder.setAudioFormat(null);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		try {
			builder.setBufferSizeInBytes(0);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		try {
			builder.setTransferMode(9);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		try {
			builder.setPerformanceMode(9);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		try {
			builder.setSessionId(-1);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testVolumeAndRateAnswers() {
		make(AudioFormat.ENCODING_PCM_16BIT, 4, AudioTrack.MODE_STREAM);
		assertEquals(0f, AudioTrack.getMinVolume());
		assertEquals(1f, AudioTrack.getMaxVolume());
		assertEquals(AudioTrack.SUCCESS, track.setVolume(0.5f));
		assertEquals(AudioTrack.SUCCESS, track.setStereoVolume(0.2f, 0.8f));
		assertEquals(AudioTrack.SUCCESS, track.setPlaybackRate(RATE / 2));
		assertEquals(RATE / 2, track.getPlaybackRate());
		assertEquals(AudioTrack.ERROR_BAD_VALUE, track.setPlaybackRate(0));
		assertEquals(0, track.getUnderrunCount());
		track.release();
		assertEquals(AudioTrack.ERROR_INVALID_OPERATION, track.setVolume(0.5f));
	}
}
