package android.media.audiofx;

import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.UUID;

final class EffectModule {
	private static final Object LOCK = new Object();
	private static final ArrayList<EffectModule> modules = new ArrayList<EffectModule>();
	private static int nextId = 1;

	private static final AudioEffect.Descriptor EQUALIZER = new AudioEffect.Descriptor(
	    "0bed4300-ddd6-11db-8f34-0002a5d5c51b", "ce772f20-847d-11df-bb17-0002a5d5c51b",
	    AudioEffect.EFFECT_INSERT, "Equalizer", "NXP Software Ltd.");
	private static final AudioEffect.Descriptor DYNAMICS = new AudioEffect.Descriptor(
	    "7261676f-6d75-7369-6364-28e2fd3ac39e", "e0e6539b-1781-7261-676f-6d7573696340",
	    AudioEffect.EFFECT_INSERT, "Dynamics Processing", "The Android Open Source Project");
	private static final AudioEffect.Descriptor LOUDNESS = new AudioEffect.Descriptor(
	    "fe3199be-aed0-413f-87bb-11260eb63cf1", "fa415329-2034-4bea-b5dc-5b381c8d1e2c",
	    AudioEffect.EFFECT_INSERT, "Loudness Enhancer", "The Android Open Source Project");

	final int id;
	final int session;
	final AudioEffect.Descriptor descriptor;
	private final Engine engine;
	private final ArrayList<Handle> handles = new ArrayList<Handle>();
	private boolean enabled;

	private EffectModule(int id, int session, AudioEffect.Descriptor descriptor, Engine engine) {
		this.id = id;
		this.session = session;
		this.descriptor = descriptor;
		this.engine = engine;
	}

	static AudioEffect.Descriptor[] descriptors() {
		return new AudioEffect.Descriptor[] {copy(EQUALIZER), copy(DYNAMICS), copy(LOUDNESS)};
	}

	private static AudioEffect.Descriptor copy(AudioEffect.Descriptor d) {
		return new AudioEffect.Descriptor(d.type.toString(), d.uuid.toString(), d.connectMode, d.name, d.implementor);
	}

	private static AudioEffect.Descriptor find(UUID type) {
		for (AudioEffect.Descriptor d : new AudioEffect.Descriptor[] {EQUALIZER, DYNAMICS, LOUDNESS})
			if (d.type.equals(type) || d.uuid.equals(type))
				return d;
		return null;
	}

	private static Engine newEngine(AudioEffect.Descriptor d) {
		if (d == EQUALIZER)
			return new EqualizerEngine();
		if (d == DYNAMICS)
			return new DynamicsEngine();
		return new LoudnessEngine();
	}

	// Session 0 is the output mix, and its effects apply to each track. AudioFlinger refuses the negative sessions to an app.
	// A handle that does not get the control fails with NO_INIT, as AudioFlinger of Android 12 does.
	// As the native side of AOSP, a handle refers to its AudioEffect weakly, and the finalizer of the AudioEffect releases it.
	static final class Handle {
		final WeakReference<AudioEffect> effect;
		final int priority;

		Handle(AudioEffect effect, int priority) {
			this.effect = new WeakReference<AudioEffect>(effect);
			this.priority = priority;
		}

		void post(int what, int arg1, Object obj) {
			AudioEffect fx = effect.get();
			if (fx != null)
				fx.postEvent(what, arg1, 0, obj);
		}
	}

	static EffectModule attach(Handle fx, UUID type, int session, int[] status) {
		int priority = fx.priority;
		AudioEffect.Descriptor d = find(type);
		status[0] = d == null ? AudioEffect.ERROR_BAD_VALUE : AudioEffect.ERROR;
		if (d == null || session < 0)
			return null;
		synchronized (LOCK) {
			EffectModule module = null;
			for (EffectModule m : modules)
				if (m.session == session && m.descriptor.type.equals(d.type))
					module = m;
			if (module == null) {
				module = new EffectModule(nextId++, session, copy(d), newEngine(d));
				modules.add(module);
				module.publish();
			}
			int i = 0;
			while (i < module.handles.size() && module.handles.get(i).priority > priority)
				i++;
			if (i > 0) {
				status[0] = AudioEffect.ERROR_NO_INIT;
				return null;
			}
			status[0] = AudioEffect.SUCCESS;
			if (!module.handles.isEmpty())
				module.handles.get(0).post(AudioEffect.NATIVE_EVENT_CONTROL_STATUS, 0, null);
			module.handles.add(i, fx);
			return module;
		}
	}

	void detach(Handle fx) {
		synchronized (LOCK) {
			int i = handles.indexOf(fx);
			if (i < 0)
				return;
			handles.remove(i);
			if (handles.isEmpty()) {
				modules.remove(this);
				native_update(id, session, null);
			} else if (i == 0) {
				handles.get(0).post(AudioEffect.NATIVE_EVENT_CONTROL_STATUS, 1, null);
			}
		}
	}

	boolean hasControl(Handle fx) {
		synchronized (LOCK) {
			return !handles.isEmpty() && handles.get(0) == fx;
		}
	}

	boolean isEnabled() {
		synchronized (LOCK) {
			return enabled;
		}
	}

	int setEnabled(Handle fx, boolean enable) {
		synchronized (LOCK) {
			if (!hasControl(fx))
				return AudioEffect.ERROR_INVALID_OPERATION;
			if (enabled == enable)
				return AudioEffect.SUCCESS;
			enabled = enable;
			publish();
			for (int i = 1; i < handles.size(); i++)
				handles.get(i).post(AudioEffect.NATIVE_EVENT_ENABLED_STATUS, enable ? 1 : 0, null);
			return AudioEffect.SUCCESS;
		}
	}

	int setParameter(Handle fx, byte[] param, int psize, byte[] value, int vsize) {
		synchronized (LOCK) {
			if (!hasControl(fx))
				return AudioEffect.ERROR_INVALID_OPERATION;
			int status = engine.set(wrap(param), psize, wrap(value), vsize);
			if (status == AudioEffect.SUCCESS)
				publish();
			if (handles.size() > 1) {
				int vOffset = 12 + ((psize - 1) / 4 * 4 + 4);
				ByteBuffer event = wrap(new byte[vOffset + ((vsize - 1) / 4 * 4 + 4)]);
				event.putInt(status).putInt(psize).putInt(vsize).put(param, 0, psize);
				event.position(vOffset);
				event.put(value, 0, vsize);
				for (int i = 1; i < handles.size(); i++)
					handles.get(i).post(AudioEffect.NATIVE_EVENT_PARAMETER_CHANGED, vOffset, event.array().clone());
			}
			return status;
		}
	}

	int getParameter(byte[] param, int psize, byte[] value, int vsize) {
		synchronized (LOCK) {
			byte[] out = new byte[vsize];
			int size = engine.get(wrap(param), psize, wrap(out), vsize);
			if (size >= 0)
				System.arraycopy(out, 0, value, 0, size);
			return size;
		}
	}

	private void publish() {
		float[] config = engine.config();
		config[1] = enabled ? 1 : 0;
		native_update(id, session, config);
	}

	private static ByteBuffer wrap(byte[] b) {
		return ByteBuffer.wrap(b).order(ByteOrder.nativeOrder());
	}

	private static native void native_update(int id, int session, float[] config);

	private abstract static class Engine {
		abstract int set(ByteBuffer p, int psize, ByteBuffer v, int vsize);

		abstract int get(ByteBuffer p, int psize, ByteBuffer v, int vsize);

		abstract float[] config();
	}

	private static final class EqualizerEngine extends Engine {
		private static final int BANDS = 5;
		private static final int[] CENTER = {60000, 230000, 910000, 3600000, 14000000};
		private static final int[][] RANGE = {{30000, 120000}, {120001, 460000}, {460001, 1800000}, {1800001, 7000000}, {7000001, 20000000}};
		private static final String[] NAMES = {"Normal", "Classical", "Dance", "Flat", "Folk", "Heavy Metal", "Hip Hop", "Jazz", "Pop", "Rock"};
		private static final int[][] PRESETS = {{3, 0, 0, 0, 3}, {5, 3, -2, 4, 4}, {6, 0, 2, 4, 1}, {0, 0, 0, 0, 0}, {3, 0, 0, 2, -1},
		                                        {4, 1, 9, 3, 0}, {5, 3, 0, 1, 3}, {4, 2, -2, 2, 5}, {-1, 2, 5, 1, -2}, {5, 3, -1, 3, 5}};
		private int preset;
		private final int[] gainDb = PRESETS[0].clone();

		private void usePreset(int p) {
			preset = p;
			System.arraycopy(PRESETS[p], 0, gainDb, 0, BANDS);
		}

		private void setLevel(int band, short level) {
			gainDb[band] = level > 0 ? (level + 50) / 100 : (level - 50) / 100;
			preset = -1;
		}

		private static int band(int freq) {
			long f = freq & 0xFFFFFFFFL;
			if (f < RANGE[0][0])
				return -22;
			int band = 0;
			for (int i = 0; i < BANDS; i++)
				if (f > RANGE[i][0] && f <= RANGE[i][1])
					band = i;
			return band;
		}

		int set(ByteBuffer p, int psize, ByteBuffer v, int vsize) {
			if (psize < 4 || vsize < 2)
				return AudioEffect.ERROR_BAD_VALUE;
			switch (p.getInt(0)) {
			case Equalizer.PARAM_BAND_LEVEL: {
				int band = psize >= 8 ? p.getInt(4) : -1;
				if (band < 0 || band >= BANDS)
					return AudioEffect.ERROR_BAD_VALUE;
				setLevel(band, v.getShort(0));
				return AudioEffect.SUCCESS;
			}
			case Equalizer.PARAM_CURRENT_PRESET: {
				int p0 = v.getShort(0);
				if (p0 < 0 || p0 >= NAMES.length)
					return AudioEffect.ERROR_BAD_VALUE;
				usePreset(p0);
				return AudioEffect.SUCCESS;
			}
			case 9: {
				if (vsize < 4)
					return AudioEffect.ERROR_BAD_VALUE;
				int p0 = v.getShort(0);
				if (p0 >= NAMES.length)
					return AudioEffect.ERROR_BAD_VALUE;
				if (p0 >= 0) {
					usePreset(p0);
					return AudioEffect.SUCCESS;
				}
				if (v.getShort(2) != BANDS || vsize < 4 + 2 * BANDS)
					return AudioEffect.ERROR_BAD_VALUE;
				for (int i = 0; i < BANDS; i++)
					setLevel(i, v.getShort(4 + 2 * i));
				return AudioEffect.SUCCESS;
			}
			default:
				return AudioEffect.ERROR_BAD_VALUE;
			}
		}

		int get(ByteBuffer p, int psize, ByteBuffer v, int vsize) {
			if (psize < 4)
				return AudioEffect.ERROR_BAD_VALUE;
			int param = p.getInt(0);
			int arg = psize >= 8 ? p.getInt(4) : -1;
			switch (param) {
			case Equalizer.PARAM_NUM_BANDS:
				return vsize < 2 ? AudioEffect.ERROR_BAD_VALUE : put(v, (short)BANDS);
			case Equalizer.PARAM_LEVEL_RANGE:
				if (vsize < 4)
					return AudioEffect.ERROR_BAD_VALUE;
				v.putShort(0, (short)-1500).putShort(2, (short)1500);
				return 4;
			case Equalizer.PARAM_BAND_LEVEL:
				if (vsize < 2 || arg < 0 || arg >= BANDS)
					return AudioEffect.ERROR_BAD_VALUE;
				return put(v, (short)(gainDb[arg] * 100));
			case Equalizer.PARAM_CENTER_FREQ:
				if (vsize < 4 || arg < 0 || arg >= BANDS)
					return AudioEffect.ERROR_BAD_VALUE;
				v.putInt(0, CENTER[arg]);
				return 4;
			case Equalizer.PARAM_BAND_FREQ_RANGE:
				if (vsize < 8 || arg < 0 || arg >= BANDS)
					return AudioEffect.ERROR_BAD_VALUE;
				v.putInt(0, RANGE[arg][0]).putInt(4, RANGE[arg][1]);
				return 8;
			case Equalizer.PARAM_GET_BAND:
				return vsize < 2 || psize < 8 ? AudioEffect.ERROR_BAD_VALUE : put(v, (short)band(arg));
			case Equalizer.PARAM_CURRENT_PRESET:
				return vsize < 2 ? AudioEffect.ERROR_BAD_VALUE : put(v, (short)preset);
			case Equalizer.PARAM_GET_NUM_OF_PRESETS:
				return vsize < 2 ? AudioEffect.ERROR_BAD_VALUE : put(v, (short)NAMES.length);
			case Equalizer.PARAM_GET_PRESET_NAME: {
				if (vsize < 1 || arg < 0 || arg >= NAMES.length)
					return AudioEffect.ERROR_BAD_VALUE;
				byte[] name = NAMES[arg].getBytes(StandardCharsets.ISO_8859_1);
				int n = Math.min(name.length, vsize - 1);
				v.put(name, 0, n).put((byte)0);
				return n + 1;
			}
			case 9:
				if (vsize < 4 + 2 * BANDS)
					return AudioEffect.ERROR_BAD_VALUE;
				v.putShort(0, (short)preset).putShort(2, (short)BANDS);
				for (int i = 0; i < BANDS; i++)
					v.putShort(4 + 2 * i, (short)(gainDb[i] * 100));
				return 4 + 2 * BANDS;
			default:
				return AudioEffect.ERROR_BAD_VALUE;
			}
		}

		private static int put(ByteBuffer v, short value) {
			v.putShort(0, value);
			return 2;
		}

		float[] config() {
			float[] c = new float[3 + 2 * BANDS];
			c[0] = 1;
			c[2] = BANDS;
			for (int i = 0; i < BANDS; i++) {
				c[3 + 2 * i] = CENTER[i] / 1000f;
				c[4 + 2 * i] = gainDb[i];
			}
			return c;
		}
	}

	// As EffectDynamicsProcessing: the engine exists after the first architecture with VARIANT_FAVOR_FREQUENCY_RESOLUTION.
	private static final class DynamicsEngine extends Engine {
		private static final int CHANNELS = 2;
		private static final int GET_CHANNEL_COUNT = 0x10;
		private static final int INPUT_GAIN = 0x20;
		private static final int ENGINE_ARCHITECTURE = 0x30;
		private static final int PRE_EQ = 0x40;
		private static final int PRE_EQ_BAND = 0x45;
		private static final int MBC = 0x50;
		private static final int MBC_BAND = 0x55;
		private static final int POST_EQ = 0x60;
		private static final int POST_EQ_BAND = 0x65;
		private static final int LIMITER = 0x70;
		private static final int ARCH_INTS = 0x1FD;
		private static final int STAGE_INTS = 0x7;
		private static final int BAND_INTS = 0x1;
		private static final int LIMITER_INTS = 0x7;
		private static final float[] EQ_BAND = {0, 1000, 0};
		private static final float[] MBC_BAND_DEFAULT = {0, 1000, 50, 120, 2, -30, 0, -90, 1, 0, 0};
		private static final float[] LIMITER_DEFAULT = {0, 0, 0, 50, 120, 2, -30, 0};

		private boolean created;
		private int variant = -1;
		private float frameDuration;
		private final float[] architecture = new float[9];
		private final float[] inputGain = new float[CHANNELS];
		private final float[][] stage = new float[CHANNELS * 3][];
		private final float[][][] bands = new float[CHANNELS * 3][][];
		private final float[][] limiter = new float[CHANNELS][];

		private void init() {
			for (int ch = 0; ch < CHANNELS; ch++) {
				inputGain[ch] = 0;
				for (int s = 0; s < 3; s++) {
					boolean inUse = architecture[2 + 2 * s] != 0;
					int count = inUse ? (int)architecture[3 + 2 * s] : 0;
					stage[3 * ch + s] = new float[] {inUse ? 1 : 0, 0, count};
					bands[3 * ch + s] = new float[count][];
					for (int b = 0; b < count; b++)
						bands[3 * ch + s][b] = (s == 1 ? MBC_BAND_DEFAULT : EQ_BAND).clone();
				}
				limiter[ch] = LIMITER_DEFAULT.clone();
				limiter[ch][0] = architecture[8] != 0 ? 1 : 0;
			}
		}

		private static void read(ByteBuffer v, float[] out, int ints) {
			for (int i = 0; i < out.length; i++)
				out[i] = (ints >> i & 1) != 0 ? v.getInt(4 * i) : v.getFloat(4 * i);
		}

		private static int write(ByteBuffer v, float[] in, int ints) {
			for (int i = 0; i < in.length; i++) {
				if ((ints >> i & 1) != 0)
					v.putInt(4 * i, (int)in[i]);
				else
					v.putFloat(4 * i, in[i]);
			}
			return 4 * in.length;
		}

		private static int stageOf(int param) {
			return param == PRE_EQ || param == PRE_EQ_BAND ? 0 : param == MBC || param == MBC_BAND ? 1 : 2;
		}

		private static int params(int param) {
			switch (param) {
			case GET_CHANNEL_COUNT:
			case ENGINE_ARCHITECTURE:
				return 1;
			case PRE_EQ_BAND:
			case MBC_BAND:
			case POST_EQ_BAND:
				return 3;
			default:
				return 2;
			}
		}

		private static int values(int param) {
			switch (param) {
			case GET_CHANNEL_COUNT:
			case INPUT_GAIN:
				return 1;
			case ENGINE_ARCHITECTURE:
				return 9;
			case PRE_EQ:
			case MBC:
			case POST_EQ:
			case PRE_EQ_BAND:
			case POST_EQ_BAND:
				return 3;
			case MBC_BAND:
				return 11;
			case LIMITER:
				return 8;
			default:
				return -1;
			}
		}

		int set(ByteBuffer p, int psize, ByteBuffer v, int vsize) {
			if (psize < 4)
				return AudioEffect.ERROR_BAD_VALUE;
			int param = p.getInt(0);
			if (param == GET_CHANNEL_COUNT || values(param) < 0 || psize < 4 * params(param) || vsize < 4 * values(param))
				return AudioEffect.ERROR_BAD_VALUE;
			if (param == ENGINE_ARCHITECTURE) {
				float[] values = new float[9];
				read(v, values, ARCH_INTS);
				if (values[0] == 0) {
					variant = 0;
					created = true;
				}
				if (!created)
					return AudioEffect.ERROR_BAD_VALUE;
				frameDuration = values[1];
				System.arraycopy(values, 0, architecture, 0, 9);
				init();
				return AudioEffect.SUCCESS;
			}
			int ch = p.getInt(4);
			if (!created || ch < 0 || ch >= CHANNELS)
				return AudioEffect.ERROR_BAD_VALUE;
			switch (param) {
			case INPUT_GAIN:
				inputGain[ch] = v.getFloat(0);
				return AudioEffect.SUCCESS;
			case PRE_EQ:
			case MBC:
			case POST_EQ:
				stage[3 * ch + stageOf(param)][1] = v.getInt(4) != 0 ? 1 : 0;
				return AudioEffect.SUCCESS;
			case PRE_EQ_BAND:
			case MBC_BAND:
			case POST_EQ_BAND: {
				float[][] b = bands[3 * ch + stageOf(param)];
				int band = p.getInt(8);
				if (band >= 0 && band < b.length) {
					read(v, b[band], BAND_INTS);
					b[band][0] = b[band][0] != 0 ? 1 : 0;
				}
				return AudioEffect.SUCCESS;
			}
			default:
				read(v, limiter[ch], LIMITER_INTS);
				limiter[ch][0] = limiter[ch][0] != 0 ? 1 : 0;
				limiter[ch][1] = limiter[ch][1] != 0 ? 1 : 0;
				return AudioEffect.SUCCESS;
			}
		}

		int get(ByteBuffer p, int psize, ByteBuffer v, int vsize) {
			if (psize < 4)
				return AudioEffect.ERROR_BAD_VALUE;
			int param = p.getInt(0);
			if (values(param) < 0 || psize < 4 * params(param) || vsize < 4 * values(param))
				return AudioEffect.ERROR_BAD_VALUE;
			if (param == GET_CHANNEL_COUNT)
				return write(v, new float[] {CHANNELS}, 1);
			if (!created)
				return AudioEffect.ERROR_BAD_VALUE;
			if (param == ENGINE_ARCHITECTURE) {
				float[] values = architecture.clone();
				values[0] = variant;
				values[1] = frameDuration;
				return write(v, values, ARCH_INTS);
			}
			int ch = p.getInt(4);
			if (ch < 0 || ch >= CHANNELS)
				return AudioEffect.ERROR_BAD_VALUE;
			switch (param) {
			case INPUT_GAIN:
				return write(v, new float[] {inputGain[ch]}, 0);
			case PRE_EQ:
			case MBC:
			case POST_EQ:
				return write(v, stage[3 * ch + stageOf(param)], STAGE_INTS);
			case PRE_EQ_BAND:
			case MBC_BAND:
			case POST_EQ_BAND: {
				float[][] b = bands[3 * ch + stageOf(param)];
				int band = p.getInt(8);
				if (band < 0 || band >= b.length)
					return AudioEffect.ERROR_BAD_VALUE;
				return write(v, b[band], BAND_INTS);
			}
			default:
				return write(v, limiter[ch], LIMITER_INTS);
			}
		}

		float[] config() {
			int size = 3;
			for (int ch = 0; created && ch < CHANNELS; ch++) {
				size += 1 + 3 * 2 + 7;
				for (int s = 0; s < 3; s++)
					size += bands[3 * ch + s].length * (s == 1 ? MBC_BAND_DEFAULT.length : EQ_BAND.length);
			}
			float[] c = new float[size];
			c[0] = 2;
			c[2] = created ? CHANNELS : 0;
			int i = 3;
			for (int ch = 0; created && ch < CHANNELS; ch++) {
				c[i++] = inputGain[ch];
				for (int s = 0; s < 3; s++) {
					float[] st = stage[3 * ch + s];
					c[i++] = st[0] != 0 && st[1] != 0 ? 1 : 0;
					c[i++] = bands[3 * ch + s].length;
					for (float[] band : bands[3 * ch + s]) {
						System.arraycopy(band, 0, c, i, band.length);
						i += band.length;
					}
				}
				c[i++] = limiter[ch][0] != 0 && limiter[ch][1] != 0 ? 1 : 0;
				System.arraycopy(limiter[ch], 2, c, i, 6);
				i += 6;
			}
			return c;
		}
	}

	private static final class LoudnessEngine extends Engine {
		private int targetGainmB;

		int set(ByteBuffer p, int psize, ByteBuffer v, int vsize) {
			if (psize < 4 || vsize < 4 || p.getInt(0) != LoudnessEnhancer.PARAM_TARGET_GAIN_MB)
				return AudioEffect.ERROR_BAD_VALUE;
			targetGainmB = v.getInt(0);
			return AudioEffect.SUCCESS;
		}

		int get(ByteBuffer p, int psize, ByteBuffer v, int vsize) {
			if (psize < 4 || vsize < 4 || p.getInt(0) != LoudnessEnhancer.PARAM_TARGET_GAIN_MB)
				return AudioEffect.ERROR_BAD_VALUE;
			v.putInt(0, targetGainmB);
			return 4;
		}

		float[] config() {
			return new float[] {3, 0, targetGainmB};
		}
	}
}
