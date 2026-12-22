package test.junit;

import android.app.Activity;
import android.content.Intent;
import java.util.concurrent.LinkedBlockingQueue;

/** Starts the installer activity of the system and keeps its results. */
public class RequestActivity extends Activity {
	static final class Result {
		final int code;
		final Intent data;

		Result(int code, Intent data) {
			this.code = code;
			this.data = data;
		}
	}

	final LinkedBlockingQueue<Result> results = new LinkedBlockingQueue<>();

	@Override
	protected void onActivityResult(int request, int code, Intent data) {
		results.add(new Result(code, data));
	}
}
