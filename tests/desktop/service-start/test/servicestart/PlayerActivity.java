package test.servicestart;

import android.app.Activity;

public class PlayerActivity extends Activity {
	@Override
	protected void onResume() {
		super.onResume();
		System.out.println("service start: player activity");
		finish();
	}
}
