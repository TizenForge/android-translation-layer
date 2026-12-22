package test.junit;

import android.media.AudioAttributes;
import android.media.AudioManager;
import android.test.AndroidTestCase;

public class AudioAttributesTest extends AndroidTestCase {
	private static AudioAttributes.Builder builder() {
		return new AudioAttributes.Builder();
	}

	private static void assertAttributes(int usage, int contentType, AudioAttributes attributes) {
		assertEquals(usage, attributes.getUsage());
		assertEquals(contentType, attributes.getContentType());
	}

	public void testDefaultsAreUnknown() {
		AudioAttributes attributes = builder().build();
		assertAttributes(AudioAttributes.USAGE_UNKNOWN, AudioAttributes.CONTENT_TYPE_UNKNOWN, attributes);
		assertEquals(0, attributes.getFlags());
		assertTrue(attributes.areHapticChannelsMuted());
		assertEquals(AudioAttributes.ALLOW_CAPTURE_BY_ALL, attributes.getAllowedCapturePolicy());
	}

	public void testFlagsKeepOnlyThePublicBits() {
		assertEquals(AudioAttributes.FLAG_HW_AV_SYNC, builder().setFlags(AudioAttributes.FLAG_HW_AV_SYNC).build().getFlags());
		assertEquals(273, builder().setFlags(-1).build().getFlags());
	}

	public void testVolumeStreamFollowsTheUsage() {
		assertEquals(AudioManager.STREAM_MUSIC, builder().setUsage(AudioAttributes.USAGE_MEDIA).build().getVolumeControlStream());
		assertEquals(AudioManager.STREAM_ALARM, builder().setUsage(AudioAttributes.USAGE_ALARM).build().getVolumeControlStream());
		assertEquals(AudioManager.STREAM_NOTIFICATION, builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT).build().getVolumeControlStream());
	}

	public void testLegacyStreamSetsUsageAndContentType() {
		assertAttributes(AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_MUSIC,
				builder().setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).setLegacyStreamType(AudioManager.STREAM_MUSIC).build());
		assertAttributes(AudioAttributes.USAGE_ALARM, AudioAttributes.CONTENT_TYPE_SONIFICATION,
				builder().setLegacyStreamType(AudioManager.STREAM_ALARM).build());
	}

	public void testUnknownLegacyStreamClearsTheAttributes() {
		assertAttributes(AudioAttributes.USAGE_UNKNOWN, AudioAttributes.CONTENT_TYPE_UNKNOWN,
				builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).setLegacyStreamType(99).build());
	}

	public void testCopyIsEqual() {
		AudioAttributes attributes = builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
				.setFlags(AudioAttributes.FLAG_HW_AV_SYNC).build();
		AudioAttributes copy = new AudioAttributes.Builder(attributes).build();
		assertAttributes(AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_MOVIE, copy);
		assertEquals(AudioAttributes.FLAG_HW_AV_SYNC, copy.getFlags());
		assertEquals(attributes, copy);
	}

	public void testInvalidValuesAreRefused() {
		try {
			builder().setUsage(9999);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		try {
			builder().setContentType(9999);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testHapticChannelsArePartOfTheValue() {
		AudioAttributes muted = builder().setHapticChannelsMuted(true).build();
		AudioAttributes open = builder().setHapticChannelsMuted(false).build();
		assertEquals(builder().build(), muted);
		assertFalse(open.areHapticChannelsMuted());
		assertFalse(open.equals(muted));
		AudioAttributes copy = new AudioAttributes.Builder(open).build();
		assertFalse(copy.areHapticChannelsMuted());
		assertEquals(open, copy);
		assertEquals(muted, new AudioAttributes.Builder(open).setHapticChannelsMuted(true).build());
	}

	public void testCapturePolicyIsPartOfTheValue() {
		AudioAttributes system = builder().setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_SYSTEM).build();
		AudioAttributes none = builder().setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE).build();
		assertEquals(AudioAttributes.ALLOW_CAPTURE_BY_SYSTEM, system.getAllowedCapturePolicy());
		assertEquals(AudioAttributes.ALLOW_CAPTURE_BY_NONE, none.getAllowedCapturePolicy());
		assertFalse(none.equals(system));
		assertEquals(none, new AudioAttributes.Builder(none).build());
		for (int policy = AudioAttributes.ALLOW_CAPTURE_BY_ALL; policy <= AudioAttributes.ALLOW_CAPTURE_BY_NONE; policy++)
			assertEquals(policy, new AudioAttributes.Builder(none).setAllowedCapturePolicy(policy).build().getAllowedCapturePolicy());
	}

	public void testCapturePolicyIsNotVisibleInTheFlags() {
		AudioAttributes none = builder().setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE).build();
		assertEquals(0, none.getFlags());
		assertEquals(AudioAttributes.FLAG_HW_AV_SYNC,
				new AudioAttributes.Builder(none).setFlags(AudioAttributes.FLAG_HW_AV_SYNC).build().getFlags());
	}

	public void testUnknownCapturePolicyIsRefused() {
		for (int policy : new int[] {0, 4}) {
			try {
				builder().setAllowedCapturePolicy(policy);
				fail();
			} catch (IllegalArgumentException expected) {
			}
		}
	}
}
