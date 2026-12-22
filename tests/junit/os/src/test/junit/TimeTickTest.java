package test.junit;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.test.InstrumentationTestCase;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class TimeTickTest extends InstrumentationTestCase {
	public void testEachMinuteSendsATick() throws Exception {
		final CountDownLatch tick = new CountDownLatch(1);
		final long[] second = new long[1];
		BroadcastReceiver receiver = new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				second[0] = System.currentTimeMillis() / 1000 % 60;
				tick.countDown();
			}
		};
		Context context = getInstrumentation().getTargetContext();
		context.registerReceiver(receiver, new IntentFilter(Intent.ACTION_TIME_TICK));
		try {
			assertTrue(tick.await(75, TimeUnit.SECONDS));
			assertTrue("second " + second[0], second[0] < 10);
		} finally {
			context.unregisterReceiver(receiver);
		}
	}
}
