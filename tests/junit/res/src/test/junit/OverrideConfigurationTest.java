package test.junit;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;

public class OverrideConfigurationTest extends ResourceTestCase {
	public static class TestActivity extends Activity {
		@Override
		protected void attachBaseContext(Context base) {
			super.attachBaseContext(base);
			Configuration configuration = new Configuration();
			configuration.fontScale = 1.5f;
			applyOverrideConfiguration(configuration);
		}
	}

	public void testOverrideInAttachBaseContextChangesOnlyTheActivity() {
		Intent intent = new Intent(context(), TestActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		Activity activity = getInstrumentation().startActivitySync(intent);
		try {
			Context application = activity.getApplicationContext();
			assertEquals(1.5f, activity.getResources().getConfiguration().fontScale);
			assertEquals(1f, application.getResources().getConfiguration().fontScale);
			assertNotSame(application.getResources(), activity.getResources());
			try {
				activity.applyOverrideConfiguration(new Configuration());
				fail();
			} catch (IllegalStateException expected) {
			}
		} finally {
			activity.finish();
		}
	}
}
