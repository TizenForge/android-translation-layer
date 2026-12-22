package test.junit;

import android.content.Context;
import android.media.AudioManager;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.DynamicsProcessing;
import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import android.test.InstrumentationTestCase;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class AudioEffectTest extends InstrumentationTestCase {
	private static final long LIMIT_MS = 10000;

	private final List<AudioEffect> effects = new ArrayList<>();
	private final List<String> events = new ArrayList<>();
	private int session;

	private interface Call {
		void run();
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		session = ((AudioManager)getInstrumentation().getTargetContext().getSystemService(Context.AUDIO_SERVICE)).generateAudioSessionId();
	}

	@Override
	protected void tearDown() throws Exception {
		for (AudioEffect effect : effects)
			effect.release();
		super.tearDown();
	}

	private Equalizer equalizer(int priority) {
		Equalizer equalizer = new Equalizer(priority, session);
		effects.add(equalizer);
		return equalizer;
	}

	private synchronized void add(String event) {
		events.add(event);
		notifyAll();
	}

	private synchronized void assertEvents(String expected) throws InterruptedException {
		long end = System.nanoTime() + LIMIT_MS * 1000000;
		while (events.toString().length() < expected.length() && System.nanoTime() < end)
			wait(100);
		assertEquals(expected, events.toString());
		events.clear();
	}

	private void listen(final Equalizer equalizer) {
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				equalizer.setEnableStatusListener(new AudioEffect.OnEnableStatusChangeListener() {
					@Override
					public void onEnableStatusChange(AudioEffect effect, boolean enabled) {
						add("enabled " + enabled);
					}
				});
				equalizer.setControlStatusListener(new AudioEffect.OnControlStatusChangeListener() {
					@Override
					public void onControlStatusChange(AudioEffect effect, boolean granted) {
						add("control " + granted);
					}
				});
				equalizer.setParameterListener(new Equalizer.OnParameterChangeListener() {
					@Override
					public void onParameterChange(Equalizer effect, int status, int parameter, int band, int value) {
						add("parameter " + status + " " + parameter + " " + band + " " + value);
					}
				});
			}
		});
	}

	public void testEffectsOfThePlatform() {
		Set<UUID> types = new HashSet<>();
		for (AudioEffect.Descriptor descriptor : AudioEffect.queryEffects())
			types.add(descriptor.type);
		assertTrue(types.contains(AudioEffect.EFFECT_TYPE_EQUALIZER));
		assertTrue(types.contains(AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING));
		assertTrue(types.contains(AudioEffect.EFFECT_TYPE_LOUDNESS_ENHANCER));
	}

	public void testHigherPriorityTakesTheControl() throws Exception {
		Equalizer low = equalizer(0);
		assertTrue(low.hasControl());
		low.setEnabled(true);
		listen(low);
		Equalizer high = equalizer(1);
		assertTrue(high.hasControl());
		assertFalse(low.hasControl());
		assertTrue(high.getEnabled());
		assertEquals(low.getId(), high.getId());
		assertEquals(AudioEffect.ERROR_INVALID_OPERATION, low.setEnabled(false));
		try {
			low.setBandLevel((short)0, (short)200);
			fail();
		} catch (UnsupportedOperationException expected) {
		}
		try {
			low.usePreset((short)1);
			fail();
		} catch (UnsupportedOperationException expected) {
		}
		high.setBandLevel((short)2, (short)100);
		assertEquals(100, low.getBandLevel((short)2));
		high.setEnabled(false);
		assertEvents("[control false, parameter 0 2 2 100, enabled false]");
		assertFalse(low.getEnabled());
		high.release();
		assertEvents("[control true]");
		assertTrue(low.hasControl());
		assertEquals(AudioEffect.SUCCESS, low.setEnabled(true));
	}

	public void testNewerEffectOfTheSamePriorityTakesTheControl() {
		Equalizer first = equalizer(1);
		Equalizer second = equalizer(1);
		assertTrue(second.hasControl());
		assertFalse(first.hasControl());
		second.release();
		assertTrue(first.hasControl());
	}

	public void testLowerPriorityGetsNoEffect() {
		Equalizer high = equalizer(5);
		try {
			equalizer(4);
			fail();
		} catch (RuntimeException e) {
			assertEquals("Cannot initialize effect engine for type: " + AudioEffect.EFFECT_TYPE_EQUALIZER + " Error: -3", e.getMessage());
		}
		assertTrue(high.hasControl());
	}

	public void testNewEffectHasTheDefaultState() {
		Equalizer old = equalizer(0);
		old.setBandLevel((short)2, (short)500);
		old.setEnabled(true);
		old.release();
		Equalizer fresh = equalizer(0);
		assertEquals(0, fresh.getBandLevel((short)2));
		assertEquals(0, fresh.getCurrentPreset());
		assertFalse(fresh.getEnabled());
	}

	public void testReleasedEffectRefusesCalls() {
		final Equalizer effect = equalizer(0);
		effect.release();
		effect.release();
		effect.setEnableStatusListener(null);
		effect.getNumberOfBands();
		Call[] calls = {
			new Call() {
				@Override
				public void run() {
					effect.getEnabled();
				}
			},
			new Call() {
				@Override
				public void run() {
					effect.setEnabled(true);
				}
			},
			new Call() {
				@Override
				public void run() {
					effect.hasControl();
				}
			},
			new Call() {
				@Override
				public void run() {
					effect.getId();
				}
			},
			new Call() {
				@Override
				public void run() {
					effect.getDescriptor();
				}
			},
			new Call() {
				@Override
				public void run() {
					effect.setBandLevel((short)0, (short)0);
				}
			},
			new Call() {
				@Override
				public void run() {
					effect.getBandLevel((short)0);
				}
			},
		};
		for (int i = 0; i < calls.length; i++) {
			try {
				calls[i].run();
				fail("call " + i);
			} catch (IllegalStateException expected) {
			}
		}
	}

	public void testSessionMustBeValid() {
		Call[] calls = {
			new Call() {
				@Override
				public void run() {
					new Equalizer(0, -1);
				}
			},
			new Call() {
				@Override
				public void run() {
					new LoudnessEnhancer(-5);
				}
			},
		};
		for (int i = 0; i < calls.length; i++) {
			boolean refused = false;
			try {
				calls[i].run();
			} catch (RuntimeException expected) {
				refused = true;
			}
			assertTrue("call " + i, refused);
		}
		session = 123457;
		assertTrue(equalizer(0).hasControl());
	}

	public void testLoudnessEnhancer() {
		LoudnessEnhancer enhancer = new LoudnessEnhancer(session);
		effects.add(enhancer);
		AudioEffect.Descriptor descriptor = enhancer.getDescriptor();
		assertEquals(AudioEffect.EFFECT_TYPE_LOUDNESS_ENHANCER, descriptor.type);
		assertEquals("fa415329-2034-4bea-b5dc-5b381c8d1e2c", descriptor.uuid.toString());
		assertEquals("Loudness Enhancer", descriptor.name);
		assertEquals("The Android Open Source Project", descriptor.implementor);
		assertEquals(0f, enhancer.getTargetGain());
		for (int gain : new int[] {300, -250, 420}) {
			enhancer.setTargetGain(gain);
			assertEquals((float)gain, enhancer.getTargetGain());
		}
		assertEquals(AudioEffect.SUCCESS, enhancer.setEnabled(true));
		assertTrue(enhancer.getEnabled());
		enhancer.release();
		try {
			enhancer.getTargetGain();
			fail();
		} catch (IllegalStateException expected) {
		}
	}
}
