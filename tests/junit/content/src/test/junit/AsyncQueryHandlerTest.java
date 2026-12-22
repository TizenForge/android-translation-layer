package test.junit;

import android.content.AsyncQueryHandler;
import android.content.ContentProvider;
import android.content.ContentProviderClient;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.Looper;
import android.os.OperationCanceledException;
import android.test.InstrumentationTestCase;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class AsyncQueryHandlerTest extends InstrumentationTestCase {
	private static final Uri ITEMS = Uri.parse("content://test.junit.async/items");

	public static class TestProvider extends ContentProvider {
		@Override
		public boolean onCreate() {
			return true;
		}

		@Override
		public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
			MatrixCursor cursor = new MatrixCursor(new String[] {"name"});
			cursor.addRow(new Object[] {"row " + uri.getLastPathSegment()});
			cursor.addRow(new Object[] {"second"});
			return cursor;
		}

		@Override
		public String getType(Uri uri) {
			return null;
		}

		@Override
		public Uri insert(Uri uri, ContentValues values) {
			return Uri.withAppendedPath(uri, "7");
		}

		@Override
		public int delete(Uri uri, String selection, String[] selectionArgs) {
			return 3;
		}

		@Override
		public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
			return 2;
		}
	}

	private static class Recorder extends AsyncQueryHandler {
		final List<String> results = Collections.synchronizedList(new ArrayList<String>());

		Recorder(ContentResolver resolver) {
			super(resolver);
		}

		private void add(String operation, int token, Object cookie, Object result) {
			String thread = Looper.myLooper() == Looper.getMainLooper() ? "main" : "other";
			results.add(operation + " " + token + " " + cookie + " " + result + " " + thread);
		}

		@Override
		protected void onQueryComplete(int token, Object cookie, Cursor cursor) {
			assertTrue(cursor.moveToFirst());
			add("query", token, cookie, cursor.getCount() + " " + cursor.getString(0));
			cursor.close();
		}

		@Override
		protected void onInsertComplete(int token, Object cookie, Uri uri) {
			add("insert", token, cookie, uri);
		}

		@Override
		protected void onUpdateComplete(int token, Object cookie, int result) {
			add("update", token, cookie, result);
		}

		@Override
		protected void onDeleteComplete(int token, Object cookie, int result) {
			add("delete", token, cookie, result);
		}
	}

	private ContentResolver resolver() {
		return getInstrumentation().getTargetContext().getContentResolver();
	}

	public void testResultsArriveOnTheMainThread() throws Exception {
		final Recorder[] recorder = new Recorder[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				recorder[0] = new Recorder(resolver());
			}
		});
		recorder[0].startQuery(1, "q", Uri.withAppendedPath(ITEMS, "9"), null, null, null, null);
		recorder[0].startInsert(2, "i", ITEMS, new ContentValues());
		recorder[0].startUpdate(3, "u", ITEMS, new ContentValues(), null, null);
		recorder[0].startDelete(4, "d", ITEMS, null, null);
		Wait.forSize(recorder[0].results, 4);
		assertEquals("[query 1 q 2 row 9 main, insert 2 i " + ITEMS + "/7 main, update 3 u 2 main, delete 4 d 3 main]", recorder[0].results.toString());
	}

	public void testClientQueryObeysTheCancellationSignal() throws Exception {
		ContentProviderClient client = resolver().acquireUnstableContentProviderClient(ITEMS);
		CancellationSignal signal = new CancellationSignal();
		Cursor cursor = client.query(Uri.withAppendedPath(ITEMS, "5"), null, null, null, null, signal);
		assertEquals(2, cursor.getCount());
		assertTrue(cursor.moveToFirst());
		assertEquals("row 5", cursor.getString(0));
		cursor.close();
		signal.cancel();
		try {
			client.query(ITEMS, null, null, null, null, signal);
			fail();
		} catch (OperationCanceledException expected) {
		} finally {
			client.release();
		}
	}
}
