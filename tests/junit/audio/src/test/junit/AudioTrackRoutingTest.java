package test.junit;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRouting;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import android.test.AndroidTestCase;
import java.util.concurrent.atomic.AtomicInteger;

public class AudioTrackRoutingTest extends AndroidTestCase {
	private static final int RATE = 48000;
	private static final int BYTES = RATE / 4 * 4;

	private final Handler main = new Handler(Looper.getMainLooper());
	private AudioTrack track;

	private class Listener implements AudioRouting.OnRoutingChangedListener {
		final AtomicInteger calls = new AtomicInteger();
		volatile boolean wrongRouter;
		volatile boolean wrongThread;

		@Override
		public void onRoutingChanged(AudioRouting router) {
			wrongRouter |= router != track;
			wrongThread |= Looper.myLooper() != Looper.getMainLooper();
			calls.incrementAndGet();
		}

		void expect(final int count) throws Exception {
			Wait.until("routing call " + count, new Wait() {
				@Override
				boolean done() {
					return calls.get() >= count;
				}
			});
			assertEquals(count, calls.get());
			assertFalse(wrongRouter);
			assertFalse(wrongThread);
		}
	}

	@Override
	protected void setUp() throws Exception {
		// the test thread has a looper that does not loop, so the track takes the main looper only on another thread
		Thread creator = new Thread(new Runnable() {
			@Override
			public void run() {
				track = new AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_STEREO,
						AudioFormat.ENCODING_PCM_16BIT, BYTES, AudioTrack.MODE_STREAM);
			}
		});
		creator.start();
		creator.join();
	}

	@Override
	protected void tearDown() {
		track.release();
	}

	private void fillAndPlay() throws Exception {
		final int[] left = {BYTES};
		Wait.until("room for the data", new Wait() {
			@Override
			boolean done() {
				left[0] -= track.write(new byte[left[0]], 0, left[0]);
				return left[0] == 0;
			}
		});
		track.play();
	}

	private void restart(final Listener listener) throws Exception {
		final int before = listener.calls.get();
		Wait.until("restart of the output", new Wait() {
			@Override
			boolean done() throws Exception {
				track.play();
				// the output stops about 3 seconds after the pause, so a play that comes too early changes nothing
				for (int i = 0; i < 20 && listener.calls.get() == before; i++) {
					track.write(new byte[BYTES], 0, BYTES, AudioTrack.WRITE_NON_BLOCKING);
					Thread.sleep(10);
				}
				if (listener.calls.get() > before)
					return true;
				track.pause();
				Thread.sleep(3500);
				return false;
			}
		});
	}

	private static void assertSpeaker(AudioDeviceInfo device) {
		assertEquals(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, device.getType());
		assertTrue(device.isSink());
	}

	public void testPreferredDeviceCanBeSetAndCleared() {
		assertNull(track.getPreferredDevice());
		AudioManager manager = (AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
		AudioDeviceInfo output = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)[0];
		assertTrue(track.setPreferredDevice(output));
		assertEquals(output.getId(), track.getPreferredDevice().getId());
		assertTrue(track.setPreferredDevice(null));
		assertNull(track.getPreferredDevice());
	}

	public void testReleasedTrackHasNoDevice() {
		assertNotNull(track.getRoutedDevice());
		track.release();
		assertNull(track.getRoutedDevice());
		assertFalse(track.setPreferredDevice(null));
	}

	public void testListenersAreCalledAtEachStartOfTheOutput() throws Exception {
		Listener withHandler = new Listener();
		Listener withoutHandler = new Listener();
		track.addOnRoutingChangedListener(withHandler, main);
		track.addOnRoutingChangedListener(withHandler, main);
		track.addOnRoutingChangedListener(withoutHandler, null);
		track.addOnRoutingChangedListener((AudioRouting.OnRoutingChangedListener) null, main);
		assertEquals(0, withHandler.calls.get());
		fillAndPlay();
		withHandler.expect(1);
		withoutHandler.expect(1);
		assertSpeaker(track.getRoutedDevice());
		track.play();
		track.pause();
		assertSpeaker(track.getRoutedDevice());
		track.removeOnRoutingChangedListener(withoutHandler);
		restart(withHandler);
		withHandler.expect(2);
		assertEquals(1, withoutHandler.calls.get());
	}
}
