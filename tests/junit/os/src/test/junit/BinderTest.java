package test.junit;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.RemoteCallbackList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import junit.framework.TestCase;

public class BinderTest extends TestCase {
	private static class TestInterface implements IInterface {
		final Binder binder = new Binder();

		@Override
		public IBinder asBinder() {
			return binder;
		}
	}

	public void testBindersAreDistinct() {
		Binder first = new Binder();
		Binder second = new Binder();
		List<Binder> list = Arrays.asList(first, second);
		assertFalse(first.equals(second));
		assertEquals(1, list.indexOf(second));
	}

	public void testCallbackListBroadcastsToEachCallbackOnce() {
		RemoteCallbackList<TestInterface> list = new RemoteCallbackList<TestInterface>();
		TestInterface first = new TestInterface();
		TestInterface second = new TestInterface();
		assertTrue(list.register(first, "a"));
		assertTrue(list.register(second, "b"));
		assertTrue(list.register(first, "c"));
		assertEquals(2, list.getRegisteredCallbackCount());
		TreeSet<String> cookies = new TreeSet<String>();
		assertEquals(2, list.beginBroadcast());
		for (int i = 0; i < 2; i++) {
			assertSame(list.getBroadcastCookie(i).equals("b") ? second : first, list.getBroadcastItem(i));
			cookies.add((String)list.getBroadcastCookie(i));
		}
		list.finishBroadcast();
		assertEquals("[b, c]", cookies.toString());
	}

	public void testCallbackListForgetsCallbacks() {
		RemoteCallbackList<TestInterface> list = new RemoteCallbackList<TestInterface>();
		TestInterface callback = new TestInterface();
		list.register(callback);
		assertTrue(list.unregister(callback));
		assertFalse(list.unregister(callback));
		assertEquals(0, list.getRegisteredCallbackCount());
	}

	public void testKilledCallbackListRefusesCallbacks() {
		RemoteCallbackList<TestInterface> list = new RemoteCallbackList<TestInterface>();
		list.register(new TestInterface());
		list.kill();
		assertFalse(list.register(new TestInterface()));
		assertEquals(0, list.getRegisteredCallbackCount());
	}
}
