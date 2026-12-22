package android.atl;

import android.atl.annotation.Export;
import android.os.Process;
import android.util.Log;

/** Logs what the main thread does when it handles no input and draws no frame for a long time. */
public final class AtlWatchdog {
	private static final String TAG = "AtlWatchdog";
	private static final int MAX_FRAMES = 40;

	private AtlWatchdog() {}

	@Export
	static void start() {
		Thread main = Thread.currentThread();
		Thread watchdog = new Thread(() -> {
			Process.setThreadPriority(Process.THREAD_PRIORITY_FOREGROUND);
			for (int busy = native_wait(); busy > 0; busy = native_wait())
				log(main, busy);
		}, TAG);
		watchdog.setDaemon(true);
		watchdog.start();
	}

	private static void log(Thread main, int busy) {
		StackTraceElement[] stack = main.getStackTrace();
		StringBuilder text = new StringBuilder("main thread busy for ").append(busy).append(" ms");
		for (int i = 0; i < Math.min(stack.length, MAX_FRAMES); i++)
			text.append("\n\tat ").append(stack[i]);
		Log.w(TAG, text.toString());
	}

	/** Waits until the main thread is busy for 200 ms, and then for twice the last time. Gives this time in ms, or 0 without a timer. */
	private static native int native_wait();
}
