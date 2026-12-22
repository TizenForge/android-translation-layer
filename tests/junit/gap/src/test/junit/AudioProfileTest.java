package test.junit;

import android.content.Context;
import android.media.AudioDescriptor;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioProfile;
import android.test.InstrumentationTestCase;
import java.util.List;

public class AudioProfileTest extends InstrumentationTestCase {
	private AudioDeviceInfo[] outputs() {
		AudioManager manager = (AudioManager)getInstrumentation().getTargetContext().getSystemService(Context.AUDIO_SERVICE);
		return manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
	}

	private static boolean contains(int[] values, int value) {
		for (int v : values)
			if (v == value)
				return true;
		return false;
	}

	public void testConstants() {
		assertEquals(0, AudioProfile.AUDIO_ENCAPSULATION_TYPE_NONE);
		assertEquals(1, AudioProfile.AUDIO_ENCAPSULATION_TYPE_IEC61937);
		assertEquals(0, AudioDescriptor.STANDARD_NONE);
		assertEquals(1, AudioDescriptor.STANDARD_EDID);
	}

	public void testProfilesCoverEncodings() {
		AudioDeviceInfo[] devices = outputs();
		assertTrue(devices.length > 0);
		for (AudioDeviceInfo device : devices) {
			List<AudioProfile> profiles = device.getAudioProfiles();
			assertNotNull(profiles);
			for (int encoding : device.getEncodings()) {
				boolean found = false;
				for (AudioProfile profile : profiles)
					found |= profile.getFormat() == encoding;
				assertTrue("encoding " + encoding, found);
			}
		}
	}

	public void testProfileValues() {
		for (AudioDeviceInfo device : outputs()) {
			for (AudioProfile profile : device.getAudioProfiles()) {
				int type = profile.getEncapsulationType();
				assertTrue(type == AudioProfile.AUDIO_ENCAPSULATION_TYPE_NONE || type == AudioProfile.AUDIO_ENCAPSULATION_TYPE_IEC61937);
				assertNotNull(profile.getChannelMasks());
				assertNotNull(profile.getChannelIndexMasks());
				assertNotNull(profile.getSampleRates());
			}
		}
	}

	public void testDescriptors() {
		for (AudioDeviceInfo device : outputs()) {
			List<AudioDescriptor> descriptors = device.getAudioDescriptors();
			assertNotNull(descriptors);
			for (AudioDescriptor descriptor : descriptors) {
				int standard = descriptor.getStandard();
				assertTrue(standard == AudioDescriptor.STANDARD_NONE || standard == AudioDescriptor.STANDARD_EDID);
				assertNotNull(descriptor.getDescriptor());
			}
		}
	}
}
