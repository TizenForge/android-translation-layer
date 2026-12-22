package test.junit;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import java.util.concurrent.atomic.AtomicIntegerArray;

public class AlarmManagerTest extends InstrumentationTestCase {
	private static final String ACTION = "test.junit.ALARM";

	private final AtomicIntegerArray alarms = new AtomicIntegerArray(4);
	private final BroadcastReceiver receiver = new BroadcastReceiver() {
		@Override
		public void onReceive(Context context, Intent intent) {
			alarms.incrementAndGet(intent.getIntExtra("n", 0));
		}
	};
	private Context context;

	private class CountingListener implements AlarmManager.OnAlarmListener {
		private final int index;

		CountingListener(int index) {
			this.index = index;
		}

		@Override
		public void onAlarm() {
			alarms.incrementAndGet(index);
		}
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		context.registerReceiver(receiver, new IntentFilter(ACTION));
	}

	@Override
	protected void tearDown() throws Exception {
		context.unregisterReceiver(receiver);
		super.tearDown();
	}

	private PendingIntent alarm(int n) {
		return PendingIntent.getBroadcast(context, n, new Intent(ACTION).setPackage(context.getPackageName()).putExtra("n", n), 0);
	}

	public void testSameIntentReplacesAndCancelRemoves() {
		AlarmManager manager = (AlarmManager)context.getSystemService(Context.ALARM_SERVICE);
		long now = SystemClock.elapsedRealtime();
		manager.setExact(AlarmManager.ELAPSED_REALTIME, now + 5500, alarm(1));
		manager.setExact(AlarmManager.ELAPSED_REALTIME, now + 6000, alarm(1));
		manager.setExact(AlarmManager.ELAPSED_REALTIME, now + 5500, alarm(2));
		manager.cancel(alarm(2));
		manager.setExact(AlarmManager.ELAPSED_REALTIME, now + 7000, alarm(3));
		new Condition() {
			@Override
			boolean met() {
				return alarms.get(3) == 1;
			}
		}.await();
		assertTrue(SystemClock.elapsedRealtime() >= now + 7000);
		assertEquals(1, alarms.get(1));
		assertEquals(0, alarms.get(2));
	}

	public void testListenerAlarmRunsAndCancelRemoves() {
		AlarmManager manager = (AlarmManager)context.getSystemService(Context.ALARM_SERVICE);
		AlarmManager.OnAlarmListener first = new CountingListener(1);
		AlarmManager.OnAlarmListener canceled = new CountingListener(2);
		long now = SystemClock.elapsedRealtime();
		manager.setExact(AlarmManager.ELAPSED_REALTIME, now + 5500, "canceled", canceled, null);
		manager.cancel(canceled);
		manager.setExact(AlarmManager.ELAPSED_REALTIME, now + 6000, "first", first, null);
		new Condition() {
			@Override
			boolean met() {
				return alarms.get(1) == 1;
			}
		}.await();
		assertTrue(SystemClock.elapsedRealtime() >= now + 6000);
		assertEquals(0, alarms.get(2));
	}

	public void testAlarmClockIsTheNextAlarmClockAndRuns() {
		AlarmManager manager = (AlarmManager)context.getSystemService(Context.ALARM_SERVICE);
		long trigger = System.currentTimeMillis() + 6000;
		manager.setAlarmClock(new AlarmManager.AlarmClockInfo(trigger, null), alarm(3));
		assertEquals(trigger, manager.getNextAlarmClock().getTriggerTime());
		new Condition() {
			@Override
			boolean met() {
				return alarms.get(3) == 1;
			}
		}.await();
		assertTrue(System.currentTimeMillis() >= trigger);
	}
}
