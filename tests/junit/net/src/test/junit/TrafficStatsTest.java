package test.junit;

import android.net.TrafficStats;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import junit.framework.TestCase;

public class TrafficStatsTest extends TestCase {
	public void testNewThreadHasNoUid() {
		assertEquals(-1, TrafficStats.getThreadStatsUid());
	}

	public void testTotalsAreCountersOrUnsupported() {
		assertTrue(TrafficStats.getTotalRxBytes() >= TrafficStats.UNSUPPORTED);
		assertTrue(TrafficStats.getTotalTxBytes() >= TrafficStats.UNSUPPORTED);
		TrafficStats.incrementOperationCount(1);
		TrafficStats.incrementOperationCount(7, 2);
	}

	public void testSocketsCanHaveATag() throws Exception {
		InetAddress loopback = InetAddress.getByName("127.0.0.1");
		try (DatagramSocket socket = new DatagramSocket(0, loopback)) {
			TrafficStats.untagDatagramSocket(socket);
			TrafficStats.tagDatagramSocket(socket);
			TrafficStats.untagDatagramSocket(socket);
		}
		try (ServerSocket server = new ServerSocket(0, 1, loopback); Socket socket = new Socket(loopback, server.getLocalPort())) {
			TrafficStats.untagSocket(socket);
			TrafficStats.tagSocket(socket);
			TrafficStats.untagSocket(socket);
		}
	}
}
