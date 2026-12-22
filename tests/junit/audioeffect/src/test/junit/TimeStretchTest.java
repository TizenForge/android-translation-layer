package test.junit;

import android.media.AudioTrack;
import java.lang.reflect.Method;
import junit.framework.TestCase;

// Only ATL lets a test read the stretched samples. On Android these tests do nothing.
public class TimeStretchTest extends TestCase {
	private static final int RATE = 48000;
	private static final int FREQUENCY = 200;

	private Method stretch;

	@Override
	protected void setUp() throws Exception {
		try {
			stretch = AudioTrack.class.getDeclaredMethod("native_stretch", short[].class, int.class, int.class, float.class, float.class);
			stretch.setAccessible(true);
		} catch (NoSuchMethodException android) {
		}
	}

	private void check(float speed, float pitch, int frequency) throws Exception {
		if (stretch == null)
			return;
		short[] tone = new short[RATE * 2 * 2];
		for (int i = 0; i < tone.length; i++)
			tone[i] = (short)(10000 * Math.sin(2 * Math.PI * FREQUENCY * (i / 2) / RATE));
		short[] out = (short[])stretch.invoke(null, tone, RATE, 2, speed, pitch);
		int frames = out.length / 2;
		assertEquals(RATE * 2 / speed, frames, RATE * 0.1 / Math.min(speed, 1));
		int crossings = 0;
		for (int i = 1; i < frames; i++)
			if (out[i * 2 - 2] < 0 && out[i * 2] >= 0)
				crossings++;
		assertEquals(frequency, crossings * (double)RATE / frames, frequency * 0.06);
	}

	public void testNormalSpeedKeepsTheSamples() throws Exception {
		if (stretch == null)
			return;
		short[] samples = {1, 2, 3, 4, 5, 6};
		short[] out = (short[])stretch.invoke(null, samples, RATE, 2, 1f, 1f);
		assertTrue(java.util.Arrays.equals(samples, out));
	}

	public void testSpeedKeepsTheTone() throws Exception {
		check(2f, 1f, FREQUENCY);
		check(1.25f, 1f, FREQUENCY);
		check(0.5f, 1f, FREQUENCY);
	}

	public void testPitchKeepsTheLength() throws Exception {
		check(1f, 2f, FREQUENCY * 2);
		check(1f, 0.5f, FREQUENCY / 2);
	}

	public void testSpeedAndPitchActAsASampleRate() throws Exception {
		check(1.5f, 1.5f, FREQUENCY * 3 / 2);
	}

	public void testSpeedOutsideTheRangeIsSilent() throws Exception {
		if (stretch == null)
			return;
		short[] tone = new short[RATE * 2];
		java.util.Arrays.fill(tone, (short)1000);
		for (short sample : (short[])stretch.invoke(null, tone, RATE, 2, 10f, 1f))
			assertEquals(0, sample);
	}
}
