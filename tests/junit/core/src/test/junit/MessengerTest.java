package test.junit;

import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Message;
import android.os.Messenger;
import android.os.Parcel;
import android.os.RemoteException;

import junit.framework.TestCase;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public class MessengerTest extends TestCase {
	private final LinkedBlockingQueue<Integer> received = new LinkedBlockingQueue<Integer>();
	private HandlerThread thread;
	private Messenger messenger;

	@Override
	protected void setUp() {
		thread = new HandlerThread("messenger");
		thread.start();
		messenger = new Messenger(new Handler(thread.getLooper()) {
			@Override
			public void handleMessage(Message message) {
				received.add(message.what);
			}
		});
	}

	@Override
	protected void tearDown() {
		thread.quit();
	}

	private void assertDelivers(Messenger copy, int what) throws RemoteException, InterruptedException {
		assertEquals(messenger, copy);
		copy.send(Message.obtain(null, what));
		assertEquals(Integer.valueOf(what), received.poll(10, TimeUnit.SECONDS));
	}

	public void testMessengerFromAParcelSendsToTheHandler() throws Exception {
		Parcel parcel = Parcel.obtain();
		parcel.writeParcelable(messenger, 0);
		parcel.setDataPosition(0);
		Messenger copy = parcel.readParcelable(Messenger.class.getClassLoader());
		parcel.recycle();
		assertDelivers(copy, 42);
	}

	public void testMessengerFromABundleSendsToTheHandler() throws Exception {
		Bundle bundle = new Bundle();
		bundle.putParcelable("messenger", messenger);
		Parcel parcel = Parcel.obtain();
		parcel.writeBundle(bundle);
		parcel.setDataPosition(0);
		Messenger copy = parcel.readBundle(getClass().getClassLoader()).getParcelable("messenger");
		parcel.recycle();
		assertDelivers(copy, 43);
	}
}
