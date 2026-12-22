package test.junit;

import android.content.Context;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import android.test.InstrumentationTestCase;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class AudioDeviceTest extends InstrumentationTestCase {
	private AudioManager manager;

	@Override
	protected void setUp() {
		manager = (AudioManager) getInstrumentation().getTargetContext().getSystemService(Context.AUDIO_SERVICE);
	}

	private AudioDeviceInfo[] outputs() {
		return manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
	}

	private AudioDeviceInfo mainOutput() {
		for (AudioDeviceInfo device : outputs())
			if (device.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER || device.getType() == AudioDeviceInfo.TYPE_HDMI)
				return device;
		fail("no speaker and no HDMI output");
		return null;
	}

	public void testOutputPropertiesMatchTheOutputRate() {
		int rate = AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC);
		assertTrue(rate >= 8000 && rate <= 192000);
		assertEquals(rate, AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_ALARM));
		String property = manager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE);
		// A computer without an output has no property, and AudioTrack then gives its default rate.
		assertEquals(rate, property == null ? 44100 : Integer.parseInt(property));
		assertTrue(Integer.parseInt(manager.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)) > 0);
		assertNull(manager.getProperty("atl.unknown"));
	}

	public void testOutputsAreSinks() {
		for (AudioDeviceInfo device : outputs()) {
			assertTrue(device.isSink());
			assertFalse(device.isSource());
		}
	}

	public void testInputsAreSourcesAndIdsAreUnique() {
		java.util.HashSet<Integer> ids = new java.util.HashSet<Integer>();
		for (AudioDeviceInfo device : manager.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
			assertTrue(device.isSource());
			assertFalse(device.isSink());
		}
		for (AudioDeviceInfo device : manager.getDevices(AudioManager.GET_DEVICES_ALL))
			assertTrue("id " + device.getId(), ids.add(device.getId()));
		boolean headset = false;
		for (AudioDeviceInfo device : outputs())
			headset |= device.getType() == AudioDeviceInfo.TYPE_WIRED_HEADPHONES;
		assertEquals(headset, manager.isWiredHeadsetOn());
	}

	public void testDeviceListFollowsTheFlags() {
		assertEquals(0, manager.getDevices(0).length);
		assertTrue(manager.getDevices(AudioManager.GET_DEVICES_ALL).length >= outputs().length);
	}

	public void testMainOutputIsDescribed() {
		AudioDeviceInfo device = mainOutput();
		assertTrue(device.getId() > 0);
		assertNotNull(device.getProductName());
		assertNotNull(device.getAddress());
		assertNotNull(device.getSampleRates());
		assertNotNull(device.getChannelCounts());
		assertNotNull(device.getChannelMasks());
		assertNotNull(device.getAudioProfiles());
		assertNotNull(device.getAudioDescriptors());
		assertEquals(0, device.getChannelIndexMasks().length);
		assertEquals(0, device.getEncapsulationModes().length);
		assertEquals(0, device.getEncapsulationMetadataTypes().length);
		assertEquals(device, mainOutput());
	}

	public void testMainOutputTakesOnlyPcm() {
		List<Integer> pcm = Arrays.asList(AudioFormat.ENCODING_PCM_8BIT, AudioFormat.ENCODING_PCM_16BIT, AudioFormat.ENCODING_PCM_FLOAT,
				AudioFormat.ENCODING_PCM_24BIT_PACKED, AudioFormat.ENCODING_PCM_32BIT);
		for (int encoding : mainOutput().getEncodings())
			assertTrue("encoding " + encoding, pcm.contains(encoding));
	}

	public void testCallbackGetsAllDevicesOnceAfterTheRegistration() throws Exception {
		final List<Integer> calls = Collections.synchronizedList(new ArrayList<Integer>());
		final AudioDeviceCallback callback = new AudioDeviceCallback() {
			@Override
			public void onAudioDevicesAdded(AudioDeviceInfo[] added) {
				calls.add(added.length);
			}
		};
		final Handler main = new Handler(Looper.getMainLooper());
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				manager.registerAudioDeviceCallback(callback, null);
				manager.registerAudioDeviceCallback(callback, main);
				assertEquals(0, calls.size());
			}
		});
		Wait.until("the device callback", new Wait() {
			@Override
			boolean done() {
				return !calls.isEmpty();
			}
		});
		getInstrumentation().waitForIdleSync();
		assertEquals(Collections.singletonList(manager.getDevices(AudioManager.GET_DEVICES_ALL).length), calls);
		manager.unregisterAudioDeviceCallback(callback);
		manager.unregisterAudioDeviceCallback(callback);
		manager.unregisterAudioDeviceCallback(null);
	}

	public void testUnknownParameterIsEmpty() {
		assertEquals("", manager.getParameters("conf_no_such_key"));
	}
}
