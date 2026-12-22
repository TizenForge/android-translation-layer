package android.app;

import android.os.Looper;
import android.os.Message;
import android.os.SystemClock;
import android.util.Log;

// Diagnostic sessions only. Do not stringify messages or callbacks that may carry app data.
final class AtlDispatchTrace implements Looper.Observer {
	private static final int SLOW_MS = 32;
	private static final int SAMPLE_MS = 10;
	private static final int FRAMES = 40;

	private final Thread main = Looper.getMainLooper().getThread();
	private volatile Start current;

	AtlDispatchTrace() {
		Thread sampler = new Thread("AtlDispatchTrace") {
			@Override
			public void run() {
				while (true) {
					SystemClock.sleep(SAMPLE_MS);
					Start start = current;
					if (start != null && SystemClock.uptimeMillis() - start.elapsed >= SLOW_MS)
						sample(start);
				}
			}
		};
		sampler.setDaemon(true);
		sampler.start();
	}

	private void sample(Start start) {
		StackTraceElement[] stack = main.getStackTrace();
		// The message can end before the stack is read.
		if (current != start)
			return;
		StringBuilder text = new StringBuilder("stack at=").append(SystemClock.uptimeMillis() - start.elapsed);
		for (int i = 0; i < Math.min(stack.length, FRAMES); i++)
			text.append(i == 0 ? " " : ";").append(stack[i].getClassName()).append('.').append(stack[i].getMethodName());
		Log.i("AtlDispatch", text.toString());
	}

	private static final class Start {
		final long elapsed = SystemClock.uptimeMillis();
		final long cpu = SystemClock.currentThreadTimeMillis();
	}

	@Override
	public Object messageDispatchStarting() {
		if (Thread.currentThread() != main)
			return null;
		Start start = new Start();
		current = start;
		return start;
	}

	@Override
	public void messageDispatched(Object token, Message msg) {
		if (token == null)
			return;
		current = null;
		Start start = (Start) token;
		long elapsed = SystemClock.uptimeMillis() - start.elapsed;
		if (elapsed < SLOW_MS)
			return;
		long cpu = SystemClock.currentThreadTimeMillis() - start.cpu;
		Runtime runtime = Runtime.getRuntime();
		long used = (runtime.totalMemory() - runtime.freeMemory()) / 1024;
		Runnable callback = msg.getCallback();
		Log.i("AtlDispatch", "wall=" + elapsed + " cpu=" + cpu + " heapKiB=" + used
				+ " handler=" + msg.getTarget().getClass().getName() + " what=" + msg.what
				+ " callback=" + (callback == null ? "-" : callback.getClass().getName()));
	}

	@Override
	public void dispatchingThrewException(Object token, Message msg, Exception exception) {
		if (token != null)
			current = null;
	}
}
