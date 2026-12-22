package test.junit;

import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.database.ContentObserver;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.test.InstrumentationTestCase;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;

public class ContentObserverTest extends InstrumentationTestCase {
	private static final Uri ROOT = Uri.parse("content://test.junit.observed");
	private static final Uri ITEMS = Uri.parse("content://test.junit.observed/items");
	private static final Uri ITEM_5 = Uri.parse("content://test.junit.observed/items/5");
	private static final Uri ITEM_7 = Uri.parse("content://test.junit.observed/items/7");
	private static final Uri MARKER = Uri.parse("content://test.junit.observed/marker");

	private final Handler handler = new Handler(Looper.getMainLooper());
	private final List<String> changes = Collections.synchronizedList(new ArrayList<String>());
	private final List<ContentObserver> registered = new ArrayList<>();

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

	private class Observer extends ContentObserver {
		private final String name;
		private final boolean self;

		Observer(String name, boolean self) {
			super(handler);
			this.name = name;
			this.self = self;
		}

		@Override
		public boolean deliverSelfNotifications() {
			return self;
		}

		@Override
		public void onChange(boolean selfChange, Uri uri, int flags) {
			assertSame(Looper.getMainLooper(), Looper.myLooper());
			changes.add(name + (selfChange ? " self " : " ") + (uri == null ? null : uri.getPath()));
		}
	}

	private ContentResolver resolver() {
		return getInstrumentation().getTargetContext().getContentResolver();
	}

	private Observer observe(String name, Uri uri, boolean descendants, boolean self) {
		Observer observer = new Observer(name, self);
		resolver().registerContentObserver(uri, descendants, observer);
		registered.add(observer);
		return observer;
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		observe("marker", MARKER, false, false);
	}

	@Override
	protected void tearDown() throws Exception {
		for (ContentObserver observer : registered)
			resolver().unregisterContentObserver(observer);
		super.tearDown();
	}

	// Each observer is another binder object, so a change can arrive after the marker.
	private void assertChanges(String expected) throws Exception {
		resolver().notifyChange(MARKER, null);
		Wait.until("marker and " + expected + " in " + changes, new Callable<Boolean>() {
			@Override
			public Boolean call() {
				synchronized (changes) {
					List<String> seen = new ArrayList<String>(changes);
					Collections.sort(seen);
					return seen.remove("marker /marker") && seen.toString().equals(expected);
				}
			}
		});
		long end = SystemClock.elapsedRealtime() + 2000;
		while (!sortedChanges().equals(expected) && SystemClock.elapsedRealtime() < end)
			Thread.sleep(20);
		assertEquals(expected, sortedChanges());
		changes.clear();
	}

	private String sortedChanges() {
		synchronized (changes) {
			changes.remove("marker /marker");
			Collections.sort(changes);
			return changes.toString();
		}
	}

	public void testChangeReachesTheFolderAndItsDescendants() throws Exception {
		observe("folder", ITEMS, false, false);
		observe("item", ITEM_5, false, false);
		observe("other", Uri.parse("content://test.junit.files"), true, false);
		resolver().notifyChange(ITEMS, null);
		assertChanges("[folder /items, item /items]");
		resolver().notifyChange(ITEM_7, null, false);
		assertChanges("[]");
	}

	public void testObserverOfDescendantsCanBeSkipped() throws Exception {
		Observer root = new Observer("root", false);
		resolver().registerContentObserver(Uri.withAppendedPath(ROOT, "items"), true, root);
		registered.add(root);
		resolver().notifyChange(ITEM_7, null);
		assertChanges("[root /items/7]");
		int flags = ContentResolver.NOTIFY_SKIP_NOTIFY_FOR_DESCENDANTS | ContentResolver.NOTIFY_INSERT;
		observe("item", ITEM_5, false, false);
		resolver().notifyChange(ITEM_7, null, flags);
		assertChanges("[root /items/7]");
		resolver().notifyChange(ITEMS, null, flags);
		assertChanges("[item /items]");
	}

	public void testObserverGetsItsOwnChangeOnlyOnRequest() throws Exception {
		Observer silent = observe("silent", ITEMS, false, false);
		Observer self = observe("self", ITEMS, false, true);
		resolver().notifyChange(ITEMS, silent);
		assertChanges("[self /items]");
		resolver().notifyChange(ITEMS, self);
		assertChanges("[self self /items, silent /items]");
	}

	public void testUnregisteredObserverGetsNothing() throws Exception {
		Observer gone = observe("gone", ITEMS, false, false);
		observe("kept", ITEMS, false, false);
		resolver().unregisterContentObserver(gone);
		resolver().notifyChange(ITEMS, null);
		assertChanges("[kept /items]");
	}

	public void testCursorForwardsAChangeOfItsUriUntilItCloses() throws Exception {
		MatrixCursor cursor = new MatrixCursor(new String[] {"_id"});
		cursor.setNotificationUri(resolver(), ITEMS);
		cursor.registerContentObserver(new Observer("cursor", false));
		resolver().notifyChange(ITEM_5, null);
		assertChanges("[cursor null]");
		cursor.close();
		resolver().notifyChange(ITEMS, null);
		assertChanges("[]");
	}
}
