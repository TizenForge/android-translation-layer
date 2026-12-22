package test.junit;

import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.test.InstrumentationTestCase;

public class ContentResolverQueryTest extends InstrumentationTestCase {
	public static class SignalProvider extends ContentProvider {
		static Cursor row(String value) {
			MatrixCursor cursor = new MatrixCursor(new String[] {"v"});
			cursor.addRow(new Object[] {value});
			return cursor;
		}

		@Override
		public boolean onCreate() {
			return true;
		}

		@Override
		public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
			return row("five " + selection + " " + order);
		}

		@Override
		public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order, CancellationSignal signal) {
			return row("signal " + (signal != null) + " " + selection + " " + order);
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
		public int delete(Uri uri, String selection, String[] args) {
			return 0;
		}

		@Override
		public int update(Uri uri, ContentValues values, String selection, String[] args) {
			return 0;
		}
	}

	public static class BundleProvider extends SignalProvider {
		@Override
		public Cursor query(Uri uri, String[] projection, Bundle args, CancellationSignal signal) {
			return row("bundle " + (signal != null) + " " + args.getString(ContentResolver.QUERY_ARG_SQL_SELECTION));
		}
	}

	private static final Uri SIGNAL = Uri.parse("content://test.junit.query.signal/x");
	private static final Uri BUNDLE = Uri.parse("content://test.junit.query.bundle/x");
	private ContentResolver resolver;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		resolver = getInstrumentation().getTargetContext().getContentResolver();
	}

	private static String read(Cursor cursor) {
		try {
			assertTrue(cursor.moveToFirst());
			return cursor.getString(0);
		} finally {
			cursor.close();
		}
	}

	public void testSignalReachesTheProvider() {
		assertEquals("signal true a=? v", read(resolver.query(SIGNAL, null, "a=?", new String[] {"1"}, "v", new CancellationSignal())));
		assertEquals("signal false a=? null", read(resolver.query(SIGNAL, null, "a=?", null, null, null)));
		assertEquals("signal false null v", read(resolver.query(SIGNAL, null, null, null, "v")));
	}

	public void testBundleBecomesSql() {
		Bundle args = new Bundle();
		args.putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, new String[] {"v", "w"});
		args.putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING);
		args.putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "b=2");
		assertEquals("signal true b=2 v, w DESC", read(resolver.query(SIGNAL, null, args, new CancellationSignal())));
		assertEquals("signal false null null", read(resolver.query(SIGNAL, null, (Bundle) null, null)));
	}

	public void testSqlBecomesABundle() {
		assertEquals("bundle true c=3", read(resolver.query(BUNDLE, null, "c=3", null, null, new CancellationSignal())));
		assertEquals("bundle false c=4", read(resolver.query(BUNDLE, null, "c=4", null, null)));
	}

	public void testCanceledSignalStopsTheQuery() {
		CancellationSignal signal = new CancellationSignal();
		signal.cancel();
		for (Uri uri : new Uri[] {SIGNAL, BUNDLE})
			try {
				resolver.query(uri, null, null, null, null, signal);
				fail();
			} catch (OperationCanceledException expected) {
			}
	}

	public void testUnknownAuthorityGivesNull() {
		assertNull(resolver.query(Uri.parse("content://test.junit.query.missing/x"), null, null, null, null, new CancellationSignal()));
	}
}
