package android.os;

public abstract class VibratorManager {
	public abstract int[] getVibratorIds();

	public abstract Vibrator getVibrator(int vibratorId);

	public abstract Vibrator getDefaultVibrator();

	public final void vibrate(CombinedVibration effect) {
		vibrate(effect, null);
	}

	public final void vibrate(CombinedVibration effect, VibrationAttributes attributes) {
		if (effect instanceof CombinedVibration.Mono)
			getDefaultVibrator().vibrate(((CombinedVibration.Mono)effect).getEffect());
	}

	public void vibrate(int uid, String opPkg, CombinedVibration effect, String reason, VibrationAttributes attributes) {
		vibrate(effect, attributes);
	}

	public abstract void cancel();

	public void cancel(int usageFilter) {
		cancel();
	}
}
