package test.junit;

import android.content.Context;
import android.media.AudioManager;
import android.test.InstrumentationTestCase;

public class AudioVolumeTest extends InstrumentationTestCase {
	private AudioManager manager;
	private int before;

	@Override
	protected void setUp() {
		manager = (AudioManager) getInstrumentation().getTargetContext().getSystemService(Context.AUDIO_SERVICE);
		before = music();
	}

	@Override
	protected void tearDown() {
		setMusic(before);
	}

	private int music() {
		return manager.getStreamVolume(AudioManager.STREAM_MUSIC);
	}

	private void setMusic(int volume) {
		manager.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0);
	}

	public void testMusicVolumeKeepsTheValue() {
		int max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
		for (int volume : new int[] {1, max / 2, max}) {
			setMusic(volume);
			assertEquals(volume, music());
		}
	}

	public void testMusicVolumeStaysInItsRange() {
		int max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
		setMusic(max + 5);
		assertEquals(max, music());
		setMusic(-3);
		assertEquals(0, music());
	}

	public void testAllStreamsShareTheMusicVolumeOnATv() {
		setMusic(1);
		assertEquals(1, manager.getStreamVolume(AudioManager.STREAM_ALARM));
		assertEquals(1, manager.getStreamVolume(AudioManager.STREAM_NOTIFICATION));
		manager.setStreamVolume(AudioManager.STREAM_ALARM, 2, 0);
		assertTrue(music() != 1);
	}
}
