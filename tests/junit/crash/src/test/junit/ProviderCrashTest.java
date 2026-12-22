package test.junit;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.test.InstrumentationTestCase;

public class ProviderCrashTest extends InstrumentationTestCase {
	private static final RuntimeException ERROR = new IllegalStateException("broken");

	public static class Provider extends ContentProvider {
		@Override
		public boolean onCreate() {
			throw ERROR;
		}

		@Override
		public Cursor query(Uri uri, String[] projection, String selection, String[] arguments, String order) {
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
		public int delete(Uri uri, String selection, String[] arguments) {
			return 0;
		}

		@Override
		public int update(Uri uri, ContentValues values, String selection, String[] arguments) {
			return 0;
		}
	}

	public void testErrorInOnCreateOfAProvider() {
		RuntimeException error = null;
		try {
			getInstrumentation().getTargetContext().getContentResolver().acquireContentProviderClient("test.junit.crash");
		} catch (RuntimeException e) {
			error = e;
		}
		assertNotNull(error);
		assertEquals("Unable to get provider " + Provider.class.getName() + ": " + ERROR, error.getMessage());
		assertSame(ERROR, error.getCause());
	}
}
