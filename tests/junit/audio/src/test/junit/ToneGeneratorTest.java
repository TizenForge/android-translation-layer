package test.junit;

import android.content.ContentResolver;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.Settings;
import android.test.AndroidTestCase;

public class ToneGeneratorTest extends AndroidTestCase {
	public void testToneStartsAgainAndStops() {
		ToneGenerator tones = new ToneGenerator(AudioManager.STREAM_MUSIC, 10);
		assertTrue(tones.getAudioSessionId() != 0);
		assertTrue(tones.startTone(ToneGenerator.TONE_DTMF_1));
		assertTrue(tones.startTone(ToneGenerator.TONE_PROP_BEEP));
		tones.stopTone();
		tones.stopTone();
		assertTrue(tones.startTone(ToneGenerator.TONE_DTMF_5, 50));
		SystemClock.sleep(300);
		assertTrue(tones.startTone(ToneGenerator.TONE_SUP_BUSY, 50));
		tones.release();
		try {
			tones.startTone(ToneGenerator.TONE_DTMF_1);
			fail();
		} catch (RuntimeException expected) {
		}
	}

	public void testUnknownToneDoesNotStart() {
		ToneGenerator tones = new ToneGenerator(AudioManager.STREAM_MUSIC, 10);
		assertFalse(tones.startTone(10000));
		tones.release();
	}

	public void testRingtonePlaysAResource() {
		Uri uri = Uri.parse(ContentResolver.SCHEME_ANDROID_RESOURCE + "://" + getContext().getPackageName() + "/raw/long");
		Ringtone ringtone = RingtoneManager.getRingtone(getContext(), uri);
		ringtone.play();
		assertTrue(ringtone.isPlaying());
		ringtone.stop();
		assertFalse(ringtone.isPlaying());
	}

	public void testDefaultSounds() {
		assertEquals(Settings.System.DEFAULT_RINGTONE_URI, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE));
		assertEquals(Settings.System.DEFAULT_ALARM_ALERT_URI, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM));
		assertEquals(RingtoneManager.TYPE_NOTIFICATION, RingtoneManager.getDefaultType(Settings.System.DEFAULT_NOTIFICATION_URI));
		assertTrue(RingtoneManager.isDefault(Settings.System.DEFAULT_RINGTONE_URI));
		assertFalse(RingtoneManager.isDefault(Uri.parse("content://media/1")));
	}
}
