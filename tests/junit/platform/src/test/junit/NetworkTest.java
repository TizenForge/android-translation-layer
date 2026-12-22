package test.junit;

import android.net.Network;
import android.test.AndroidTestCase;

public class NetworkTest extends AndroidTestCase {
	private static void assertRefused(long handle, String message) {
		try {
			Network.fromNetworkHandle(handle);
			fail();
		} catch (IllegalArgumentException expected) {
			assertEquals(message, expected.getMessage());
		}
	}

	public void testHandleGivesTheSameNetwork() {
		long handle = 100L << 32 | 0xcafed00dL;
		Network network = Network.fromNetworkHandle(handle);
		assertEquals("100", network.toString());
		assertEquals(handle, network.getNetworkHandle());
		assertEquals(network, Network.fromNetworkHandle(handle));
	}

	public void testWrongHandleIsRefused() {
		assertRefused(0, "Network.fromNetworkHandle refusing to instantiate NETID_UNSET Network.");
		assertRefused(12345, "Value passed to fromNetworkHandle() is not a network handle.");
	}
}
