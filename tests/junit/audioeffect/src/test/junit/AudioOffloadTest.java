package test.junit;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import java.util.concurrent.Executor;
import junit.framework.TestCase;

public class AudioOffloadTest extends TestCase {
	private static final AudioFormat PCM = new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
		.setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build();
	private static final AudioAttributes MEDIA = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build();

	public void testPcmHasNoOffloadAndNoDirectPlayback() {
		assertEquals(AudioManager.PLAYBACK_OFFLOAD_NOT_SUPPORTED, AudioManager.getPlaybackOffloadSupport(PCM, MEDIA));
		assertFalse(AudioManager.isOffloadedPlaybackSupported(PCM, MEDIA));
		assertFalse(AudioTrack.isDirectPlaybackSupported(PCM, MEDIA));
	}

	private static final Executor DIRECT = new Executor() {
		@Override
		public void execute(Runnable command) {
			command.run();
		}
	};

	private AudioTrack track() {
		return new AudioTrack.Builder().setAudioFormat(PCM).setAudioAttributes(MEDIA).build();
	}

	public void testStreamEventCallbackNeedsOffload() {
		AudioTrack track = track();
		AudioTrack.StreamEventCallback callback = new AudioTrack.StreamEventCallback() {};
		try {
			assertFalse(track.isOffloadedPlayback());
			try {
				track.registerStreamEventCallback(DIRECT, callback);
				fail();
			} catch (IllegalStateException expected) {
			}
			try {
				track.unregisterStreamEventCallback(callback);
				fail();
			} catch (IllegalStateException expected) {
			}
		} finally {
			track.release();
		}
	}

	public void testStreamEventCallbackNull() {
		AudioTrack track = track();
		try {
			try {
				track.registerStreamEventCallback(DIRECT, null);
				fail();
			} catch (IllegalArgumentException expected) {
			}
			try {
				track.unregisterStreamEventCallback(null);
				fail();
			} catch (IllegalArgumentException expected) {
			}
		} finally {
			track.release();
		}
	}

	public void testNullIsRefused() {
		try {
			AudioManager.getPlaybackOffloadSupport(null, MEDIA);
			fail();
		} catch (NullPointerException expected) {
		}
		try {
			AudioManager.isOffloadedPlaybackSupported(PCM, null);
			fail();
		} catch (NullPointerException expected) {
		}
		try {
			AudioTrack.isDirectPlaybackSupported(null, MEDIA);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}
}
