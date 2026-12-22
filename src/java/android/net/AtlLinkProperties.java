package android.net;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;

/** Reads the link properties of the default route of the TV. */
final class AtlLinkProperties {
	private static final int RTF_GATEWAY = 0x2;
	private static final int RTF_REJECT = 0x200;

	private AtlLinkProperties() {}

	static LinkProperties read() {
		LinkProperties properties = new LinkProperties();
		List<String[]> v4 = rows("/proc/net/route", true);
		List<String[]> v6 = rows("/proc/net/ipv6_route", false);
		String iface = null;
		long metric = Long.MAX_VALUE;
		for (String[] row : v4) {
			if (row[1].equals("00000000") && row[7].equals("00000000") && Long.parseLong(row[6]) < metric) {
				iface = row[0];
				metric = Long.parseLong(row[6]);
			}
		}
		if (iface == null)
			return properties;
		properties.setInterfaceName(iface);
		readResolver(properties);
		readAddresses(properties);
		properties.setHttpProxy(ConnectivityManager.systemProxy());
		for (String[] row : v4) {
			if (!row[0].equals(iface))
				continue;
			int flags = Integer.parseInt(row[3], 16);
			InetAddress gateway = (flags & RTF_GATEWAY) != 0 ? address(reverse(row[2])) : null;
			properties.addRoute(new RouteInfo(new IpPrefix(reverse(row[1]), Integer.bitCount((int) Long.parseLong(row[7], 16))), gateway, iface,
			                                    (flags & RTF_REJECT) != 0 ? RouteInfo.RTN_UNREACHABLE : RouteInfo.RTN_UNICAST));
		}
		for (String[] row : v6) {
			if (!row[9].equals(iface))
				continue;
			int flags = (int) Long.parseLong(row[8], 16);
			if ((flags & RTF_REJECT) != 0)
				continue;
			InetAddress gateway = (flags & RTF_GATEWAY) != 0 ? address(hex(row[4])) : null;
			properties.addRoute(new RouteInfo(new IpPrefix(hex(row[0]), Integer.parseInt(row[1], 16)), gateway, iface, RouteInfo.RTN_UNICAST));
		}
		return properties;
	}

	private static List<String[]> rows(String path, boolean header) {
		List<String[]> rows = new ArrayList<>();
		try (BufferedReader reader = new BufferedReader(new FileReader(path))) {
			String line = header ? reader.readLine() : null;
			while ((line = reader.readLine()) != null) {
				String[] row = line.trim().split("\\s+");
				if (row.length >= (header ? 8 : 10))
					rows.add(row);
			}
		} catch (IOException e) {
		}
		return rows;
	}

	private static byte[] hex(String text) {
		byte[] raw = new byte[text.length() / 2];
		for (int i = 0; i < raw.length; i++)
			raw[i] = (byte) Integer.parseInt(text.substring(2 * i, 2 * i + 2), 16);
		return raw;
	}

	private static byte[] reverse(String text) {
		byte[] raw = hex(text);
		for (int i = 0; i < raw.length / 2; i++) {
			byte b = raw[i];
			raw[i] = raw[raw.length - 1 - i];
			raw[raw.length - 1 - i] = b;
		}
		return raw;
	}

	private static InetAddress address(byte[] raw) {
		try {
			return InetAddress.getByAddress(raw);
		} catch (UnknownHostException e) {
			return null;
		}
	}

	private static void readAddresses(LinkProperties properties) {
		try {
			java.net.NetworkInterface iface = java.net.NetworkInterface.getByName(properties.getInterfaceName());
			if (iface == null)
				return;
			for (java.net.InterfaceAddress address : iface.getInterfaceAddresses())
				properties.addLinkAddress(new LinkAddress(address.getAddress(), address.getNetworkPrefixLength()));
		} catch (IOException | IllegalArgumentException e) {
		}
	}

	// The resolver of the TV, which libc of the app uses too.
	private static void readResolver(LinkProperties properties) {
		try (BufferedReader reader = new BufferedReader(new FileReader("/etc/resolv.conf"))) {
			String line;
			while ((line = reader.readLine()) != null) {
				String[] words = line.trim().split("\\s+");
				if (words.length < 2 || words[0].startsWith("#"))
					continue;
				if (words[0].equals("nameserver")) {
					// A numeric address, so getByName does not look up a name.
					if (words[1].matches("[0-9a-fA-F.:%]+")) {
						try {
							properties.addDnsServer(InetAddress.getByName(words[1]));
						} catch (UnknownHostException e) {
						}
					}
				} else if (words[0].equals("search") || words[0].equals("domain")) {
					StringBuilder list = new StringBuilder();
					for (int i = 1; i < words.length; i++)
						list.append(i > 1 ? " " : "").append(words[i]);
					properties.setDomains(list.toString());
				}
			}
		} catch (IOException e) {
		}
	}
}
