package android.atl;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.os.Bundle;
import android.os.CountDownTimer;

/** The power dialog that an accessibility service opens. It turns the TV off when the user does not answer. */
public final class AtlPowerDialog extends Activity {
	private static final String ACTION = "android.atl.action.POWER_DIALOG";
	private static final long TIMEOUT = 30_000;

	private static boolean shown;

	private AtlBar bar;
	private CountDownTimer timer;

	/** Opens the dialog. A second call while it is open confirms it, as a second long press of the power key does. */
	public static synchronized void show(Application application) {
		if (shown) {
			AtlPower.run(AtlPower.OFF);
			return;
		}
		shown = true;
		AtlPower.raise();
		application.startActivity(new Intent(ACTION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
	}

	private static synchronized void hidden() {
		shown = false;
	}

	public static boolean handles(Intent intent) {
		return intent.getComponent() == null && ACTION.equals(intent.getAction());
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		bar = new AtlBar(this);
		bar.setIcon(null);
		bar.addAnswer("Cancel", this::finish);
		bar.addAnswer("Restart", () -> end(AtlPower.RESTART));
		bar.addAnswer("Turn off", () -> end(AtlPower.OFF));

		timer = new CountDownTimer(TIMEOUT, 1000) {
			@Override
			public void onTick(long left) {
				bar.setText("Turn off the TV?", "The TV turns off in " + (left + 999) / 1000 + " s");
			}

			@Override
			public void onFinish() {
				end(AtlPower.OFF);
			}
		};
		timer.start();
	}

	private void end(int action) {
		finish();
		AtlPower.run(action);
	}

	@Override
	protected void onStop() {
		super.onStop();
		finish();
	}

	@Override
	protected void onDestroy() {
		timer.cancel();
		hidden();
		super.onDestroy();
	}
}
