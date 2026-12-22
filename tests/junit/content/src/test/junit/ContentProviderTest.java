package test.junit;

import android.content.ContentProvider;
import android.content.ContentProviderClient;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.test.InstrumentationTestCase;

public class ContentProviderTest extends InstrumentationTestCase {
	private static final Uri ONE = Uri.parse("content://test.junit.one/item");
	private static final Uri TWO = Uri.parse("content://test.junit.two/item");

	public static class TestProvider extends ContentProvider {
		static Uri last;
		static int created;

		@Override
		public boolean onCreate() {
			created++;
			return true;
		}

		@Override
		public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
			last = uri;
			return null;
		}

		@Override
		public Uri insert(Uri uri, ContentValues values) {
			last = uri;
			return uri;
		}

		@Override
		public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
			last = uri;
			return 0;
		}

		@Override
		public int delete(Uri uri, String selection, String[] selectionArgs) {
			last = uri;
			return 0;
		}

		@Override
		public String getType(Uri uri) {
			last = uri;
			return "test/type";
		}
	}

	private ContentResolver resolver() {
		return getInstrumentation().getTargetContext().getContentResolver();
	}

	public void testProviderAnswersForEachOfItsAuthorities() {
		assertEquals("test/type", resolver().getType(ONE));
		assertEquals(ONE, TestProvider.last);
		assertEquals("test/type", resolver().getType(TWO));
		assertEquals(TWO, TestProvider.last);
		assertEquals(1, TestProvider.created);
	}

	public void testPackageManagerFindsEachAuthority() {
		PackageManager packages = getInstrumentation().getTargetContext().getPackageManager();
		assertEquals(TestProvider.class.getName(), packages.resolveContentProvider("test.junit.one", 0).name);
		assertEquals(TestProvider.class.getName(), packages.resolveContentProvider("test.junit.two", 0).name);
		assertNull(packages.resolveContentProvider("test.junit.three", 0));
	}

	public void testEmptyPathSegmentsAreRemoved() {
		resolver().query(Uri.parse("content://test.junit.one//a///b"), null, null, null, null);
		assertEquals(Uri.parse("content://test.junit.one/a/b"), TestProvider.last);
		resolver().delete(Uri.parse("content://test.junit.two/a//"), null, null);
		assertEquals(Uri.parse("content://test.junit.two/a/"), TestProvider.last);
	}

	public void testUserIdIsRemoved() {
		resolver().insert(Uri.parse("content://0@test.junit.one/a"), new ContentValues());
		assertEquals(Uri.parse("content://test.junit.one/a"), TestProvider.last);
	}

	public void testClientRefusesTheAuthorityOfAnotherProvider() throws Exception {
		ContentProviderClient client = resolver().acquireContentProviderClient("test.junit.one");
		try {
			assertEquals("test/type", client.getType(TWO));
			client.query(Uri.parse("content://test.junit.recent/a"), null, null, null, null);
			fail();
		} catch (SecurityException expected) {
			assertTrue(expected.getMessage(), expected.getMessage().startsWith("The authority test.junit.recent does not match the one of the contentProvider: "));
		} finally {
			client.release();
		}
	}
}
