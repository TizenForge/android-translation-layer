package test.junit;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTimestamp;
import android.media.AudioTrack;
import android.media.metrics.LogSessionId;
import android.os.SystemClock;
import android.test.AndroidTestCase;
import java.nio.ByteBuffer;

public class AudioTrackTest extends AndroidTestCase {
	private static final int RATE = 48000;
	private static final int FRAME = 4;
	private static final int SECOND = RATE * FRAME;

	private AudioTrack track;

	private static AudioTrack newTrack(int bytes) {
		return new AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_STEREO,
				AudioFormat.ENCODING_PCM_16BIT, bytes, AudioTrack.MODE_STREAM);
	}

	private static class Probe extends AudioTrack {
		Probe() {
			super(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT, RATE, AudioTrack.MODE_STREAM);
		}

		void finalizeNow() {
			super.finalize();
		}
	}

	@Override
	protected void setUp() {
		track = newTrack(SECOND);
	}

	@Override
	protected void tearDown() {
		track.release();
	}

	private static void write(AudioTrack track, int bytes) {
		assertEquals(bytes, track.write(new byte[bytes], 0, bytes));
	}

	private void refill() throws Exception {
		final int[] left = {SECOND};
		Wait.until("room for the new data", new Wait() {
			@Override
			boolean done() {
				left[0] -= track.write(new byte[left[0]], 0, left[0]);
				return left[0] == 0;
			}
		});
	}

	private void waitForHead(final int frames) throws Exception {
		Wait.until("the head at " + frames, new Wait() {
			@Override
			boolean done() {
				return track.getPlaybackHeadPosition() >= frames;
			}
		});
	}

	private static void assertCannotPlay(AudioTrack track) {
		try {
			track.play();
			fail();
		} catch (IllegalStateException expected) {
		}
	}

	public void testTimestampNeedsAPlayingTrack() throws Exception {
		final AudioTimestamp timestamp = new AudioTimestamp();
		assertFalse(track.getTimestamp(timestamp));
		final int[] written = {SECOND};
		write(track, SECOND);
		track.play();
		// the output can be some seconds late, so the track must not become empty
		Wait.until("the timestamp", new Wait() {
			@Override
			boolean done() {
				written[0] += track.write(new byte[SECOND], 0, SECOND, AudioTrack.WRITE_NON_BLOCKING);
				return track.getTimestamp(timestamp) && timestamp.framePosition > 0;
			}
		});
		assertTrue(timestamp.framePosition <= written[0] / FRAME);
		assertTrue(Math.abs(System.nanoTime() - timestamp.nanoTime) < 1000000000L);
		track.pause();
		track.flush();
		assertFalse(track.getTimestamp(timestamp));
		track.release();
		assertFalse(track.getTimestamp(timestamp));
	}

	public void testStarvedTrackCountsAnUnderrun() throws Exception {
		assertEquals(0, track.getUnderrunCount());
		write(track, SECOND);
		track.play();
		waitForHead(RATE * 3 / 4);
		SystemClock.sleep(800);
		write(track, SECOND / 8);
		Wait.until("an underrun", new Wait() {
			@Override
			boolean done() {
				return track.getUnderrunCount() > 0;
			}
		});
	}

	public void testNullTimestampIsRefused() {
		try {
			track.getTimestamp(null);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testHeadStartsAgainAfterAFlush() throws Exception {
		write(track, SECOND);
		assertEquals(0, track.getPlaybackHeadPosition());
		track.play();
		waitForHead(RATE / 4);
		track.pause();
		assertEquals(AudioTrack.PLAYSTATE_PAUSED, track.getPlayState());
		assertTrue(track.getPlaybackHeadPosition() > 0);
		track.flush();
		assertEquals(0, track.getPlaybackHeadPosition());
		refill();
		track.play();
		waitForHead(RATE / 8);
		assertTrue(track.getPlaybackHeadPosition() < RATE * 3 / 4);
	}

	public void testHeadStaysWhileTheTrackIsPaused() throws Exception {
		write(track, SECOND);
		track.play();
		waitForHead(RATE / 8);
		track.pause();
		SystemClock.sleep(200);
		int paused = track.getPlaybackHeadPosition();
		SystemClock.sleep(200);
		assertEquals(paused, track.getPlaybackHeadPosition());
		track.play();
		write(track, SECOND);
		waitForHead(paused + RATE / 8);
	}

	public void testHeadStartsAgainAfterAStop() throws Exception {
		write(track, SECOND);
		track.play();
		waitForHead(RATE / 2);
		track.stop();
		assertEquals(AudioTrack.PLAYSTATE_STOPPED, track.getPlayState());
		Wait.until("the head at zero", new Wait() {
			@Override
			boolean done() {
				return track.getPlaybackHeadPosition() == 0;
			}
		});
		assertFalse(track.getTimestamp(new AudioTimestamp()));
		track.flush();
		refill();
		track.play();
		waitForHead(RATE / 8);
		assertTrue(track.getPlaybackHeadPosition() < RATE * 3 / 4);
	}

	public void testHeadCountsOnlyTheWrittenFrames() throws Exception {
		track.release();
		track = newTrack(SECOND / 2);
		track.play();
		SystemClock.sleep(300);
		assertEquals(0, track.getPlaybackHeadPosition());
		write(track, SECOND / 2);
		assertTrue(track.getPlaybackHeadPosition() < RATE / 4);
		waitForHead(RATE / 2);
		SystemClock.sleep(200);
		assertEquals(RATE / 2, track.getPlaybackHeadPosition());
		write(track, SECOND / 2);
		assertTrue(track.getPlaybackHeadPosition() < RATE * 3 / 4);
		waitForHead(RATE);
		SystemClock.sleep(200);
		assertEquals(RATE, track.getPlaybackHeadPosition());
	}

	public void testReleaseOfAnotherTrackKeepsTheClock() throws Exception {
		AudioTrack old = newTrack(SECOND);
		write(track, SECOND);
		track.play();
		old.release();
		waitForHead(RATE / 4);
		assertEquals(AudioTrack.STATE_UNINITIALIZED, old.getState());
		assertEquals(AudioTrack.STATE_INITIALIZED, track.getState());
	}

	public void testReleasedTrackIsUninitialized() {
		track.release();
		assertEquals(AudioTrack.STATE_UNINITIALIZED, track.getState());
		assertCannotPlay(track);
		try {
			track.stop();
			fail();
		} catch (IllegalStateException expected) {
		}
		assertEquals(AudioTrack.ERROR_INVALID_OPERATION, track.setVolume(1f));
	}

	public void testFinalizedTrackKeepsItsStateButCannotPlay() {
		Probe probe = new Probe();
		assertEquals(AudioTrack.STATE_INITIALIZED, probe.getState());
		probe.finalizeNow();
		assertEquals(AudioTrack.STATE_INITIALIZED, probe.getState());
		assertCannotPlay(probe);
		probe.release();
		assertEquals(AudioTrack.STATE_UNINITIALIZED, probe.getState());
	}

	public void testVolumeIsClampedAndMustBeANumber() {
		assertEquals(AudioTrack.SUCCESS, track.setVolume(2f));
		assertEquals(AudioTrack.SUCCESS, track.setVolume(-1f));
		assertEquals(AudioTrack.SUCCESS, track.setStereoVolume(0.5f, 0.25f));
		try {
			track.setVolume(Float.NaN);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		try {
			track.setStereoVolume(1f, Float.NaN);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testUnknownWriteModeIsRefused() {
		assertEquals(AudioTrack.ERROR_BAD_VALUE, track.write(new byte[16], 0, 16, 7));
		assertEquals(AudioTrack.ERROR_BAD_VALUE, track.write(ByteBuffer.allocate(16), 16, 7));
	}

	public void testNonBlockingWriteStopsAtTheFullBuffer() {
		int size = SECOND * 4;
		int written = track.write(new byte[size], 0, size, AudioTrack.WRITE_NON_BLOCKING);
		assertTrue("written " + written, written > 0 && written < size);
		ByteBuffer buffer = ByteBuffer.allocateDirect(size);
		assertEquals(0, track.write(buffer, size, AudioTrack.WRITE_NON_BLOCKING));
		assertEquals(0, buffer.position());
	}

	public void testBlockingWriteTakesAllData() {
		track.release();
		track = newTrack(SECOND / 10);
		track.play();
		int size = SECOND / 4;
		assertEquals(size, track.write(new byte[size], 0, size, AudioTrack.WRITE_BLOCKING));
		write(track, size);
		assertEquals(size / 2, track.write(new short[size / 2], 0, size / 2));
		ByteBuffer direct = ByteBuffer.allocateDirect(size);
		assertEquals(size, track.write(direct, size, AudioTrack.WRITE_BLOCKING));
		assertEquals(size, direct.position());
		ByteBuffer heap = ByteBuffer.allocate(size + 8);
		heap.position(8);
		assertEquals(size, track.write(heap, size, AudioTrack.WRITE_BLOCKING));
		assertEquals(size + 8, heap.position());
	}

	public void testWriteOfMoreThanTheBufferHoldsIsRefused() {
		ByteBuffer small = ByteBuffer.allocateDirect(64);
		assertEquals(AudioTrack.ERROR_BAD_VALUE, track.write(small, 128, AudioTrack.WRITE_BLOCKING));
		assertEquals(0, small.position());
	}

	public void testLogSessionIdStartsAsNone() {
		assertSame(LogSessionId.LOG_SESSION_ID_NONE, track.getLogSessionId());
		track.setLogSessionId(LogSessionId.LOG_SESSION_ID_NONE);
		assertSame(LogSessionId.LOG_SESSION_ID_NONE, track.getLogSessionId());
		try {
			track.setLogSessionId(null);
			fail();
		} catch (NullPointerException expected) {
		}
		track.release();
		assertSame(LogSessionId.LOG_SESSION_ID_NONE, track.getLogSessionId());
		try {
			track.setLogSessionId(LogSessionId.LOG_SESSION_ID_NONE);
			fail();
		} catch (IllegalStateException expected) {
		}
	}

	public void testSurroundTrackPlaysAllFrames() throws Exception {
		int mask = AudioFormat.CHANNEL_OUT_5POINT1;
		int frame = 12;
		int size = Math.max(AudioTrack.getMinBufferSize(RATE, mask, AudioFormat.ENCODING_PCM_16BIT), RATE / 10 * frame) / frame * frame;
		track.release();
		track = new AudioTrack(AudioManager.STREAM_MUSIC, RATE, mask, AudioFormat.ENCODING_PCM_16BIT, size, AudioTrack.MODE_STREAM);
		assertEquals(AudioTrack.STATE_INITIALIZED, track.getState());
		assertEquals(size, track.write(new byte[size], 0, size, AudioTrack.WRITE_NON_BLOCKING));
		track.play();
		waitForHead(size / frame);
		assertEquals(size / frame, track.getPlaybackHeadPosition());
	}
}
