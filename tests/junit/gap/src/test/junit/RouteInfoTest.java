package test.junit;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.RouteInfo;
import android.test.InstrumentationTestCase;
import java.net.InetAddress;

public class RouteInfoTest extends InstrumentationTestCase {
	public void testEachRouteMatchesItsDestination() throws Exception {
		ConnectivityManager manager = (ConnectivityManager) getInstrumentation().getTargetContext().getSystemService(Context.CONNECTIVITY_SERVICE);
		for (RouteInfo route : manager.getLinkProperties(manager.getActiveNetwork()).getRoutes()) {
			assertTrue(route.matches(route.getDestination().getAddress()));
			assertEquals(route, route);
			assertNotNull(route.toString());
		}
	}

	public void testRouteDoesNotMatchAnotherFamily() throws Exception {
		ConnectivityManager manager = (ConnectivityManager) getInstrumentation().getTargetContext().getSystemService(Context.CONNECTIVITY_SERVICE);
		InetAddress v6 = InetAddress.getByName("2001:db8::1");
		for (RouteInfo route : manager.getLinkProperties(manager.getActiveNetwork()).getRoutes())
			if (route.getDestination().getRawAddress().length == 4)
				assertFalse(route.matches(v6));
	}
}
