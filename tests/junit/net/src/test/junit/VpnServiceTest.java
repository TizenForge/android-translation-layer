package test.junit;

import android.content.Intent;
import android.net.VpnService;
import android.os.IBinder;
import android.test.AndroidTestCase;
import java.net.InetAddress;

public class VpnServiceTest extends AndroidTestCase {
	public void testPrepareAsksForTheDialog() {
		Intent intent = VpnService.prepare(getContext());
		assertNotNull(intent);
		assertEquals("com.android.vpndialogs", intent.getComponent().getPackageName());
	}

	public void testOnlyTheSystemActionGetsABinder() {
		VpnService service = new VpnService();
		assertNull(service.onBind(new Intent("other")));
		IBinder binder = service.onBind(new Intent(VpnService.SERVICE_INTERFACE));
		assertNotNull(binder);
	}

	public void testBuilderRefusesWrongAddresses() throws Exception {
		VpnService.Builder builder = new VpnService().new Builder();
		builder.addAddress("10.0.0.2", 24).addRoute("0.0.0.0", 0);
		for (int prefix : new int[] {-1, 33}) {
			try {
				builder.addAddress(InetAddress.getByName("10.0.0.2"), prefix);
				fail("prefix " + prefix);
			} catch (IllegalArgumentException expected) {
			}
		}
		try {
			builder.addAddress(InetAddress.getByName("127.0.0.1"), 8);
			fail("loopback");
		} catch (IllegalArgumentException expected) {
		}
	}
}
