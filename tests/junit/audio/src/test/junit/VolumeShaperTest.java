package test.junit;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.VolumeShaper;
import android.test.AndroidTestCase;

public class VolumeShaperTest extends AndroidTestCase {
	private static final int RATE = 48000;

	private AudioTrack track;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		track = new AudioTrack.Builder()
				.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
				.setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
				.setBufferSizeInBytes(RATE * 4)
				.setTransferMode(AudioTrack.MODE_STATIC)
				.build();
		track.write(new byte[RATE * 4], 0, RATE * 4);
		track.setLoopPoints(0, RATE, -1);
	}

	@Override
	protected void tearDown() throws Exception {
		track.release();
		super.tearDown();
	}

	private static VolumeShaper.Configuration ramp(int type, float[] times, float[] volumes, long ms) {
		return new VolumeShaper.Configuration.Builder().setInterpolatorType(type).setCurve(times, volumes).setDuration(ms).build();
	}

	private static VolumeShaper.Configuration linear(float from, float to, long ms) {
		return ramp(VolumeShaper.Configuration.INTERPOLATOR_TYPE_LINEAR, new float[] {0, 1}, new float[] {from, to}, ms);
	}

	private static void waitForVolume(final VolumeShaper shaper, final float volume) throws Exception {
		Wait.until("volume " + volume, new Wait() {
			@Override
			boolean done() {
				return Math.abs(shaper.getVolume() - volume) < 0.001f;
			}
		});
	}

	public void testShaperWaitsForItsOperation() throws Exception {
		VolumeShaper shaper = track.createVolumeShaper(linear(0.25f, 1, 200));
		assertEquals(0.25f, shaper.getVolume(), 0.001f);
		track.play();
		Thread.sleep(400);
		assertEquals(0.25f, shaper.getVolume(), 0.001f);
		shaper.apply(VolumeShaper.Operation.PLAY);
		waitForVolume(shaper, 1);
		shaper.apply(VolumeShaper.Operation.REVERSE);
		waitForVolume(shaper, 0.25f);
		shaper.close();
	}

	public void testShaperStartsWhenTheTrackPlays() throws Exception {
		VolumeShaper shaper = track.createVolumeShaper(linear(1, 0.5f, 100));
		shaper.apply(VolumeShaper.Operation.PLAY);
		Thread.sleep(300);
		assertEquals(1, shaper.getVolume(), 0.001f);
		track.play();
		waitForVolume(shaper, 0.5f);
	}

	public void testStepCurveKeepsTheLowPoint() throws Exception {
		VolumeShaper shaper = track.createVolumeShaper(ramp(VolumeShaper.Configuration.INTERPOLATOR_TYPE_STEP, new float[] {0, 0.5f, 1}, new float[] {0.1f, 0.6f, 0.9f}, 100));
		assertEquals(0.1f, shaper.getVolume(), 0.001f);
		shaper.apply(VolumeShaper.Operation.PLAY);
		track.play();
		waitForVolume(shaper, 0.9f);
	}

	public void testReplaceJoinsTheVolume() throws Exception {
		VolumeShaper shaper = track.createVolumeShaper(linear(1, 0.4f, 100));
		shaper.apply(VolumeShaper.Operation.PLAY);
		track.play();
		waitForVolume(shaper, 0.4f);
		shaper.replace(linear(1, 0, 60000), VolumeShaper.Operation.PLAY, true);
		float joined = shaper.getVolume();
		assertTrue("joined " + joined, joined > 0.35f && joined < 0.42f);
		shaper.replace(linear(0.8f, 0.8f, 100), VolumeShaper.Operation.PLAY, false);
		assertEquals(0.8f, shaper.getVolume(), 0.001f);
	}

	public void testClosedShaperIsRefused() {
		VolumeShaper shaper = track.createVolumeShaper(VolumeShaper.Configuration.LINEAR_RAMP);
		shaper.close();
		try {
			shaper.apply(VolumeShaper.Operation.PLAY);
			fail();
		} catch (IllegalStateException expected) {
		}
		try {
			shaper.getVolume();
			fail();
		} catch (IllegalStateException expected) {
		}
	}

	public void testReleasedTrackIsRefused() {
		VolumeShaper shaper = track.createVolumeShaper(VolumeShaper.Configuration.LINEAR_RAMP);
		track.release();
		try {
			shaper.getVolume();
			fail();
		} catch (IllegalStateException expected) {
		}
		try {
			track.createVolumeShaper(VolumeShaper.Configuration.LINEAR_RAMP);
			fail();
		} catch (IllegalStateException expected) {
		}
	}

	public void testTrackHasALimitOfShapers() {
		VolumeShaper[] shapers = new VolumeShaper[16];
		for (int i = 0; i < shapers.length; i++)
			shapers[i] = track.createVolumeShaper(VolumeShaper.Configuration.SINE_RAMP);
		try {
			track.createVolumeShaper(VolumeShaper.Configuration.SINE_RAMP);
			fail();
		} catch (IllegalStateException expected) {
		}
		shapers[3].close();
		track.createVolumeShaper(VolumeShaper.Configuration.SCURVE_RAMP).close();
	}
}
