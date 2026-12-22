package test.junit;

import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Message;
import android.os.Parcel;
import android.os.ResultReceiver;
import android.os.SystemClock;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import junit.framework.TestCase;

public class HandlerTest extends TestCase {
	private HandlerThread thread;
	private Handler handler;

	@Override
	protected void setUp() {
		thread = new HandlerThread("handler");
		thread.start();
		handler = new Handler(thread.getLooper());
	}

	@Override
	protected void tearDown() {
		thread.quit();
	}

	private void sync() throws InterruptedException {
		final CountDownLatch latch = new CountDownLatch(1);
		handler.post(new Runnable() {
			@Override
			public void run() {
				latch.countDown();
			}
		});
		assertTrue(latch.await(10, TimeUnit.SECONDS));
	}

	public void testAsyncHandlerUsesTheGivenLooper() {
		Handler async = Handler.createAsync(thread.getLooper(), new Handler.Callback() {
			@Override
			public boolean handleMessage(Message message) {
				return false;
			}
		});
		assertSame(thread.getLooper(), async.getLooper());
	}

	public void testTokenRemovesOnlyItsCallbacks() throws Exception {
		final StringBuffer ran = new StringBuffer();
		Object token = new Object();
		long at = SystemClock.uptimeMillis() + 200;
		handler.postAtTime(append(ran, "a"), token, at);
		handler.postAtTime(append(ran, "b"), at);
		handler.postDelayed(append(ran, "c"), token, 300);
		handler.removeCallbacksAndMessages(token);
		new Condition() {
			@Override
			boolean met() {
				return ran.length() > 0;
			}
		}.await();
		sync();
		assertEquals("b", ran.toString());
	}

	private static Runnable append(final StringBuffer buffer, final String text) {
		return new Runnable() {
			@Override
			public void run() {
				buffer.append(text);
			}
		};
	}

	public void testQueuedMessageCannotBeUsedAgain() {
		Message message = handler.obtainMessage(71);
		handler.sendMessageDelayed(message, 60000);
		try {
			handler.sendMessageDelayed(message, 60000);
			fail();
		} catch (IllegalStateException expected) {
		}
		try {
			message.recycle();
			fail();
		} catch (IllegalStateException expected) {
		}
		assertTrue(handler.hasMessages(71));
		handler.removeMessages(71);
		assertFalse(handler.hasMessages(71));
	}

	public void testRecycledMessageIsGivenOnce() {
		Message.obtain().recycle();
		assertNotSame(Message.obtain(), Message.obtain());
	}

	public void testGetLooperKeepsTheInterruptState() throws Exception {
		final boolean[] interrupted = new boolean[1];
		Thread caller = new Thread() {
			@Override
			public void run() {
				HandlerThread slow = new HandlerThread("slow") {
					@Override
					public void run() {
						SystemClock.sleep(200);
						super.run();
					}
				};
				slow.start();
				Thread.currentThread().interrupt();
				slow.getLooper();
				interrupted[0] = Thread.interrupted();
				slow.quit();
			}
		};
		caller.start();
		caller.join();
		assertTrue(interrupted[0]);
	}

	private static ResultReceiver copy(ResultReceiver receiver) {
		Parcel parcel = Parcel.obtain();
		receiver.writeToParcel(parcel, 0);
		parcel.setDataPosition(0);
		return ResultReceiver.CREATOR.createFromParcel(parcel);
	}

	private static ResultReceiver receiver(Handler handler, final StringBuffer received) {
		return new ResultReceiver(handler) {
			@Override
			protected void onReceiveResult(int code, Bundle data) {
				received.append(code).append(data.getString("k")).append(Looper.myLooper() == null ? " none" : " " + Thread.currentThread().getName());
			}
		};
	}

	public void testParceledResultReceiverSendsToTheOriginal() throws Exception {
		final StringBuffer received = new StringBuffer();
		Bundle data = new Bundle();
		data.putString("k", "v");
		copy(receiver(null, received)).send(7, data);
		new Condition() {
			@Override
			boolean met() {
				return received.length() > 0;
			}
		}.await();
		assertTrue(received.toString().startsWith("7v"));
		received.setLength(0);
		copy(receiver(handler, received)).send(8, data);
		sync();
		assertEquals("8v handler", received.toString());
	}
}
