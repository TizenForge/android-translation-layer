package test.junit;

import java.util.ArrayList;
import java.util.List;
import junit.framework.TestCase;

public class StackOverflowTest extends TestCase {
	private static int depth;

	private static int recurse(int a, int b) {
		depth++;
		return recurse(a + 1, b) + recurse(b, a);
	}

	private static double recurse(double a, double b, long c, Object d) {
		depth++;
		return recurse(a + 1, b, c, d) * b + c;
	}

	// The many runs let the compiler of the runtime take the method.
	public void testAppCode() {
		for (int i = 0; i < 200; i++) {
			depth = 0;
			try {
				recurse(i, 0);
				fail();
			} catch (StackOverflowError expected) {
				assertTrue(depth > 100);
			}
		}
	}

	public void testFloatingPointArguments() {
		for (int i = 0; i < 200; i++) {
			depth = 0;
			try {
				recurse(i, 1.5, 3, this);
				fail();
			} catch (StackOverflowError expected) {
				assertTrue(depth > 100);
			}
		}
	}

	public void testFrameworkCode() {
		List<Object> list = new ArrayList<>();
		list.add(list);
		for (int i = 0; i < 20; i++) {
			try {
				list.hashCode();
				fail();
			} catch (StackOverflowError expected) {
			}
		}
	}

	public void testThread() throws Exception {
		final Throwable[] thrown = new Throwable[1];
		Thread thread = new Thread(null, new Runnable() {
			@Override
			public void run() {
				recurse(1, 2);
			}
		}, "overflow", 128 * 1024);
		thread.setUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
			@Override
			public void uncaughtException(Thread t, Throwable e) {
				thrown[0] = e;
			}
		});
		thread.start();
		thread.join();
		assertEquals(StackOverflowError.class, thrown[0].getClass());
	}
}
