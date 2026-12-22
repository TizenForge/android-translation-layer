package test.junit;

import android.app.Activity;
import android.content.Intent;
import java.util.concurrent.LinkedBlockingQueue;

public class HomeActivity extends Activity {
	final LinkedBlockingQueue<Integer> results = new LinkedBlockingQueue<Integer>();

	@Override
	protected void onActivityResult(int requestCode, int resultCode, Intent data) {
		results.add(resultCode);
	}
}
