package test.junit;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.test.InstrumentationTestCase;
import java.io.FileOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class LooperTest extends InstrumentationTestCase {
	static {
		System.loadLibrary("confnative");
	}

	private static native int addFd(int fd);
	private static native int addFdWithoutCallback(int fd);
	private static native int calls();
	private static native int events();
	private static native boolean ranOnSameLooper();

	private ParcelFileDescriptor[] pipe;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		pipe = ParcelFileDescriptor.createPipe();
	}

	@Override
	protected void tearDown() throws Exception {
		pipe[0].close();
		pipe[1].close();
		super.tearDown();
	}

	private static void run(Looper looper, Runnable action) throws Exception {
		final CountDownLatch done = new CountDownLatch(1);
		Handler handler = new Handler(looper);
		handler.post(action);
		handler.post(new Runnable() {
			@Override
			public void run() {
				done.countDown();
			}
		});
		assertTrue("the looper does not loop", done.await(10, TimeUnit.SECONDS));
	}

	private void checkCallback(Looper looper) throws Exception {
		final int[] result = {0};
		run(looper, new Runnable() {
			@Override
			public void run() {
				result[0] = addFd(pipe[0].getFd());
			}
		});
		assertEquals(1, result[0]);
		assertEquals(0, calls());
		new FileOutputStream(pipe[1].getFileDescriptor()).write(1);
		Wait.until("callback", new Wait() {
			@Override
			boolean done() {
				return calls() > 0;
			}
		});
		run(looper, new Runnable() {
			@Override
			public void run() {}
		});
		assertEquals(1, calls());
		assertEquals(1, events());
		assertTrue(ranOnSameLooper());
	}

	public void testCallbackRunsOnceOnTheMainLooper() throws Exception {
		checkCallback(Looper.getMainLooper());
	}

	public void testCallbackRunsOnceOnAHandlerThread() throws Exception {
		HandlerThread thread = new HandlerThread("looper");
		thread.start();
		checkCallback(thread.getLooper());
		thread.quitSafely();
		thread.join();
	}

	public void testJavaLooperRefusesAFdWithoutCallback() throws Exception {
		final int[] result = {0};
		run(Looper.getMainLooper(), new Runnable() {
			@Override
			public void run() {
				result[0] = addFdWithoutCallback(pipe[0].getFd());
			}
		});
		assertEquals(-1, result[0]);
	}
}
