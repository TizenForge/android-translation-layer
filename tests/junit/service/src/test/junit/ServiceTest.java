package test.junit;

import android.app.ActivityManager;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Process;
import android.test.InstrumentationTestCase;
import java.util.List;

public class ServiceTest extends InstrumentationTestCase {
	static final EventLog log = new EventLog();

	public static class StartedService extends Service {
		static StartedService instance;

		@Override
		public void onCreate() {
			super.onCreate();
			instance = this;
			log.add("create");
		}

		@Override
		public IBinder onBind(Intent intent) {
			return null;
		}

		@Override
		public int onStartCommand(Intent intent, int flags, int startId) {
			log.add("start:" + flags + ":" + startId);
			return START_NOT_STICKY;
		}

		@Override
		public void onDestroy() {
			log.add("destroy");
			super.onDestroy();
		}
	}

	public static class UnboundService extends Service {
		@Override
		public IBinder onBind(Intent intent) {
			log.add("onBind");
			return null;
		}
	}

	private Context context;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		log.clear();
	}

	@Override
	protected void tearDown() throws Exception {
		context.stopService(new Intent(context, StartedService.class));
		getInstrumentation().waitForIdleSync();
		super.tearDown();
	}

	private void start() {
		assertEquals(StartedService.class.getName(), context.startService(new Intent(context, StartedService.class)).getClassName());
	}

	public void testOnlyTheLastStartIdStopsTheService() {
		start();
		start();
		start();
		log.await("create,start:0:1,start:0:2,start:0:3");
		assertFalse(StartedService.instance.stopSelfResult(1));
		assertFalse(StartedService.instance.stopSelfResult(2));
		assertTrue(StartedService.instance.stopSelfResult(3));
		log.await("create,start:0:1,start:0:2,start:0:3,destroy");
	}

	public void testStartIdsBeginAgainAfterAStop() {
		start();
		start();
		log.await("create,start:0:1,start:0:2");
		StartedService.instance.stopSelf();
		log.await("create,start:0:1,start:0:2,destroy");
		log.clear();
		start();
		log.await("create,start:0:1");
	}

	public void testStopServiceTellsIfItRan() {
		assertFalse(context.stopService(new Intent(context, StartedService.class)));
		start();
		log.await("create,start:0:1");
		assertTrue(context.stopService(new Intent(context, StartedService.class)));
		log.await("create,start:0:1,destroy");
	}

	public void testNullBinderCallsOnNullBinding() {
		ServiceConnection connection = new ServiceConnection() {
			@Override
			public void onServiceConnected(ComponentName name, IBinder service) {
				log.add("connected");
			}

			@Override
			public void onServiceDisconnected(ComponentName name) {
				log.add("disconnected");
			}

			@Override
			public void onNullBinding(ComponentName name) {
				log.add("null:" + name.getClassName());
			}
		};
		assertTrue(context.bindService(new Intent(context, UnboundService.class), connection, Context.BIND_AUTO_CREATE));
		log.await("onBind,null:" + UnboundService.class.getName());
		context.unbindService(connection);
	}

	public void testStartedServiceIsInTheRunningServices() {
		start();
		log.await("create,start:0:1");
		ActivityManager manager = (ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
		List<ActivityManager.RunningServiceInfo> services = manager.getRunningServices(10);
		assertEquals(1, services.size());
		ActivityManager.RunningServiceInfo info = services.get(0);
		assertEquals(new ComponentName(context, StartedService.class), info.service);
		assertEquals(context.getPackageName(), info.process);
		assertEquals(Process.myPid(), info.pid);
		assertEquals(Process.myUid(), info.uid);
		assertTrue(info.started);
		assertFalse(info.foreground);
		assertTrue(info.activeSince > 0);
	}
}
