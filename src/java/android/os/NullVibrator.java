package android.os;

public class NullVibrator extends Vibrator {
	private static final NullVibrator sInstance = new NullVibrator();

	private NullVibrator() {
		super(-1);
	}

	public static NullVibrator getInstance() {
		return sInstance;
	}

	@Override
	public boolean hasVibrator() {
		return false;
	}

	@Override
	public boolean hasAmplitudeControl() {
		return false;
	}

	@Override
	public void vibrate(long millis) {
	}

	@Override
	public void vibrate(long[] pattern, int repeat) {
	}

	@Override
	public void vibrate(long[] pattern, int repeat, android.media.AudioAttributes attributes) {
	}

	@Override
	public void vibrate(VibrationEffect effect) {
	}

	@Override
	public void cancel() {
	}
}
