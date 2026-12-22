package android.net;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.net.DatagramSocket;
import java.net.Socket;

public class TrafficStats {
	// Columns of /proc/net/dev after the name
	private static final int RX_BYTES = 0;
	private static final int TX_BYTES = 8;

	public static void setThreadStatsTag(int dummy) {}

	public static int getThreadStatsTag() {
		return 0;
	}

	public static void clearThreadStatsTag() {}

	public static long getUidRxBytes(int uid) {
		return -1;
	}

	public static long getUidTxBytes(int uid) {
		return -1;
	}

	public static final int UNSUPPORTED = -1;

	public static int getThreadStatsUid() {
		return -1;
	}

	public static long getTotalRxBytes() {
		return readBytes(null, RX_BYTES);
	}

	public static long getTotalTxBytes() {
		return readBytes(null, TX_BYTES);
	}

	public static long getRxBytes(String iface) {
		return readBytes(iface, RX_BYTES);
	}

	public static long getTxBytes(String iface) {
		return readBytes(iface, TX_BYTES);
	}

	/** The sum of all interfaces without the loopback interface if {@code iface} is null. */
	private static long readBytes(String iface, int column) {
		long sum = UNSUPPORTED;
		try (BufferedReader reader = new BufferedReader(new FileReader("/proc/net/dev"))) {
			String line;
			while ((line = reader.readLine()) != null) {
				int colon = line.indexOf(':');
				if (colon < 0)
					continue;
				String name = line.substring(0, colon).trim();
				if (iface == null ? name.equals("lo") : !name.equals(iface))
					continue;
				String[] values = line.substring(colon + 1).trim().split("\\s+");
				sum = Math.max(sum, 0) + Long.parseLong(values[column]);
			}
		} catch (IOException | NumberFormatException | ArrayIndexOutOfBoundsException e) {
			return UNSUPPORTED;
		}
		return sum;
	}

	public static void incrementOperationCount(int operationCount) {}

	public static void incrementOperationCount(int tag, int operationCount) {}

	public static void tagSocket(Socket socket) {}

	public static void untagSocket(Socket socket) {}

	public static void tagDatagramSocket(DatagramSocket socket) {}

	public static void untagDatagramSocket(DatagramSocket socket) {}
}
