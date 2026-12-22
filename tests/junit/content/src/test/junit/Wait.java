package test.junit;

import java.util.Collection;
import java.util.concurrent.Callable;
import junit.framework.Assert;

final class Wait {
	private static final long LIMIT_MS = 10000;

	private Wait() {
	}

	static void until(String what, Callable<Boolean> condition) throws Exception {
		long end = System.nanoTime() + LIMIT_MS * 1000000;
		while (!condition.call()) {
			Assert.assertTrue("timeout: " + what, System.nanoTime() < end);
			Thread.sleep(20);
		}
	}

	static void forSize(final Collection<?> items, final int size) throws Exception {
		until("size " + size + " of " + items, new Callable<Boolean>() {
			@Override
			public Boolean call() {
				return items.size() >= size;
			}
		});
	}
}
