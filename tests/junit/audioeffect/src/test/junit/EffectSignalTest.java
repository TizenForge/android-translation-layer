package test.junit;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.audiofx.DynamicsProcessing;
import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import android.test.InstrumentationTestCase;
import java.lang.reflect.Method;

// Only ATL lets a test read the processed samples. On Android these tests do nothing.
public class EffectSignalTest extends InstrumentationTestCase {
	private static final int FRAMES = 44100;
	private static final int CHUNK = 4410;

	private Method process;
	private int session;
	private AudioTrack track;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		try {
			process = AudioTrack.class.getDeclaredMethod("native_apply_effects", short[].class, int.class);
			process.setAccessible(true);
		} catch (NoSuchMethodException android) {
			return;
		}
		session = newSession();
		track = track(session);
	}

	@Override
	protected void tearDown() throws Exception {
		if (track != null)
			track.release();
		super.tearDown();
	}

	private int newSession() {
		return ((AudioManager)getInstrumentation().getTargetContext().getSystemService(Context.AUDIO_SERVICE)).generateAudioSessionId();
	}

	private static AudioTrack track(int session) {
		return new AudioTrack(AudioManager.STREAM_MUSIC, 44100, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT,
			44100, AudioTrack.MODE_STREAM, session);
	}

	private short[] play(AudioTrack track, double frequency, int amplitude, boolean processed) throws Exception {
		short[] samples = new short[FRAMES * 2];
		for (int start = 0; start < FRAMES; start += CHUNK) {
			short[] chunk = new short[CHUNK * 2];
			for (int i = 0; i < chunk.length; i++)
				chunk[i] = (short)Math.round(amplitude * Math.sin(2 * Math.PI * frequency * (start + i / 2) / 44100));
			if (processed)
				process.invoke(track, chunk, CHUNK);
			System.arraycopy(chunk, 0, samples, start * 2, chunk.length);
		}
		return samples;
	}

	private static double power(short[] samples) {
		double sum = 0;
		for (int i = samples.length / 2; i < samples.length; i++)
			sum += (double)samples[i] * samples[i];
		return sum;
	}

	private void assertGain(double expected, AudioTrack track, double frequency, int amplitude) throws Exception {
		double before = power(play(track, frequency, amplitude, false));
		double after = power(play(track, frequency, amplitude, true));
		assertEquals(expected, 10 * Math.log10(after / before), 0.1);
	}

	public void testEqualizer() throws Exception {
		if (process == null)
			return;
		Equalizer equalizer = new Equalizer(0, session);
		equalizer.setBandLevel((short)2, (short)1200);
		assertGain(0, track, 910, 2000);
		equalizer.setEnabled(true);
		assertGain(12, track, 910, 2000);
		assertGain(3, track, 14000, 2000);
		AudioTrack other = track(newSession());
		assertGain(0, other, 910, 2000);
		other.release();
		equalizer.setBandLevel((short)2, (short)-1200);
		assertGain(-12, track, 910, 2000);
		equalizer.usePreset((short)0);
		assertGain(3, track, 60, 2000);
		equalizer.release();
		assertGain(0, track, 910, 2000);
	}

	public void testDynamicsProcessing() throws Exception {
		if (process == null)
			return;
		DynamicsProcessing effect = new DynamicsProcessing(0, session, null);
		effect.setLimiterAllChannelsTo(new DynamicsProcessing.Limiter(true, true, 1, 30f, 300f, 10f, -24f, 3f));
		effect.setEnabled(true);
		assertGain(-12.1, track, 1000, 16384);
		assertGain(2.7, track, 1000, 500);
		effect.setLimiterAllChannelsTo(new DynamicsProcessing.Limiter(true, false, 1, 30f, 300f, 10f, -24f, 3f));
		assertGain(0, track, 1000, 2000);
		float cutoff = effect.getPreEqBandByChannelIndex(0, 2).getCutoffFrequency();
		effect.setPreEqBandAllChannelsTo(2, new DynamicsProcessing.EqBand(true, cutoff, 6f));
		assertGain(5.3, track, 1000, 2000);
		effect.setInputGainAllChannelsTo(-6f);
		assertGain(-0.7, track, 1000, 2000);
		effect.release();
	}

	public void testLoudnessEnhancerDoesNotClip() throws Exception {
		if (process == null)
			return;
		LoudnessEnhancer enhancer = new LoudnessEnhancer(session);
		enhancer.setTargetGain(600);
		enhancer.setEnabled(true);
		assertGain(6, track, 1000, 2000);
		short[] loud = play(track, 1000, 16000, true);
		for (int i = loud.length / 2; i < loud.length; i++)
			assertTrue("sample " + i, Math.abs(loud[i]) < Short.MAX_VALUE);
		enhancer.release();
	}
}
