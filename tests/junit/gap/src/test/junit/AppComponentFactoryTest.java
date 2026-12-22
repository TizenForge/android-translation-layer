package test.junit;

import android.app.Activity;
import android.app.AppComponentFactory;
import android.app.Application;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.IBinder;
import junit.framework.TestCase;

public class AppComponentFactoryTest extends TestCase {
	public static class TestService extends Service {
		@Override
		public IBinder onBind(Intent intent) {
			return null;
		}
	}

	public static class TestReceiver extends BroadcastReceiver {
		@Override
		public void onReceive(Context context, Intent intent) {}
	}

	public static class TestProvider extends ContentProvider {
		@Override
		public boolean onCreate() {
			return true;
		}

		@Override
		public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
			return null;
		}

		@Override
		public String getType(Uri uri) {
			return null;
		}

		@Override
		public Uri insert(Uri uri, ContentValues values) {
			return null;
		}

		@Override
		public int delete(Uri uri, String selection, String[] selectionArgs) {
			return 0;
		}

		@Override
		public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
			return 0;
		}
	}

	private final ClassLoader loader = getClass().getClassLoader();
	private final AppComponentFactory factory = new AppComponentFactory();

	public void testActivity() throws Exception {
		Activity activity = factory.instantiateActivity(loader, KeyguardManagerTest.HostActivity.class.getName(), null);
		assertSame(KeyguardManagerTest.HostActivity.class, activity.getClass());
	}

	public void testApplication() throws Exception {
		Application application = factory.instantiateApplication(loader, Application.class.getName());
		assertSame(Application.class, application.getClass());
	}

	public void testService() throws Exception {
		assertSame(TestService.class, factory.instantiateService(loader, TestService.class.getName(), null).getClass());
	}

	public void testReceiver() throws Exception {
		assertSame(TestReceiver.class, factory.instantiateReceiver(loader, TestReceiver.class.getName(), null).getClass());
	}

	public void testProvider() throws Exception {
		assertSame(TestProvider.class, factory.instantiateProvider(loader, TestProvider.class.getName()).getClass());
	}

	public void testClassLoaderIsKept() {
		assertSame(loader, factory.instantiateClassLoader(loader, null));
	}

	public void testUnknownClassThrows() throws Exception {
		try {
			factory.instantiateService(loader, "test.junit.NoSuchService", null);
			fail();
		} catch (ClassNotFoundException expected) {
		}
	}
}
