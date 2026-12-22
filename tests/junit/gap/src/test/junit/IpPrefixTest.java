package test.junit;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.IpPrefix;
import android.net.RouteInfo;
import android.test.InstrumentationTestCase;
import java.net.InetAddress;

public class IpPrefixTest extends InstrumentationTestCase {
	private RouteInfo route(boolean isDefault) {
		ConnectivityManager manager = (ConnectivityManager) getInstrumentation().getTargetContext().getSystemService(Context.CONNECTIVITY_SERVICE);
		for (RouteInfo route : manager.getLinkProperties(manager.getActiveNetwork()).getRoutes())
			if (route.getDestination().getRawAddress().length == 4 && route.isDefaultRoute() == isDefault && route.hasGateway() == isDefault)
				return route;
		return null;
	}

	public void testZeroLengthContainsEveryIpv4Address() throws Exception {
		IpPrefix prefix = route(true).getDestination();
		assertEquals(0, prefix.getPrefixLength());
		assertEquals(InetAddress.getByName("0.0.0.0"), prefix.getAddress());
		assertTrue(prefix.contains(InetAddress.getByName("8.8.8.8")));
		assertFalse(prefix.contains(InetAddress.getByName("2001:db8::1")));
		assertEquals("0.0.0.0/0", prefix.toString());
	}

	public void testLinkPrefixContainsTheGatewayOnly() throws Exception {
		IpPrefix prefix = route(false).getDestination();
		InetAddress gateway = route(true).getGateway();
		assertTrue(prefix.contains(gateway));
		byte[] raw = gateway.getAddress();
		raw[0] = (byte) (raw[0] ^ 0x80);
		assertFalse(prefix.contains(InetAddress.getByAddress(raw)));
	}

	public void testHostBitsAreZero() {
		IpPrefix prefix = route(false).getDestination();
		byte[] raw = prefix.getRawAddress();
		int length = prefix.getPrefixLength();
		for (int bit = length; bit < 32; bit++)
			assertEquals(0, raw[bit / 8] & (0x80 >> (bit % 8)));
		assertEquals(prefix.getAddress().getHostAddress() + "/" + length, prefix.toString());
	}

	public void testEquality() {
		IpPrefix a = route(false).getDestination();
		IpPrefix b = route(false).getDestination();
		assertEquals(a, b);
		assertEquals(a.hashCode(), b.hashCode());
		assertFalse(a.equals(route(true).getDestination()));
	}

	public void testRawAddressIsACopy() {
		IpPrefix prefix = route(false).getDestination();
		byte[] raw = prefix.getRawAddress();
		raw[0] = (byte) ~raw[0];
		assertFalse(raw[0] == prefix.getRawAddress()[0]);
	}
}
