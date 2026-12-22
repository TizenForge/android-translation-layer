package test.junit;

import junit.framework.TestCase;

public class UncaughtExceptionTest extends TestCase {
	private Thread.UncaughtExceptionHandler original;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		original = Thread.getDefaultUncaughtExceptionHandler();
	}

	@Override
	protected void tearDown() throws Exception {
		Thread.setDefaultUncaughtExceptionHandler(original);
		super.tearDown();
	}

	public void testHandlerOfThePlatform() {
		assertEquals("com.android.internal.os.RuntimeInit$KillApplicationHandler", original.getClass().getName());
	}

	public void testErrorOfAThreadReachesTheDefaultHandler() throws Exception {
		final Thread[] thread = new Thread[1];
		final Throwable[] error = new Throwable[1];
		Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
			@Override
			public void uncaughtException(Thread source, Throwable thrown) {
				thread[0] = source;
				error[0] = thrown;
			}
		});
		final RuntimeException thrown = new IllegalStateException("broken");
		Thread worker = new Thread() {
			@Override
			public void run() {
				throw thrown;
			}
		};
		worker.start();
		worker.join();
		assertSame(worker, thread[0]);
		assertSame(thrown, error[0]);
	}
}
