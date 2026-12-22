package test.junit;

import android.app.Activity;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.os.IBinder;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public class DefaultThemeTest extends ResourceTestCase {
	private static final BlockingQueue<Service> services = new LinkedBlockingQueue<>();

	public static class TestActivity extends Activity {
	}

	public static class TestService extends Service {
		@Override
		public void onCreate() {
			services.add(this);
		}

		@Override
		public IBinder onBind(Intent intent) {
			return null;
		}
	}

	private void assertDefaultTheme(Context context) {
		int[] attributes = {
			android.R.attr.colorBackground, android.R.attr.textColorPrimary, android.R.attr.windowBackground, android.R.attr.colorAccent,
		};
		Resources.Theme expected = context.getResources().newTheme();
		expected.applyStyle(android.R.style.Theme_DeviceDefault_Light_DarkActionBar, true);
		for (int attribute : attributes)
			assertEquals(color(expected, attribute), color(context.getTheme(), attribute));
	}

	public void testApplicationUsesTheLightDeviceTheme() {
		assertDefaultTheme(context().getApplicationContext());
	}

	public void testActivityUsesTheLightDeviceTheme() {
		Intent intent = new Intent(context(), TestActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		Activity activity = getInstrumentation().startActivitySync(intent);
		try {
			assertDefaultTheme(activity);
		} finally {
			activity.finish();
		}
	}

	public void testServiceUsesTheLightDeviceTheme() throws Exception {
		Intent intent = new Intent(context(), TestService.class);
		context().startService(intent);
		try {
			Service service = services.poll(10, TimeUnit.SECONDS);
			assertNotNull(service);
			assertDefaultTheme(service);
		} finally {
			context().stopService(intent);
		}
	}
}
