package android.os;

import android.media.AudioAttributes;
import android.os.vibrator.StepSegment;
import android.os.vibrator.VibrationEffectSegment;
import android.util.Slog;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;

public class Vibrator {
	int fd; // vibrator /dev/input/eventX

	// a TV has no vibration motor
	public Vibrator() {
		this(-1);
	}

	Vibrator(int fd) {
		this.fd = fd;
	}

	public boolean hasVibrator() {
		return fd != -1;
	}

	public void vibrate(long millis) {
		Slog.v("Vibrator", "no motor for a vibration of " + millis + " ms");
	}

	private Thread vibrateThread;

	public void vibrate(final long[] pattern, int repeat) {
		if (repeat < -1 || repeat >= pattern.length)
			throw new ArrayIndexOutOfBoundsException();
		vibrateThread = new Thread(new Runnable() {
			public void run() {
				for (int i = 0; i < pattern.length; i++) {
					if (i % 2 == 0)
						try {
							Thread.sleep(pattern[i]);
						} catch (InterruptedException e) {
							return;
						}
					else
						vibrate(pattern[i]);
				}
			}
		});
		vibrateThread.start();
	}

	public void cancel() {
		if (vibrateThread != null) {
			vibrateThread.interrupt();
			vibrateThread = null;
		}
	}


	public static final int VIBRATION_EFFECT_SUPPORT_UNKNOWN = 0;
	public static final int VIBRATION_EFFECT_SUPPORT_YES = 1;
	public static final int VIBRATION_EFFECT_SUPPORT_NO = 2;

	public interface OnVibratorStateChangedListener {
		void onVibratorStateChanged(boolean isVibrating);
	}

	public boolean isVibrating() {
		return false;
	}

	public void addVibratorStateListener(OnVibratorStateChangedListener listener) {
	}

	public void addVibratorStateListener(Executor executor, OnVibratorStateChangedListener listener) {
	}

	public void removeVibratorStateListener(OnVibratorStateChangedListener listener) {
	}

	public int getId() {
		return -1;
	}

	public boolean hasAmplitudeControl() {
		return false;
	}

	public void vibrate(long milliseconds, AudioAttributes attributes) {
		vibrate(milliseconds);
	}

	public void vibrate(long[] pattern, int repeat, AudioAttributes attributes) {
		vibrate(pattern, repeat);
	}

	public void vibrate(VibrationEffect effect) {
		if (!(effect instanceof VibrationEffect.Composed))
			return;
		List<VibrationEffectSegment> segments = ((VibrationEffect.Composed)effect).getSegments();
		long[] pattern = new long[segments.size() * 2];
		for (int i = 0; i < segments.size(); i++) {
			VibrationEffectSegment segment = segments.get(i);
			boolean on = !(segment instanceof StepSegment) || ((StepSegment)segment).getAmplitude() != 0;
			pattern[on ? i * 2 + 1 : i * 2] = Math.max(segment.getDuration(), 0);
		}
		vibrate(pattern, -1);
	}

	public void vibrate(VibrationEffect effect, AudioAttributes attributes) {
		vibrate(effect);
	}

	public int[] areEffectsSupported(int... effectIds) {
		int[] supported = new int[effectIds.length];
		Arrays.fill(supported, VIBRATION_EFFECT_SUPPORT_NO);
		return supported;
	}

	public final int areAllEffectsSupported(int... effectIds) {
		int support = VIBRATION_EFFECT_SUPPORT_YES;
		for (int supported : areEffectsSupported(effectIds)) {
			if (supported == VIBRATION_EFFECT_SUPPORT_NO)
				return VIBRATION_EFFECT_SUPPORT_NO;
			else if (supported == VIBRATION_EFFECT_SUPPORT_UNKNOWN)
				support = VIBRATION_EFFECT_SUPPORT_UNKNOWN;
		}
		return support;
	}

	public boolean[] arePrimitivesSupported(int... primitiveIds) {
		return new boolean[primitiveIds.length];
	}

	public final boolean areAllPrimitivesSupported(int... primitiveIds) {
		for (boolean supported : arePrimitivesSupported(primitiveIds)) {
			if (!supported)
				return false;
		}
		return true;
	}

	public int[] getPrimitiveDurations(int... primitiveIds) {
		return new int[primitiveIds.length];
	}
}
