package test.junit;

import android.content.Context;
import android.os.PowerManager;
import android.test.InstrumentationTestCase;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

public class PowerManagerTest extends InstrumentationTestCase {
	private static final Executor DIRECT = new Executor() {
		@Override
		public void execute(Runnable command) {
			command.run();
		}
	};

	private PowerManager manager() {
		return (PowerManager) getInstrumentation().getTargetContext().getSystemService(Context.POWER_SERVICE);
	}

	public void testListenerGetsTheCurrentStatus() throws Exception {
		final CountDownLatch latch = new CountDownLatch(1);
		final int[] status = {-1};
		PowerManager.OnThermalStatusChangedListener listener = new PowerManager.OnThermalStatusChangedListener() {
			@Override
			public void onThermalStatusChanged(int value) {
				status[0] = value;
				latch.countDown();
			}
		};
		PowerManager manager = manager();
		manager.addThermalStatusListener(DIRECT, listener);
		assertTrue(latch.await(5, TimeUnit.SECONDS));
		assertEquals(manager.getCurrentThermalStatus(), status[0]);
		manager.removeThermalStatusListener(listener);
	}

	public void testListenerOnTheMainThread() throws Exception {
		final CountDownLatch latch = new CountDownLatch(1);
		final boolean[] main = {false};
		PowerManager.OnThermalStatusChangedListener listener = new PowerManager.OnThermalStatusChangedListener() {
			@Override
			public void onThermalStatusChanged(int value) {
				main[0] = android.os.Looper.myLooper() == android.os.Looper.getMainLooper();
				latch.countDown();
			}
		};
		manager().addThermalStatusListener(listener);
		assertTrue(latch.await(5, TimeUnit.SECONDS));
		assertTrue(main[0]);
		manager().removeThermalStatusListener(listener);
	}

	public void testAddTwiceThrows() {
		PowerManager.OnThermalStatusChangedListener listener = new PowerManager.OnThermalStatusChangedListener() {
			@Override
			public void onThermalStatusChanged(int value) {}
		};
		PowerManager manager = manager();
		manager.addThermalStatusListener(DIRECT, listener);
		try {
			manager.addThermalStatusListener(DIRECT, listener);
			fail();
		} catch (IllegalArgumentException expected) {
		} finally {
			manager.removeThermalStatusListener(listener);
		}
	}

	public void testRemoveUnknownThrows() {
		try {
			manager().removeThermalStatusListener(new PowerManager.OnThermalStatusChangedListener() {
				@Override
				public void onThermalStatusChanged(int value) {}
			});
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testNoSustainedPerformanceMode() {
		assertFalse(manager().isSustainedPerformanceModeSupported());
	}
}
