package test.junit;

import android.app.Application;
import android.os.Looper;

public class CrashingApplication extends Application {
	static final RuntimeException ERROR = new IllegalStateException("broken");
	static volatile Thread thread;
	static volatile Throwable error;

	@Override
	public void onCreate() {
		super.onCreate();
		Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
			@Override
			public void uncaughtException(Thread source, Throwable thrown) {
				thread = source;
				error = thrown;
				Looper.loop();
			}
		});
		throw ERROR;
	}
}
