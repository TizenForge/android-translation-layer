package test.junit;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.test.InstrumentationTestCase;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class PendingIntentTest extends InstrumentationTestCase {
	private static final String ACTION = "test.junit.PENDING";
	private static final int NO_CREATE = PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE;

	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	private Intent intent() {
		return new Intent(ACTION).setPackage(context().getPackageName());
	}

	private PendingIntent broadcast(int code, Intent intent, int flags) {
		return PendingIntent.getBroadcast(context(), code, intent, flags);
	}

	public void testNoCreateFindsOnlyTheSameRequest() {
		assertNull(broadcast(7, intent(), NO_CREATE));
		PendingIntent pending = broadcast(7, intent(), PendingIntent.FLAG_IMMUTABLE);
		assertEquals(pending, broadcast(7, intent().putExtra("extra", 1), NO_CREATE));
		assertEquals(pending, broadcast(7, intent(), PendingIntent.FLAG_IMMUTABLE));
		assertNull(broadcast(8, intent(), NO_CREATE));
		assertNull(PendingIntent.getService(context(), 7, intent(), NO_CREATE));
		pending.cancel();
		assertNull(broadcast(7, intent(), NO_CREATE));
	}

	public void testOnlyAnActivityRequestIsAnActivity() {
		Intent[] intents = {intent()};
		assertTrue(PendingIntent.getActivity(context(), 2, intent(), PendingIntent.FLAG_IMMUTABLE).isActivity());
		assertTrue(PendingIntent.getActivities(context(), 3, intents, PendingIntent.FLAG_IMMUTABLE).isActivity());
		assertFalse(broadcast(2, intent(), PendingIntent.FLAG_IMMUTABLE).isActivity());
		assertFalse(PendingIntent.getService(context(), 2, intent(), PendingIntent.FLAG_IMMUTABLE).isActivity());
	}

	public void testSendDeliversTheExtras() throws Exception {
		final List<String> received = Collections.synchronizedList(new ArrayList<String>());
		BroadcastReceiver receiver = new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				received.add(intent.getStringExtra("key"));
			}
		};
		context().registerReceiver(receiver, new IntentFilter(ACTION));
		try {
			broadcast(4, intent().putExtra("key", "value"), PendingIntent.FLAG_IMMUTABLE).send();
			Wait.forSize(received, 1);
			assertEquals("[value]", received.toString());
		} finally {
			context().unregisterReceiver(receiver);
		}
	}
}
