package test.junit;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Application;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.test.InstrumentationTestCase;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class ComponentCallbacksTest extends InstrumentationTestCase {
	private static final String EVENT = "test.junit.TRIM";

	private final List<String> events = Collections.synchronizedList(new ArrayList<String>());

	private static void report(Context context, String event) {
		context.sendBroadcast(new Intent(EVENT).setPackage(context.getPackageName()).putExtra("event", event));
	}

	// An instrumented process never goes to the background, so these two components have their own process.
	public static class TestActivity extends Activity {
		private final Callbacks callbacks = new Callbacks() {
			@Override
			public void onTrimMemory(int level) {
				report(getApplicationContext(), "application " + level);
				getApplicationContext().unregisterComponentCallbacks(this);
			}
		};

		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			getApplicationContext().registerComponentCallbacks(callbacks);
			startService(new Intent(this, TestService.class));
		}

		@Override
		protected void onResume() {
			super.onResume();
			new Handler().post(new Runnable() {
				@Override
				public void run() {
					finish();
				}
			});
		}
	}

	public static class TestService extends Service {
		@Override
		public void onTrimMemory(int level) {
			report(this, "service " + level);
			stopSelf();
		}

		@Override
		public IBinder onBind(Intent intent) {
			return null;
		}
	}

	private static class Callbacks implements ComponentCallbacks2 {
		@Override
		public void onTrimMemory(int level) {
		}

		@Override
		public void onLowMemory() {
		}

		@Override
		public void onConfigurationChanged(Configuration configuration) {
		}
	}

	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	public void testApplicationForwardsTheCallbacks() {
		Application application = (Application)context().getApplicationContext();
		Callbacks callbacks = new Callbacks() {
			@Override
			public void onTrimMemory(int level) {
				events.add("trim " + level);
			}

			@Override
			public void onLowMemory() {
				events.add("low memory");
			}
		};
		application.registerComponentCallbacks(callbacks);
		application.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW);
		application.onLowMemory();
		application.unregisterComponentCallbacks(callbacks);
		application.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW);
		assertEquals("[trim 10, low memory]", events.toString());
	}

	public void testHiddenUiTrimsTheApplicationAndTheService() throws Exception {
		BroadcastReceiver receiver = new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				events.add(intent.getStringExtra("event"));
			}
		};
		context().registerReceiver(receiver, new IntentFilter(EVENT));
		try {
			context().startActivity(new Intent(context(), TestActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
			Wait.forSize(events, 2);
			Collections.sort(events);
			assertEquals("[application 20, service 20]", events.toString());
		} finally {
			context().unregisterReceiver(receiver);
		}
	}

	public void testMemoryInfoIsConsistent() {
		ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
		((ActivityManager)context().getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(info);
		assertTrue(info.totalMem > 0);
		assertTrue(info.availMem > 0);
		assertTrue(info.availMem <= info.totalMem);
		assertTrue(info.threshold > 0);
	}
}
