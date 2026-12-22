package test.junit;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.test.InstrumentationTestCase;

public class ConnectivityManagerTest extends InstrumentationTestCase {
	private ConnectivityManager manager() {
		return (ConnectivityManager) getInstrumentation().getTargetContext().getSystemService(Context.CONNECTIVITY_SERVICE);
	}

	public void testAddAndRemoveDefaultNetworkActiveListener() {
		ConnectivityManager manager = manager();
		ConnectivityManager.OnNetworkActiveListener listener = new ConnectivityManager.OnNetworkActiveListener() {
			@Override
			public void onNetworkActive() {}
		};
		manager.addDefaultNetworkActiveListener(listener);
		manager.removeDefaultNetworkActiveListener(listener);
	}

	public void testRemoveAnUnknownListenerThrows() {
		try {
			manager().removeDefaultNetworkActiveListener(new ConnectivityManager.OnNetworkActiveListener() {
				@Override
				public void onNetworkActive() {}
			});
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testNewCapabilitiesHaveNoTransportInfo() {
		assertNull(new NetworkCapabilities().getTransportInfo());
	}
}
