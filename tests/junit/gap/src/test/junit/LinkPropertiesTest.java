package test.junit;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.RouteInfo;
import android.test.InstrumentationTestCase;
import java.net.InetAddress;

public class LinkPropertiesTest extends InstrumentationTestCase {
	private LinkProperties active() {
		ConnectivityManager manager = (ConnectivityManager) getInstrumentation().getTargetContext().getSystemService(Context.CONNECTIVITY_SERVICE);
		Network network = manager.getActiveNetwork();
		assertNotNull(network);
		return manager.getLinkProperties(network);
	}

	private RouteInfo defaultRoute(LinkProperties properties) {
		for (RouteInfo route : properties.getRoutes())
			if (route.isDefaultRoute() && route.getDestination().getAddress().getAddress().length == 4)
				return route;
		return null;
	}

	public void testActiveNetworkHasLinkProperties() {
		LinkProperties properties = active();
		assertNotNull(properties);
		assertNotNull(properties.getInterfaceName());
		assertFalse(properties.getRoutes().isEmpty());
	}

	public void testDefaultRouteHasAGateway() throws Exception {
		RouteInfo route = defaultRoute(active());
		assertNotNull(route);
		assertTrue(route.hasGateway());
		assertEquals(0, route.getDestination().getPrefixLength());
		assertTrue(route.matches(InetAddress.getByName("8.8.8.8")));
		assertNotNull(route.getInterface());
	}

	public void testGatewayIsOnALinkRoute() {
		LinkProperties properties = active();
		InetAddress gateway = defaultRoute(properties).getGateway();
		boolean found = false;
		for (RouteInfo route : properties.getRoutes())
			if (!route.hasGateway() && route.getDestination().getPrefixLength() > 0 && route.matches(gateway))
				found = true;
		assertTrue(found);
	}

	public void testRouteWithoutGatewayHasTheAnyAddress() {
		for (RouteInfo route : active().getRoutes())
			if (!route.hasGateway())
				assertTrue(route.getGateway().isAnyLocalAddress());
	}

	public void testNoNat64Prefix() {
		assertNull(active().getNat64Prefix());
		assertNull(new LinkProperties().getNat64Prefix());
	}

	public void testEmptyProperties() {
		LinkProperties properties = new LinkProperties();
		assertNull(properties.getInterfaceName());
		assertTrue(properties.getRoutes().isEmpty());
		assertEquals(properties, new LinkProperties());
	}
}
