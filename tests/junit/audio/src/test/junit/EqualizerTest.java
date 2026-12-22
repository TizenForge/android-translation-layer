package test.junit;

import android.content.Context;
import android.media.AudioManager;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.Equalizer;
import android.test.AndroidTestCase;

public class EqualizerTest extends AndroidTestCase {
	private static boolean isListed() {
		for (AudioEffect.Descriptor descriptor : AudioEffect.queryEffects()) {
			if (AudioEffect.EFFECT_TYPE_EQUALIZER.equals(descriptor.type))
				return true;
		}
		return false;
	}

	private boolean canBeCreated() {
		int session = ((AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE)).generateAudioSessionId();
		Equalizer equalizer;
		try {
			equalizer = new Equalizer(0, session);
		} catch (RuntimeException e) {
			return false;
		}
		equalizer.setBandLevel((short) 0, (short) 0);
		assertEquals(AudioEffect.SUCCESS, equalizer.setEnabled(true));
		equalizer.release();
		return true;
	}

	public void testEqualizerIsCreatedExactlyWhenItIsListed() {
		assertEquals(isListed(), canBeCreated());
	}
}
