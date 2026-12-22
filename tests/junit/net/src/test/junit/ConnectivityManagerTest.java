package test.junit;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.NetworkRequest;
import android.os.Handler;
import android.os.Looper;
import android.test.InstrumentationTestCase;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ConnectivityManagerTest extends InstrumentationTestCase {
	private static final long LIMIT_MS = 10000;
	private static final String ALL_EVENTS = "[available, capabilities, link properties, blocked false]";

	private ConnectivityManager manager;
	private Network active;

	private class Recorder extends ConnectivityManager.NetworkCallback {
		private final List<String> events = new ArrayList<>();
		private Thread thread;

		private synchronized void add(Network network, String event) {
			thread = Thread.currentThread();
			events.add(active.equals(network) ? event : event + " of another network");
			notifyAll();
		}

		@Override
		public void onAvailable(Network network) {
			add(network, "available");
		}

		@Override
		public void onCapabilitiesChanged(Network network, NetworkCapabilities capabilities) {
			add(network, capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ? "capabilities" : "no internet");
		}

		@Override
		public void onLinkPropertiesChanged(Network network, LinkProperties properties) {
			add(network, properties == null ? "no link properties" : "link properties");
		}

		@Override
		public void onBlockedStatusChanged(Network network, boolean blocked) {
			add(network, "blocked " + blocked);
		}

		synchronized List<String> first(int count) throws InterruptedException {
			long end = System.nanoTime() + LIMIT_MS * 1000000;
			while (events.size() < count && System.nanoTime() < end)
				wait(100);
			return new ArrayList<>(events.subList(0, Math.min(count, events.size())));
		}

		synchronized int count() {
			return events.size();
		}
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		manager = (ConnectivityManager)getInstrumentation().getTargetContext().getSystemService(Context.CONNECTIVITY_SERVICE);
		active = manager.getActiveNetwork();
		assertNotNull(active);
	}

	private static NetworkRequest internet() {
		return new NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build();
	}

	public void testActiveNetworkInfoIsConnected() {
		NetworkInfo info = manager.getActiveNetworkInfo();
		assertTrue(info.isConnected());
		assertTrue(info.isConnectedOrConnecting());
		assertTrue(info.isAvailable());
		assertFalse(info.isRoaming());
		assertFalse(info.isFailover());
		assertEquals(NetworkInfo.State.CONNECTED, info.getState());
		assertEquals(NetworkInfo.DetailedState.CONNECTED, info.getDetailedState());
		assertEquals(info.getType() == ConnectivityManager.TYPE_WIFI ? "WIFI" : "ETHERNET", info.getTypeName());
		assertEquals(-1, info.getSubtype());
		assertEquals("", info.getSubtypeName());
	}

	public void testActiveNetworkIsOneOfAllNetworks() {
		assertTrue(Arrays.asList(manager.getAllNetworks()).contains(active));
		assertEquals(manager.getActiveNetworkInfo().getType(), manager.getNetworkInfo(active).getType());
	}

	public void testCapabilitiesOfTheActiveNetwork() {
		NetworkCapabilities capabilities = manager.getNetworkCapabilities(active);
		int[] expected = {
			NetworkCapabilities.NET_CAPABILITY_INTERNET, NetworkCapabilities.NET_CAPABILITY_NOT_METERED,
			NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED, NetworkCapabilities.NET_CAPABILITY_TRUSTED,
			NetworkCapabilities.NET_CAPABILITY_NOT_VPN, NetworkCapabilities.NET_CAPABILITY_VALIDATED,
			NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING, NetworkCapabilities.NET_CAPABILITY_FOREGROUND,
			NetworkCapabilities.NET_CAPABILITY_NOT_CONGESTED, NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED,
		};
		for (int capability : expected)
			assertTrue("capability " + capability, capabilities.hasCapability(capability));
		int[] unexpected = {
			NetworkCapabilities.NET_CAPABILITY_MMS, NetworkCapabilities.NET_CAPABILITY_IMS,
			NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL,
		};
		for (int capability : unexpected)
			assertFalse("capability " + capability, capabilities.hasCapability(capability));
	}

	public void testNetworkHasTheTransportOfItsType() {
		boolean wifi = manager.getActiveNetworkInfo().getType() == ConnectivityManager.TYPE_WIFI;
		int expected = wifi ? NetworkCapabilities.TRANSPORT_WIFI : NetworkCapabilities.TRANSPORT_ETHERNET;
		NetworkCapabilities capabilities = manager.getNetworkCapabilities(active);
		for (int transport = NetworkCapabilities.TRANSPORT_CELLULAR; transport <= NetworkCapabilities.TRANSPORT_LOWPAN; transport++)
			assertEquals("transport " + transport, transport == expected, capabilities.hasTransport(transport));
	}

	private void assertAllEvents(Recorder recorder, String thread) throws Exception {
		try {
			assertEquals(ALL_EVENTS, recorder.first(4).toString());
			assertEquals(thread, recorder.thread.getName());
		} finally {
			manager.unregisterNetworkCallback(recorder);
		}
	}

	public void testCallbackGetsTheStateOfTheNetwork() throws Exception {
		Recorder recorder = new Recorder();
		manager.registerDefaultNetworkCallback(recorder);
		assertAllEvents(recorder, "ConnectivityThread");
		recorder = new Recorder();
		manager.registerNetworkCallback(internet(), recorder);
		assertAllEvents(recorder, "ConnectivityThread");
		recorder = new Recorder();
		manager.requestNetwork(internet(), recorder);
		assertAllEvents(recorder, "ConnectivityThread");
	}

	public void testCallbackRunsOnTheThreadOfItsHandler() throws Exception {
		Recorder recorder = new Recorder();
		manager.registerNetworkCallback(internet(), recorder, new Handler(Looper.getMainLooper()));
		assertAllEvents(recorder, "main");
	}

	public void testCallbackCanRegisterTwice() throws Exception {
		Recorder recorder = new Recorder();
		manager.registerDefaultNetworkCallback(recorder);
		manager.registerDefaultNetworkCallback(recorder);
		assertEquals(8, recorder.first(8).size());
		manager.unregisterNetworkCallback(recorder);
	}

	public void testUnregisteredCallbackGetsNothing() throws Exception {
		final Recorder dropped = new Recorder();
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				manager.registerNetworkCallback(internet(), dropped, new Handler(Looper.getMainLooper()));
				manager.unregisterNetworkCallback(dropped);
			}
		});
		Recorder later = new Recorder();
		manager.registerNetworkCallback(internet(), later, new Handler(Looper.getMainLooper()));
		assertAllEvents(later, "main");
		assertEquals(0, dropped.count());
		manager.unregisterNetworkCallback(dropped);
	}

	public void testUnknownCallbackCannotUnregister() {
		try {
			manager.unregisterNetworkCallback(new Recorder());
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}
}
