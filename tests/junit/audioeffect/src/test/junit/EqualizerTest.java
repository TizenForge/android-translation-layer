package test.junit;

import android.content.Context;
import android.media.AudioManager;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.Equalizer;
import android.test.InstrumentationTestCase;
import java.util.Arrays;

public class EqualizerTest extends InstrumentationTestCase {
	private static final int[] CENTERS = {60000, 230000, 910000, 3600000, 14000000};
	private static final String[] RANGES = {"[30000, 120000]", "[120001, 460000]", "[460001, 1800000]", "[1800001, 7000000]", "[7000001, 20000000]"};
	private static final int[][] BAND_OF_FREQUENCY = {
		{-1, 0}, {0, -22}, {1000, -22}, {30000, 0}, {60000, 0}, {120000, 0}, {120001, 0}, {460000, 1},
		{1000000, 2}, {1800000, 2}, {7000000, 3}, {20000000, 4}, {25000000, 0},
	};
	private static final String[][] PRESETS = {
		{"Normal", "[300, 0, 0, 0, 300]"}, {"Classical", "[500, 300, -200, 400, 400]"}, {"Dance", "[600, 0, 200, 400, 100]"},
		{"Flat", "[0, 0, 0, 0, 0]"}, {"Folk", "[300, 0, 0, 200, -100]"}, {"Heavy Metal", "[400, 100, 900, 300, 0]"},
		{"Hip Hop", "[500, 300, 0, 100, 300]"}, {"Jazz", "[400, 200, -200, 200, 500]"}, {"Pop", "[-100, 200, 500, 100, -200]"},
		{"Rock", "[500, 300, -100, 300, 500]"},
	};

	private Equalizer equalizer;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		equalizer = new Equalizer(0, newSession());
	}

	@Override
	protected void tearDown() throws Exception {
		equalizer.release();
		super.tearDown();
	}

	private int newSession() {
		return ((AudioManager)getInstrumentation().getTargetContext().getSystemService(Context.AUDIO_SERVICE)).generateAudioSessionId();
	}

	private String levels() {
		short[] levels = new short[equalizer.getNumberOfBands()];
		for (short band = 0; band < levels.length; band++)
			levels[band] = equalizer.getBandLevel(band);
		return Arrays.toString(levels);
	}

	public void testDescriptor() {
		AudioEffect.Descriptor descriptor = equalizer.getDescriptor();
		assertEquals(AudioEffect.EFFECT_TYPE_EQUALIZER, descriptor.type);
		assertEquals("ce772f20-847d-11df-bb17-0002a5d5c51b", descriptor.uuid.toString());
		assertEquals("Insert", descriptor.connectMode);
		assertEquals("Equalizer", descriptor.name);
		assertEquals("NXP Software Ltd.", descriptor.implementor);
	}

	public void testBands() {
		assertEquals(CENTERS.length, equalizer.getNumberOfBands());
		assertEquals("[-1500, 1500]", Arrays.toString(equalizer.getBandLevelRange()));
		for (short band = 0; band < CENTERS.length; band++) {
			assertEquals(CENTERS[band], equalizer.getCenterFreq(band));
			assertEquals(RANGES[band], Arrays.toString(equalizer.getBandFreqRange(band)));
		}
		for (int[] row : BAND_OF_FREQUENCY)
			assertEquals("band of " + row[0], row[1], equalizer.getBand(row[0]));
	}

	public void testUnknownBandIsRefused() {
		try {
			equalizer.getCenterFreq((short)5);
			fail();
		} catch (RuntimeException expected) {
		}
		try {
			equalizer.getBandLevel((short)-1);
			fail();
		} catch (RuntimeException expected) {
		}
		for (short band : new short[] {-1, 5}) {
			try {
				equalizer.setBandLevel(band, (short)0);
				fail("band " + band);
			} catch (IllegalArgumentException expected) {
			}
		}
	}

	public void testPresets() {
		assertEquals(0, equalizer.getCurrentPreset());
		assertEquals(PRESETS[0][1], levels());
		assertEquals(PRESETS.length, equalizer.getNumberOfPresets());
		for (short preset = 0; preset < PRESETS.length; preset++) {
			assertEquals(PRESETS[preset][0], equalizer.getPresetName(preset));
			equalizer.usePreset(preset);
			assertEquals(PRESETS[preset][0], PRESETS[preset][1], levels());
			assertEquals(preset, equalizer.getCurrentPreset());
		}
	}

	public void testUnknownPresetIsRefused() {
		equalizer.usePreset((short)9);
		for (short preset : new short[] {-1, 99}) {
			assertEquals("", equalizer.getPresetName(preset));
			try {
				equalizer.usePreset(preset);
				fail("preset " + preset);
			} catch (IllegalArgumentException expected) {
			}
			assertEquals(9, equalizer.getCurrentPreset());
		}
	}

	// The engine keeps whole decibels: 10 gives 0, 777 gives 800, and -32768 overflows.
	public void testLevelIsRounded() {
		int[][] rows = {{1500, 1500}, {-1500, -1500}, {1501, 1500}, {-1501, -1500}, {3000, 3000}, {-32768, 32736}, {777, 800}, {10, 0}};
		for (int[] row : rows) {
			equalizer.setBandLevel((short)1, (short)row[0]);
			assertEquals("level " + row[0], row[1], equalizer.getBandLevel((short)1));
		}
		assertEquals(-1, equalizer.getCurrentPreset());
	}

	public void testEnabledChanges() {
		assertFalse(equalizer.getEnabled());
		assertEquals(AudioEffect.SUCCESS, equalizer.setEnabled(true));
		assertEquals(AudioEffect.SUCCESS, equalizer.setEnabled(true));
		assertTrue(equalizer.getEnabled());
		assertEquals(AudioEffect.SUCCESS, equalizer.setEnabled(false));
		assertFalse(equalizer.getEnabled());
	}

	public void testProperties() {
		String custom = "Equalizer;curPreset=-1;numBands=5;band1Level=100;band2Level=-200;band3Level=300;band4Level=-400;band5Level=500";
		Equalizer.Settings settings = new Equalizer.Settings(custom);
		equalizer.setProperties(settings);
		assertEquals(custom, equalizer.getProperties().toString());
		settings.curPreset = 3;
		equalizer.setProperties(settings);
		assertEquals("Equalizer;curPreset=3;numBands=5;band1Level=0;band2Level=0;band3Level=0;band4Level=0;band5Level=0",
			equalizer.getProperties().toString());
		settings.numBands = 4;
		settings.bandLevels = new short[4];
		try {
			equalizer.setProperties(settings);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}
}
