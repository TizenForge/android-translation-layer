package test.junit;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.PlaybackParams;
import android.os.SystemClock;
import android.test.AndroidTestCase;

public class AudioTrackSpeedTest extends AndroidTestCase {
	private static final int RATE = 48000;
	private static final int SECOND = RATE * 4;

	private AudioTrack track;

	private static AudioTrack newTrack(int encoding, int bytes) {
		return new AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_STEREO, encoding, bytes, AudioTrack.MODE_STREAM);
	}

	private static int minBuffer() {
		return AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
	}

	@Override
	protected void setUp() {
		track = newTrack(AudioFormat.ENCODING_PCM_16BIT, SECOND * 2);
	}

	@Override
	protected void tearDown() {
		track.release();
	}

	private static PlaybackParams params() {
		return new PlaybackParams();
	}

	private void assertParams(float speed, float pitch, int fallback) {
		PlaybackParams params = track.getPlaybackParams();
		assertEquals(speed, params.getSpeed());
		assertEquals(pitch, params.getPitch());
		assertEquals(fallback, params.getAudioFallbackMode());
	}

	private void set(PlaybackParams params, float speed, float pitch, int fallback) {
		track.setPlaybackParams(params);
		assertParams(speed, pitch, fallback);
	}

	private void refuse(PlaybackParams params) {
		PlaybackParams before = track.getPlaybackParams();
		try {
			track.setPlaybackParams(params);
			fail("accepted");
		} catch (IllegalArgumentException expected) {
		}
		assertParams(before.getSpeed(), before.getPitch(), before.getAudioFallbackMode());
	}

	public void testUnsetParamsThrow() {
		try {
			params().getSpeed();
			fail();
		} catch (IllegalStateException expected) {
		}
		try {
			params().setSpeed(2f).getPitch();
			fail();
		} catch (IllegalStateException expected) {
		}
		try {
			params().getAudioFallbackMode();
			fail();
		} catch (IllegalStateException expected) {
		}
		try {
			params().setPitch(-1f);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testSpeedRangeWithTheFailFallback() {
		assertParams(1f, 1f, PlaybackParams.AUDIO_FALLBACK_MODE_FAIL);
		refuse(params().setSpeed(7f));
		set(params().setSpeed(6f), 6f, 1f, 2);
		refuse(params().setSpeed(0.05f));
		set(params().setSpeed(0.1f), 0.1f, 1f, 2);
	}

	public void testUnsetParamsKeepTheirValue() {
		set(params(), 1f, 1f, 2);
		set(params().setSpeed(2f), 2f, 1f, 2);
		set(params().setPitch(1.5f), 2f, 1.5f, 2);
		set(params().setPitch(1f), 2f, 1f, 2);
		set(params().allowDefaults(), 1f, 1f, 0);
	}

	public void testRangeWithTheDefaultFallback() {
		set(params().allowDefaults(), 1f, 1f, 0);
		refuse(params().setSpeed(0.001f));
		refuse(params().setSpeed(30f));
		set(params().setSpeed(8f), 8f, 1f, 0);
		set(params().setPitch(8f), 8f, 8f, 0);
		refuse(params().setPitch(0.1f));
		set(params().setSpeed(15f).setPitch(1f), 15f, 1f, 0);
		set(params().setSpeed(0.05f), 0.05f, 1f, 0);
		refuse(params().setSpeed(1f).setPitch(300f));
	}

	public void testFailFallbackChecksTheCurrentSpeed() {
		set(params().setSpeed(7f).setAudioFallbackMode(PlaybackParams.AUDIO_FALLBACK_MODE_MUTE), 7f, 1f, 1);
		refuse(params().setAudioFallbackMode(PlaybackParams.AUDIO_FALLBACK_MODE_FAIL));
	}

	public void testSmallBufferLimitsTheSpeed() {
		track.release();
		track = newTrack(AudioFormat.ENCODING_PCM_16BIT, minBuffer());
		refuse(params().setSpeed(4f));
		refuse(params().setSpeed(2f));
		set(params().setSpeed(0.5f).setPitch(0.5f), 0.5f, 0.5f, 2);
		set(params().setSpeed(0.5f), 0.5f, 0.5f, 2);
	}

	public void testNullParamsAreRefused() {
		try {
			track.setPlaybackParams(null);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		assertNotSame(track.getPlaybackParams(), track.getPlaybackParams());
	}

	public void testUninitializedTrackHasNoParams() {
		track.release();
		track = newTrack(AudioFormat.ENCODING_AC3, minBuffer());
		assertEquals(AudioTrack.STATE_UNINITIALIZED, track.getState());
		try {
			track.setPlaybackParams(params().setSpeed(2f));
			fail();
		} catch (IllegalStateException expected) {
		}
		try {
			track.getPlaybackParams();
			fail();
		} catch (IllegalStateException expected) {
		}
	}

	public void testPlaybackRateIsApartFromTheParams() {
		assertEquals(RATE, track.getPlaybackRate());
		assertEquals(AudioTrack.SUCCESS, track.setPlaybackRate(RATE / 2));
		assertEquals(RATE / 2, track.getPlaybackRate());
		assertEquals(RATE, track.getSampleRate());
		assertParams(1f, 1f, PlaybackParams.AUDIO_FALLBACK_MODE_FAIL);
		assertEquals(AudioTrack.ERROR_BAD_VALUE, track.setPlaybackRate(0));
		assertEquals(AudioTrack.ERROR_BAD_VALUE, track.setPlaybackRate(-1));
		assertEquals(RATE / 2, track.getPlaybackRate());
	}

	public void testHeadMovesWithTheSpeed() throws Exception {
		track.setPlaybackParams(params().setSpeed(2f));
		assertEquals(SECOND * 2, track.write(new byte[SECOND * 2], 0, SECOND * 2));
		track.play();
		Wait.until("the start", new Wait() {
			@Override
			boolean done() {
				return track.getPlaybackHeadPosition() > RATE / 4;
			}
		});
		long start = SystemClock.elapsedRealtimeNanos();
		final int from = track.getPlaybackHeadPosition();
		Wait.until("one second of sound", new Wait() {
			@Override
			boolean done() {
				return track.getPlaybackHeadPosition() >= from + RATE;
			}
		});
		double seconds = (SystemClock.elapsedRealtimeNanos() - start) / 1e9;
		assertEquals(0.5, seconds, 0.2);
	}
}
