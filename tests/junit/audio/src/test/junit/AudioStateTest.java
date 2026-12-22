package test.junit;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.MediaRecorder;
import android.test.InstrumentationTestCase;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;

public class AudioStateTest extends InstrumentationTestCase {
	private AudioManager manager;

	@Override
	protected void setUp() {
		manager = (AudioManager) getInstrumentation().getTargetContext().getSystemService(Context.AUDIO_SERVICE);
	}

	@Override
	protected void tearDown() {
		manager.setMode(AudioManager.MODE_NORMAL);
		manager.setMicrophoneMute(false);
		manager.clearCommunicationDevice();
	}

	public void testModeKeepsItsValueAndCallsTheListener() {
		final List<Integer> modes = new ArrayList<>();
		AudioManager.OnModeChangedListener listener = new AudioManager.OnModeChangedListener() {
			@Override
			public void onModeChanged(int mode) {
				modes.add(mode);
			}
		};
		Executor direct = new Executor() {
			@Override
			public void execute(Runnable command) {
				command.run();
			}
		};
		manager.addOnModeChangedListener(direct, listener);
		try {
			manager.addOnModeChangedListener(direct, listener);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		manager.setMode(AudioManager.MODE_IN_COMMUNICATION);
		assertEquals(AudioManager.MODE_IN_COMMUNICATION, manager.getMode());
		manager.setMode(AudioManager.MODE_NORMAL);
		for (int i = 0; i < 100 && modes.size() < 2; i++)
			android.os.SystemClock.sleep(20);
		manager.removeOnModeChangedListener(listener);
		assertEquals(Arrays.asList(AudioManager.MODE_IN_COMMUNICATION, AudioManager.MODE_NORMAL), modes);
	}

	public void testMicrophoneMuteKeepsItsValue() {
		manager.setMicrophoneMute(true);
		assertTrue(manager.isMicrophoneMute());
		manager.setMicrophoneMute(false);
		assertFalse(manager.isMicrophoneMute());
	}

	public void testCommunicationDevice() {
		for (AudioDeviceInfo device : manager.getAvailableCommunicationDevices()) {
			assertTrue(device.isSink());
			assertTrue(manager.setCommunicationDevice(device));
			assertEquals(device.getId(), manager.getCommunicationDevice().getId());
		}
		manager.clearCommunicationDevice();
	}

	public void testStreamVolumeDbRisesToZero() {
		int type = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER;
		int max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
		float last = Float.NEGATIVE_INFINITY;
		for (int i = manager.getStreamMinVolume(AudioManager.STREAM_MUSIC); i <= max; i++) {
			float db = manager.getStreamVolumeDb(AudioManager.STREAM_MUSIC, i, type);
			assertTrue(db >= last);
			last = db;
		}
		assertEquals(0f, last, 0.01f);
	}

	public void testPcmIsNoSurroundFormat() {
		assertFalse(manager.isSurroundFormatEnabled(AudioFormat.ENCODING_PCM_16BIT));
	}

	public void testNoRecordingIsActive() {
		assertTrue(manager.getActiveRecordingConfigurations().isEmpty());
	}

	public void testMediaRecorderChecksItsState() {
		MediaRecorder recorder = new MediaRecorder();
		try {
			recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
			fail();
		} catch (IllegalStateException expected) {
		}
		try {
			recorder.start();
			fail();
		} catch (IllegalStateException expected) {
		}
		recorder.release();
	}
}
