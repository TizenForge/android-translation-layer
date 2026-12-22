package test.junit;

import android.media.metrics.NetworkEvent;
import android.os.Parcel;
import junit.framework.TestCase;

public class NetworkEventTest extends TestCase {
	public void testBuilder() {
		NetworkEvent event = new NetworkEvent.Builder().setNetworkType(NetworkEvent.NETWORK_TYPE_WIFI).setTimeSinceCreatedMillis(42).build();
		assertEquals(NetworkEvent.NETWORK_TYPE_WIFI, event.getNetworkType());
		assertEquals(42, event.getTimeSinceCreatedMillis());
		assertNotNull(event.getMetricsBundle());
	}

	public void testDefaults() {
		NetworkEvent event = new NetworkEvent.Builder().build();
		assertEquals(NetworkEvent.NETWORK_TYPE_UNKNOWN, event.getNetworkType());
		assertEquals(-1, event.getTimeSinceCreatedMillis());
	}

	public void testParcel() {
		NetworkEvent event = new NetworkEvent.Builder().setNetworkType(NetworkEvent.NETWORK_TYPE_ETHERNET).setTimeSinceCreatedMillis(7).build();
		Parcel parcel = Parcel.obtain();
		event.writeToParcel(parcel, 0);
		parcel.setDataPosition(0);
		NetworkEvent copy = NetworkEvent.CREATOR.createFromParcel(parcel);
		parcel.recycle();
		assertEquals(event, copy);
	}
}
