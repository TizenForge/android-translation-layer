package android.os;

public final class SingleVibratorManager extends VibratorManager {
	private static final int VIBRATOR_ID = 0;

	private final Vibrator mVibrator;

	public SingleVibratorManager(Vibrator vibrator) {
		mVibrator = vibrator;
	}

	@Override
	public int[] getVibratorIds() {
		return mVibrator.hasVibrator() ? new int[] {VIBRATOR_ID} : new int[0];
	}

	@Override
	public Vibrator getVibrator(int vibratorId) {
		return vibratorId == VIBRATOR_ID ? mVibrator : NullVibrator.getInstance();
	}

	@Override
	public Vibrator getDefaultVibrator() {
		return mVibrator;
	}

	@Override
	public void cancel() {
		mVibrator.cancel();
	}
}
