package test.junit;

import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.IBinder;
import android.os.Looper;
import android.test.InstrumentationTestCase;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

public class ServiceConnectionTest extends InstrumentationTestCase {
	private static final long LIMIT_MS = 10000;
	private static final Binder BINDER = new Binder();
	private static final List<String> services = new ArrayList<>();
	private static final Semaphore marker = new Semaphore(0);
	private static PlainService instance;

	// Android sends service calls and connection callbacks over two ways, so each has its own list.
	private final List<String> connections = new ArrayList<>();

	private static void add(List<String> list, String event) {
		assertSame(Looper.getMainLooper(), Looper.myLooper());
		synchronized (list) {
			list.add(event);
			list.notifyAll();
		}
	}

	private static String action(Intent intent) {
		return intent.getAction() == null ? "" : " " + intent.getAction();
	}

	public static class PlainService extends Service {
		@Override
		public void onCreate() {
			add(services, "create");
			instance = this;
		}

		@Override
		public int onStartCommand(Intent intent, int flags, int startId) {
			add(services, "start" + action(intent));
			return START_NOT_STICKY;
		}

		@Override
		public IBinder onBind(Intent intent) {
			add(services, "bind" + action(intent));
			return BINDER;
		}

		@Override
		public boolean onUnbind(Intent intent) {
			add(services, "unbind" + action(intent));
			return false;
		}

		@Override
		public void onRebind(Intent intent) {
			add(services, "rebind" + action(intent));
		}

		@Override
		public void onDestroy() {
			add(services, "destroy");
		}
	}

	public static class RebindService extends PlainService {
		@Override
		public boolean onUnbind(Intent intent) {
			super.onUnbind(intent);
			return true;
		}
	}

	public static class NullService extends PlainService {
		@Override
		public IBinder onBind(Intent intent) {
			super.onBind(intent);
			return null;
		}
	}

	public static class MarkerService extends Service {
		@Override
		public int onStartCommand(Intent intent, int flags, int startId) {
			marker.release();
			return START_NOT_STICKY;
		}

		@Override
		public IBinder onBind(Intent intent) {
			return null;
		}
	}

	private class Connection implements ServiceConnection {
		private final String name;

		Connection(String name) {
			this.name = name;
		}

		@Override
		public void onServiceConnected(ComponentName component, IBinder binder) {
			add(connections, name + (binder == BINDER ? " connected" : " wrong binder"));
		}

		@Override
		public void onServiceDisconnected(ComponentName component) {
			add(connections, name + " disconnected");
		}

		@Override
		public void onNullBinding(ComponentName component) {
			add(connections, name + " null");
		}

		@Override
		public void onBindingDied(ComponentName component) {
			add(connections, name + " died");
		}
	}

	private final Connection a = new Connection("a");
	private final Connection b = new Connection("b");
	private final List<Connection> bound = new ArrayList<>();

	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	private Intent intent(Class<?> service) {
		return new Intent(context(), service);
	}

	private void bind(Connection connection, Intent intent, int flags) {
		assertTrue(context().bindService(intent, connection, flags));
		bound.add(connection);
	}

	private void unbind(Connection connection) {
		context().unbindService(connection);
		bound.removeAll(Collections.singleton(connection));
	}

	private static List<String> take(List<String> list, int size) throws Exception {
		long end = System.nanoTime() + LIMIT_MS * 1000000;
		synchronized (list) {
			while (list.size() < size && System.nanoTime() < end)
				list.wait(100);
		}
		return list;
	}

	private void assertEvents(String expectedServices, String expectedConnections) throws Exception {
		take(services, expectedServices.isEmpty() ? 0 : expectedServices.split(",").length);
		take(connections, expectedConnections.isEmpty() ? 0 : expectedConnections.split(",").length);
		for (int i = 0; i < 2; i++) {
			context().startService(intent(MarkerService.class));
			assertTrue(marker.tryAcquire(LIMIT_MS, TimeUnit.MILLISECONDS));
		}
		synchronized (services) {
			assertEquals("[" + expectedServices + "]", services.toString());
			services.clear();
		}
		synchronized (connections) {
			assertEquals("[" + expectedConnections + "]", connections.toString());
			connections.clear();
		}
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		services.clear();
	}

	@Override
	protected void tearDown() throws Exception {
		for (Connection connection : new ArrayList<>(bound))
			if (bound.contains(connection))
				unbind(connection);
		Class<?>[] classes = {PlainService.class, RebindService.class, NullService.class};
		for (Class<?> service : classes)
			context().stopService(intent(service));
		for (int i = 0; i < 2; i++) {
			context().startService(intent(MarkerService.class));
			assertTrue(marker.tryAcquire(LIMIT_MS, TimeUnit.MILLISECONDS));
		}
		context().stopService(intent(MarkerService.class));
		super.tearDown();
	}

	public void testStopDestroysAStartedService() throws Exception {
		assertFalse(context().stopService(intent(PlainService.class)));
		context().startService(intent(PlainService.class));
		assertTrue(context().stopService(intent(PlainService.class)));
		assertFalse(context().stopService(intent(PlainService.class)));
		assertEvents("create, start, destroy", "");
	}

	public void testStartAfterStopMakesANewInstance() throws Exception {
		context().startService(intent(PlainService.class));
		assertEvents("create, start", "");
		PlainService old = instance;
		context().stopService(intent(PlainService.class));
		context().startService(intent(PlainService.class).setAction("again"));
		assertEvents("destroy, create, start again", "");
		assertNotSame(old, instance);
		assertFalse(old.stopSelfResult(1));
		assertEvents("", "");
		assertTrue(instance.stopSelfResult(1));
		assertEvents("destroy", "");
	}

	public void testStopOfAWorkerDoesNotWaitForTheMainThread() throws Exception {
		context().startService(intent(PlainService.class));
		assertEvents("create, start", "");
		final String[] atReturn = new String[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				Thread worker = new Thread() {
					@Override
					public void run() {
						boolean stopped = context().stopService(intent(PlainService.class));
						atReturn[0] = stopped + " " + services;
					}
				};
				worker.start();
				try {
					worker.join(LIMIT_MS);
				} catch (InterruptedException e) {
					throw new AssertionError(e);
				}
			}
		});
		assertEquals("true []", atReturn[0]);
		assertEvents("destroy", "");
	}

	public void testBoundServiceLivesUntilTheLastUnbind() throws Exception {
		context().startService(intent(PlainService.class));
		bind(a, intent(PlainService.class), Context.BIND_AUTO_CREATE);
		assertEvents("create, start, bind", "a connected");
		assertTrue(context().stopService(intent(PlainService.class)));
		assertEvents("", "");
		unbind(a);
		assertEvents("unbind, destroy", "");
	}

	public void testTwoConnectionsShareOneBind() throws Exception {
		bind(a, intent(PlainService.class), Context.BIND_AUTO_CREATE);
		assertEvents("create, bind", "a connected");
		bind(b, intent(PlainService.class), Context.BIND_AUTO_CREATE);
		assertEvents("", "b connected");
		unbind(a);
		assertEvents("", "");
		unbind(b);
		assertEvents("unbind, destroy", "");
	}

	public void testServiceCanAskForARebind() throws Exception {
		Intent first = intent(RebindService.class).setAction("first");
		context().startService(intent(RebindService.class));
		bind(a, first, Context.BIND_AUTO_CREATE);
		assertEvents("create, start, bind first", "a connected");
		unbind(a);
		assertEvents("unbind first", "");
		bind(a, first, Context.BIND_AUTO_CREATE);
		assertEvents("rebind first", "a connected");
		bind(b, intent(RebindService.class).setAction("second"), Context.BIND_AUTO_CREATE);
		assertEvents("bind second", "b connected");
	}

	public void testSecondConnectionKeepsTheBinding() throws Exception {
		bind(a, intent(PlainService.class), Context.BIND_AUTO_CREATE);
		assertEvents("create, bind", "a connected");
		bind(b, intent(PlainService.class), Context.BIND_AUTO_CREATE);
		assertEvents("", "b connected");
		unbind(b);
		assertEvents("", "");
		unbind(a);
		assertEvents("unbind, destroy", "");
	}

	public void testSameConnectionBindsOnce() throws Exception {
		bind(a, intent(PlainService.class), Context.BIND_AUTO_CREATE);
		bind(a, intent(PlainService.class), Context.BIND_AUTO_CREATE);
		assertEvents("create, bind", "a connected");
		unbind(a);
		assertEvents("unbind, destroy", "");
	}

	public void testUnbindAtOnceGivesNoConnection() throws Exception {
		bind(a, intent(PlainService.class), Context.BIND_AUTO_CREATE);
		unbind(a);
		assertEvents("create, bind, unbind, destroy", "");
	}

	public void testBindWithoutCreateWaitsForTheStart() throws Exception {
		bind(a, intent(PlainService.class), 0);
		assertEvents("", "");
		context().startService(intent(PlainService.class));
		assertEvents("create, bind, start", "a connected");
		context().stopService(intent(PlainService.class));
		assertEvents("unbind, destroy", "a disconnected, a died");
		context().startService(intent(PlainService.class));
		assertEvents("create, start", "");
	}

	public void testUnbindAfterStopGivesNoCallback() throws Exception {
		bind(a, intent(PlainService.class), 0);
		context().startService(intent(PlainService.class));
		assertEvents("create, bind, start", "a connected");
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				context().stopService(intent(PlainService.class));
				unbind(a);
			}
		});
		assertEvents("unbind, destroy", "");
	}

	public void testNullBindingHasItsOwnCallback() throws Exception {
		bind(a, intent(NullService.class), Context.BIND_AUTO_CREATE);
		assertEvents("create, bind", "a null");
		unbind(a);
		assertEvents("unbind, destroy", "");
		bind(a, intent(NullService.class), 0);
		context().startService(intent(NullService.class));
		assertEvents("create, bind, start", "a null");
		context().stopService(intent(NullService.class));
		assertEvents("unbind, destroy", "a died");
	}
}
