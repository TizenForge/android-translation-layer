package test.junit;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.os.Trace;
import android.os.UserHandle;
import android.test.InstrumentationTestCase;
import java.io.BufferedReader;
import java.io.FileReader;

public class ProcessTest extends InstrumentationTestCase {
	private PowerManager.WakeLock wakeLock() {
		PowerManager power = (PowerManager)getInstrumentation().getTargetContext().getSystemService(Context.POWER_SERVICE);
		return power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "test:lock");
	}

	public void testClocks() {
		long millis = SystemClock.elapsedRealtime();
		long nanos = SystemClock.elapsedRealtimeNanos();
		assertTrue(Math.abs(nanos / 1000000 - millis) < 1000);
		assertTrue(SystemClock.uptimeMillis() > 0);
		assertTrue(SystemClock.uptimeMillis() <= SystemClock.elapsedRealtime());
	}

	public void testProcessStartTimes() {
		assertTrue(Process.getStartUptimeMillis() > 0);
		assertTrue(Process.getStartUptimeMillis() <= SystemClock.uptimeMillis());
		assertTrue(Process.getStartElapsedRealtime() > 0);
		assertTrue(Process.getStartElapsedRealtime() <= SystemClock.elapsedRealtime());
	}

	public void testProcessHasTheNameOfTheApp() throws Exception {
		String name = getInstrumentation().getTargetContext().getApplicationInfo().processName;
		try (BufferedReader reader = new BufferedReader(new FileReader("/proc/self/comm"))) {
			assertEquals(name.substring(Math.max(0, name.length() - 15)), reader.readLine());
		}
	}

	public void testUids() {
		assertTrue(Process.isApplicationUid(10050));
		assertFalse(Process.isApplicationUid(1000));
		assertEquals(UserHandle.getUserHandleForUid(Process.myUid()), Process.myUserHandle());
	}

	public void testThreadPriorityOfOneThread() throws Exception {
		final HandlerThread thread = new HandlerThread("background", Process.THREAD_PRIORITY_BACKGROUND);
		thread.start();
		final int[] own = new int[2];
		final int before = Process.getThreadPriority(Process.myTid());
		new Handler(thread.getLooper()).post(new Runnable() {
			@Override
			public void run() {
				own[0] = Process.getThreadPriority(Process.myTid());
				Process.setThreadPriority(15);
				own[1] = Process.getThreadPriority(Process.myTid());
			}
		});
		new Condition() {
			@Override
			boolean met() {
				return own[1] != 0;
			}
		}.await();
		assertEquals(10, own[0]);
		assertEquals(15, own[1]);
		assertEquals(before, Process.getThreadPriority(Process.myTid()));
		thread.quit();
	}

	public void testThreadPriorityOfAnotherThread() {
		HandlerThread thread = new HandlerThread("other");
		thread.start();
		thread.getLooper();
		int before = Process.getThreadPriority(Process.myTid());
		Process.setThreadPriority(thread.getThreadId(), 9);
		assertEquals(9, Process.getThreadPriority(thread.getThreadId()));
		assertEquals(before, Process.getThreadPriority(Process.myTid()));
		thread.quit();
	}

	public void testThreadPriorityCanRise() throws Exception {
		final int[] priorities = new int[3];
		Thread thread = new Thread() {
			@Override
			public void run() {
				Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
				priorities[0] = Process.getThreadPriority(Process.myTid());
				Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT);
				priorities[1] = Process.getThreadPriority(Process.myTid());
				Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY);
				priorities[2] = Process.getThreadPriority(Process.myTid());
			}
		};
		thread.start();
		thread.join();
		assertEquals(10, priorities[0]);
		assertEquals(0, priorities[1]);
		assertEquals(-4, priorities[2]);
	}

	public void testNewThreadHasTheDefaultPriority() throws Exception {
		final int[] priority = {-1};
		Thread background = new Thread() {
			@Override
			public void run() {
				Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
				Thread child = new Thread() {
					@Override
					public void run() {
						priority[0] = Process.getThreadPriority(Process.myTid());
					}
				};
				child.start();
				try {
					child.join();
				} catch (InterruptedException e) {
					throw new AssertionError(e);
				}
			}
		};
		background.start();
		background.join();
		assertEquals(0, priority[0]);
	}

	public void testThreadPriorityOfAMissingThread() {
		try {
			Process.getThreadPriority(999999999);
			fail();
		} catch (IllegalArgumentException e) {
			assertEquals("Given thread 999999999 does not exist", e.getMessage());
		}
	}

	public void testTraceCallsAreAccepted() {
		Trace.beginAsyncSection("test", 1);
		Trace.endAsyncSection("test", 1);
		Trace.setCounter("test", 1);
	}

	public void testWakeLockTimeoutIsReplacedByALaterAcquire() {
		PowerManager.WakeLock notCounted = wakeLock();
		notCounted.setReferenceCounted(false);
		notCounted.acquire(100);
		notCounted.acquire();
		PowerManager.WakeLock counted = wakeLock();
		counted.acquire(100);
		counted.release();
		counted.acquire();
		final PowerManager.WakeLock timed = wakeLock();
		timed.acquire(200);
		assertTrue(timed.isHeld());
		new Condition() {
			@Override
			boolean met() {
				return !timed.isHeld();
			}
		}.await();
		assertTrue(notCounted.isHeld());
		assertTrue(counted.isHeld());
		notCounted.release();
		counted.release();
		assertFalse(notCounted.isHeld());
		assertFalse(counted.isHeld());
	}

	public void testReleaseOfAFreeWakeLockThrows() {
		PowerManager.WakeLock lock = wakeLock();
		lock.acquire();
		lock.release();
		try {
			lock.release();
			fail();
		} catch (RuntimeException expected) {
		}
	}
}
