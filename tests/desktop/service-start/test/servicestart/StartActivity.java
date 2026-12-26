package test.servicestart;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

public class StartActivity extends Activity {
	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		startService(new Intent(this, PlayerService.class));
		finish();
	}
}
