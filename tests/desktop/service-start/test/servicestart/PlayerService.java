package test.servicestart;

import android.app.Service;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;

public class PlayerService extends Service {
	@Override
	public void onCreate() {
		new Handler().postDelayed(new Runnable() {
			@Override
			public void run() {
				startActivity(new Intent(PlayerService.this, PlayerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
			}
		}, 2000);
	}

	@Override
	public IBinder onBind(Intent intent) {
		return null;
	}
}
