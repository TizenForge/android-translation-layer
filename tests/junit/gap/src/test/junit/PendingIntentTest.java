package test.junit;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.test.InstrumentationTestCase;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class PendingIntentTest extends InstrumentationTestCase {
	private static final String ACTION = "test.junit.PendingIntentTest.NOBODY";

	private static class Result implements PendingIntent.OnFinished {
		final CountDownLatch latch = new CountDownLatch(1);
		PendingIntent pendingIntent;
		Intent intent;
		int code;
		String data;
		Thread thread;

		@Override
		public void onSendFinished(PendingIntent pendingIntent, Intent intent, int resultCode, String resultData, Bundle resultExtras) {
			this.pendingIntent = pendingIntent;
			this.intent = intent;
			this.code = resultCode;
			this.data = resultData;
			this.thread = Thread.currentThread();
			latch.countDown();
		}
	}

	private PendingIntent broadcast() {
		return broadcast(PendingIntent.FLAG_IMMUTABLE);
	}

	private PendingIntent broadcast(int flags) {
		Context context = getInstrumentation().getTargetContext();
		return PendingIntent.getBroadcast(context, flags == PendingIntent.FLAG_IMMUTABLE ? 0 : 1, new Intent(ACTION).setPackage(context.getPackageName()), flags);
	}

	public void testBroadcastFinishesWithTheCode() throws Exception {
		HandlerThread thread = new HandlerThread("finished");
		thread.start();
		Result result = new Result();
		PendingIntent pendingIntent = broadcast();
		pendingIntent.send(7, result, new Handler(thread.getLooper()));
		assertTrue(result.latch.await(5, TimeUnit.SECONDS));
		assertSame(pendingIntent, result.pendingIntent);
		assertEquals(ACTION, result.intent.getAction());
		assertEquals(7, result.code);
		assertNull(result.data);
		assertSame(thread, result.thread);
		thread.quit();
	}

	public void testFillInReachesTheCallback() throws Exception {
		Result result = new Result();
		broadcast(PendingIntent.FLAG_MUTABLE).send(getInstrumentation().getTargetContext(), 3, new Intent().putExtra("key", "value"), result, null, null, null);
		assertTrue(result.latch.await(5, TimeUnit.SECONDS));
		assertEquals("value", result.intent.getStringExtra("key"));
		assertEquals(3, result.code);
	}

	public void testImmutableIgnoresTheFillIn() throws Exception {
		Result result = new Result();
		broadcast().send(getInstrumentation().getTargetContext(), 3, new Intent().putExtra("key", "value"), result, null);
		assertTrue(result.latch.await(5, TimeUnit.SECONDS));
		assertNull(result.intent.getStringExtra("key"));
	}

	public void testSendWithACode() throws Exception {
		broadcast().send(1);
	}
}
