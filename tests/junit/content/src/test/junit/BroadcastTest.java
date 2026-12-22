package test.junit;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.test.InstrumentationTestCase;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

public class BroadcastTest extends InstrumentationTestCase {
	private static final String ACTION = "test.junit.BROADCAST";
	private static final String MARKER = "test.junit.MARKER";

	private final List<String> received = Collections.synchronizedList(new ArrayList<String>());
	private final BroadcastReceiver receiver = new BroadcastReceiver() {
		@Override
		public void onReceive(Context context, Intent intent) {
			String data = intent.getData() == null ? "" : " " + intent.getData();
			received.add(intent.getAction() + data + " " + Thread.currentThread().getName() + " " + isInitialStickyBroadcast());
		}
	};

	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	private void register(IntentFilter filter, Handler handler) {
		filter.addAction(MARKER);
		assertNull(context().registerReceiver(receiver, filter, null, handler));
	}

	@Override
	protected void tearDown() throws Exception {
		try {
			context().unregisterReceiver(receiver);
		} catch (IllegalArgumentException notRegistered) {
		}
		super.tearDown();
	}

	public void testBroadcastArrivesLaterOnTheMainThread() throws Exception {
		register(new IntentFilter(ACTION), null);
		final boolean[] early = new boolean[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				context().sendBroadcast(new Intent(ACTION));
				early[0] = !received.isEmpty();
			}
		});
		Wait.forSize(received, 1);
		assertFalse(early[0]);
		assertEquals("[" + ACTION + " main false]", received.toString());
	}

	public void testBroadcastFromAWorkerArrivesOnTheThreadOfTheHandler() throws Exception {
		HandlerThread thread = new HandlerThread("receiver");
		thread.start();
		register(new IntentFilter(ACTION), new Handler(thread.getLooper()));
		context().sendBroadcast(new Intent(ACTION));
		Wait.forSize(received, 1);
		assertEquals("[" + ACTION + " receiver false]", received.toString());
		thread.quitSafely();
	}

	public void testFilterSelectsTheBroadcast() throws Exception {
		register(new IntentFilter(ACTION), null);
		context().sendBroadcast(new Intent(ACTION).addCategory("test.junit.CATEGORY"));
		context().sendBroadcast(new Intent(ACTION, Uri.parse("test:1")));
		context().sendBroadcast(new Intent("test.junit.OTHER"));
		context().sendBroadcast(new Intent(ACTION).setComponent(new ComponentName(context(), "test.junit.NoReceiver")));
		context().sendBroadcast(new Intent(MARKER));
		Wait.forSize(received, 1);
		assertEquals("[" + MARKER + " main false]", received.toString());
	}

	public void testFilterWithASchemeNeedsTheData() throws Exception {
		IntentFilter filter = new IntentFilter(ACTION);
		filter.addDataScheme("test");
		register(filter, null);
		context().sendBroadcast(new Intent(ACTION));
		context().sendBroadcast(new Intent(ACTION, Uri.parse("test:1")));
		Wait.forSize(received, 1);
		assertEquals("[" + ACTION + " test:1 main false]", received.toString());
	}

	public void testUnknownReceiverCannotBeUnregistered() {
		try {
			context().unregisterReceiver(receiver);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testBatteryIsASticky() {
		Intent battery = context().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
		assertEquals(Intent.ACTION_BATTERY_CHANGED, battery.getAction());
	}

	public void testConnectivityIsASticky() throws Exception {
		Intent sticky = context().registerReceiver(receiver, new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));
		assertEquals(ConnectivityManager.CONNECTIVITY_ACTION, sticky.getAction());
		assertEquals("[extraInfo, inetCondition, networkInfo, networkType]", new TreeSet<>(sticky.getExtras().keySet()).toString());
		NetworkInfo info = sticky.getParcelableExtra(ConnectivityManager.EXTRA_NETWORK_INFO);
		assertTrue(info.isConnected());
		assertFalse(sticky.getBooleanExtra(ConnectivityManager.EXTRA_NO_CONNECTIVITY, false));
		Wait.forSize(received, 1);
		assertEquals(ConnectivityManager.CONNECTIVITY_ACTION + " main true", received.get(0));
	}

	public void testMainExecutorPostsToTheMainThread() throws Exception {
		final List<Looper> loopers = Collections.synchronizedList(new ArrayList<Looper>());
		final boolean[] early = new boolean[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				context().getMainExecutor().execute(new Runnable() {
					@Override
					public void run() {
						loopers.add(Looper.myLooper());
					}
				});
				early[0] = !loopers.isEmpty();
			}
		});
		Wait.forSize(loopers, 1);
		assertFalse(early[0]);
		assertSame(Looper.getMainLooper(), loopers.get(0));
	}
}
