package test.junit;

import android.content.Context;
import android.media.AudioManager;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.DynamicsProcessing;
import android.test.InstrumentationTestCase;

public class DynamicsProcessingTest extends InstrumentationTestCase {
	private static final float[] CUTOFFS = {220.00002f, 542.1809f, 1336.1823f, 3292.9656f, 8115.3765f, 20000.008f};
	private static final String LIMITER = "true true 0 1.0 60.0 10.0 -2.0 0.0";

	private int session;
	private DynamicsProcessing effect;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		session = ((AudioManager)getInstrumentation().getTargetContext().getSystemService(Context.AUDIO_SERVICE)).generateAudioSessionId();
		effect = new DynamicsProcessing(0, session, null);
	}

	@Override
	protected void tearDown() throws Exception {
		effect.release();
		super.tearDown();
	}

	private static String text(DynamicsProcessing.EqBand band) {
		return band.isEnabled() + " " + band.getCutoffFrequency() + " " + band.getGain();
	}

	private static String text(DynamicsProcessing.MbcBand band) {
		return band.isEnabled() + " " + band.getCutoffFrequency() + " " + band.getAttackTime() + " " + band.getReleaseTime() + " "
			+ band.getRatio() + " " + band.getThreshold() + " " + band.getKneeWidth() + " " + band.getNoiseGateThreshold() + " "
			+ band.getExpanderRatio() + " " + band.getPreGain() + " " + band.getPostGain();
	}

	private static String text(DynamicsProcessing.Limiter limiter) {
		return limiter.isInUse() + " " + limiter.isEnabled() + " " + limiter.getLinkGroup() + " " + limiter.getAttackTime() + " "
			+ limiter.getReleaseTime() + " " + limiter.getRatio() + " " + limiter.getThreshold() + " " + limiter.getPostGain();
	}

	private static DynamicsProcessing.Config.Builder config(int variant, int channels, int pre, int mbc, int post, boolean limiter) {
		return new DynamicsProcessing.Config.Builder(variant, channels, true, pre, mbc > 0, mbc, true, post, limiter);
	}

	private static void assertCounts(DynamicsProcessing.Config config, int pre, int mbc, int post) {
		assertEquals(pre, config.getPreEqBandCount());
		assertEquals(mbc, config.getMbcBandCount());
		assertEquals(post, config.getPostEqBandCount());
	}

	public void testDescriptor() {
		AudioEffect.Descriptor descriptor = effect.getDescriptor();
		assertEquals(AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING, descriptor.type);
		assertEquals("e0e6539b-1781-7261-676f-6d7573696340", descriptor.uuid.toString());
		assertEquals("Insert", descriptor.connectMode);
		assertEquals("Dynamics Processing", descriptor.name);
		assertEquals("The Android Open Source Project", descriptor.implementor);
	}

	public void testDefaultConfiguration() {
		assertEquals(2, effect.getChannelCount());
		assertFalse(effect.getEnabled());
		DynamicsProcessing.Config config = effect.getConfig();
		assertEquals(DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, config.getVariant());
		assertEquals(10f, config.getPreferredFrameDuration());
		assertTrue(config.isPreEqInUse() && config.isMbcInUse() && config.isPostEqInUse() && config.isLimiterInUse());
		assertCounts(config, 6, 6, 6);
		assertEquals(0f, effect.getInputGainByChannelIndex(0));
		assertEquals(LIMITER, text(effect.getLimiterByChannelIndex(0)));
		for (int band = 0; band < CUTOFFS.length; band++) {
			assertEquals("true " + CUTOFFS[band] + " 0.0", text(effect.getPreEqBandByChannelIndex(0, band)));
			assertEquals("true " + CUTOFFS[band] + " 3.0 80.0 1.0 -45.0 0.0 -90.0 1.0 0.0 0.0", text(effect.getMbcBandByChannelIndex(1, band)));
			assertEquals("true " + CUTOFFS[band] + " 0.0", text(effect.getPostEqBandByChannelIndex(0, band)));
		}
	}

	public void testConfigurationOfTheCaller() {
		int variant = DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION;
		effect.release();
		effect = new DynamicsProcessing(0, session, config(variant, 2, 3, 2, 2, true).setPreferredFrameDuration(5.5f).setInputGainAllChannelsTo(1.5f).build());
		DynamicsProcessing.Config config = effect.getConfig();
		assertEquals(variant, config.getVariant());
		assertEquals(5.5f, config.getPreferredFrameDuration());
		assertCounts(config, 3, 2, 2);
		assertEquals(1.5f, effect.getInputGainByChannelIndex(1));
		assertEquals("true 2097.6177 0.0", text(effect.getPreEqBandByChannelIndex(1, 1)));
	}

	private void create(DynamicsProcessing.Config config) {
		effect.release();
		new DynamicsProcessing(0, session, config).release();
	}

	public void testConfigurationWithoutMultiBandCompressor() {
		create(config(DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, 3, 0, 2, true).build());
	}

	public void testConfigurationWithoutLimiter() {
		create(config(DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, 3, 1, 2, false).build());
	}

	public void testVariantForTimeResolutionIsRefused() {
		try {
			create(config(DynamicsProcessing.VARIANT_FAVOR_TIME_RESOLUTION, 2, 6, 6, 6, true).build());
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testSecondEffectResetsTheConfiguration() {
		effect.release();
		effect = new DynamicsProcessing(0, session, config(DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, 3, 2, 2, true).build());
		try {
			new DynamicsProcessing(-1, session, null);
			fail();
		} catch (RuntimeException expected) {
		}
		assertTrue(effect.hasControl());
		assertEquals(3, effect.getConfig().getPreEqBandCount());
		DynamicsProcessing second = new DynamicsProcessing(1, session, null);
		assertTrue(second.hasControl());
		assertFalse(effect.hasControl());
		assertCounts(second.getConfig(), 6, 6, 6);
		second.release();
	}

	public void testChangesOfAllChannels() {
		effect.setLimiterAllChannelsTo(new DynamicsProcessing.Limiter(true, true, 1, 30f, 300f, 10f, -24f, 3f));
		effect.setInputGainAllChannelsTo(-3.5f);
		effect.setPostEqBandAllChannelsTo(2, new DynamicsProcessing.EqBand(false, 1234.5f, 6.25f));
		for (int channel = 0; channel < 2; channel++) {
			assertEquals("true true 1 30.0 300.0 10.0 -24.0 3.0", text(effect.getLimiterByChannelIndex(channel)));
			assertEquals(-3.5f, effect.getInputGainByChannelIndex(channel));
			assertEquals("false 1234.5 6.25", text(effect.getPostEqBandByChannelIndex(channel, 2)));
		}
		assertEquals(AudioEffect.SUCCESS, effect.setEnabled(true));
		assertTrue(effect.getEnabled());
		effect.setLimiterAllChannelsTo(new DynamicsProcessing.Limiter(false, true, 0, 1f, 60f, 10f, -2f, 0f));
		assertEquals("false" + LIMITER.substring(4), text(effect.getLimiterByChannelIndex(0)));
	}

	public void testChangeOfOneChannel() {
		effect.setMbcBandByChannelIndex(0, 1, new DynamicsProcessing.MbcBand(true, 400f, 5f, 90f, 4f, -30f, 2f, -80f, 2f, 1f, 2f));
		assertEquals("true 400.0 5.0 90.0 4.0 -30.0 2.0 -80.0 2.0 1.0 2.0", text(effect.getMbcBandByChannelIndex(0, 1)));
		assertEquals("true 542.1809 3.0 80.0 1.0 -45.0 0.0 -90.0 1.0 0.0 0.0", text(effect.getMbcBandByChannelIndex(1, 1)));
	}

	public void testStageWithFewerBandsKeepsTheLastBands() {
		DynamicsProcessing.Eq eq = new DynamicsProcessing.Eq(true, true, 5);
		eq.getBand(1).setGain(0.02f);
		effect.setPreEqAllChannelsTo(eq);
		assertEquals(6, effect.getConfig().getPreEqBandCount());
		assertEquals("true 679.3204 0.02", text(effect.getPreEqBandByChannelIndex(0, 1)));
		assertEquals("true 20000.008 0.0", text(effect.getPreEqBandByChannelIndex(0, 4)));
		assertEquals("true 20000.008 0.0", text(effect.getPreEqBandByChannelIndex(0, 5)));
		effect.setMbcAllChannelsTo(new DynamicsProcessing.Mbc(true, true, 3));
	}

	public void testUnknownChannelIsRefused() {
		for (int i = 0; i < 3; i++) {
			try {
				if (i == 0)
					effect.getInputGainByChannelIndex(-1);
				else if (i == 1)
					effect.setInputGainbyChannel(2, 1f);
				else
					effect.setLimiterByChannelIndex(2, effect.getLimiterByChannelIndex(0));
				fail("call " + i);
			} catch (IllegalArgumentException expected) {
			}
		}
		effect.getLimiterByChannelIndex(2);
		effect.getPreEqBandByChannelIndex(0, 6);
		effect.setPreEqBandByChannelIndex(0, 6, new DynamicsProcessing.EqBand(true, 100f, 1f));
	}

	public void testReleasedEffectRefusesCalls() {
		effect.release();
		for (int i = 0; i < 3; i++) {
			try {
				if (i == 0)
					effect.getChannelCount();
				else if (i == 1)
					effect.getConfig();
				else
					effect.setEnabled(true);
				fail("call " + i);
			} catch (IllegalStateException expected) {
			}
		}
	}
}
