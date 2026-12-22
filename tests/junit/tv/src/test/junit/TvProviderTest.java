package test.junit;

import android.content.ContentProviderOperation;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.media.tv.TvContract;
import android.media.tv.TvContract.Channels;
import android.media.tv.TvContract.PreviewPrograms;
import android.media.tv.TvContract.WatchNextPrograms;
import android.net.Uri;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.concurrent.FutureTask;

public class TvProviderTest extends InstrumentationTestCase {
	private ContentResolver resolver;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		resolver = getInstrumentation().getTargetContext().getContentResolver();
		// The first use of the provider must also work on a thread without a Looper.
		FutureTask<Void> task = new FutureTask<>(new Runnable() {
			@Override
			public void run() {
				clear();
			}
		}, null);
		new Thread(task).start();
		task.get();
	}

	@Override
	protected void tearDown() throws Exception {
		clear();
		super.tearDown();
	}

	private void clear() {
		resolver.delete(WatchNextPrograms.CONTENT_URI, null, null);
		resolver.delete(Channels.CONTENT_URI, null, null);
	}

	private static ContentValues program(String title) {
		ContentValues values = new ContentValues();
		values.put(WatchNextPrograms.COLUMN_TYPE, WatchNextPrograms.TYPE_MOVIE);
		values.put(WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE, WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE);
		values.put(WatchNextPrograms.COLUMN_TITLE, title);
		values.put(WatchNextPrograms.COLUMN_DURATION_MILLIS, 60000);
		return values;
	}

	private Uri insertChannel() {
		ContentValues values = new ContentValues();
		values.put(Channels.COLUMN_TYPE, Channels.TYPE_PREVIEW);
		values.put(Channels.COLUMN_DISPLAY_NAME, "channel");
		values.put(Channels.COLUMN_INPUT_ID, "input");
		return resolver.insert(Channels.CONTENT_URI, values);
	}

	private int count(Uri uri) {
		Cursor cursor = resolver.query(uri, null, null, null, null);
		try {
			return cursor.getCount();
		} finally {
			cursor.close();
		}
	}

	private String value(Uri uri, String column) {
		Cursor cursor = resolver.query(uri, new String[] {column}, null, null, null);
		try {
			return cursor.moveToFirst() ? cursor.getString(0) : "no row";
		} finally {
			cursor.close();
		}
	}

	public void testWatchNextProgramIsStoredUpdatedAndDeleted() {
		Uri uri = resolver.insert(WatchNextPrograms.CONTENT_URI, program("first"));
		assertEquals(TvContract.buildWatchNextProgramUri(ContentUris.parseId(uri)), uri);
		assertEquals("first", value(uri, WatchNextPrograms.COLUMN_TITLE));
		assertEquals("60000", value(uri, WatchNextPrograms.COLUMN_DURATION_MILLIS));
		ContentValues change = new ContentValues();
		change.put(WatchNextPrograms.COLUMN_TITLE, "second");
		assertEquals(1, resolver.update(uri, change, null, null));
		assertEquals("second", value(uri, WatchNextPrograms.COLUMN_TITLE));
		assertEquals(1, resolver.delete(uri, null, null));
		assertEquals("no row", value(uri, WatchNextPrograms.COLUMN_TITLE));
	}

	public void testPackageNameIsThatOfTheCaller() {
		ContentValues values = program("title");
		values.put(WatchNextPrograms.COLUMN_PACKAGE_NAME, "other.pkg");
		Uri uri = resolver.insert(WatchNextPrograms.CONTENT_URI, values);
		assertEquals(getInstrumentation().getTargetContext().getPackageName(), value(uri, WatchNextPrograms.COLUMN_PACKAGE_NAME));
	}

	public void testColumnThatDoesNotExistIsNull() {
		Uri uri = resolver.insert(WatchNextPrograms.CONTENT_URI, program("title"));
		assertNull(value(uri, "no_such_column"));
	}

	public void testTypesOfTheUris() {
		assertEquals(WatchNextPrograms.CONTENT_TYPE, resolver.getType(WatchNextPrograms.CONTENT_URI));
		assertEquals(Channels.CONTENT_ITEM_TYPE, resolver.getType(TvContract.buildChannelUri(1)));
		assertEquals(PreviewPrograms.CONTENT_ITEM_TYPE, resolver.getType(TvContract.buildPreviewProgramUri(1)));
	}

	public void testSelectionOfWatchNextProgramsIsRejected() {
		try {
			resolver.query(WatchNextPrograms.CONTENT_URI, null, WatchNextPrograms.COLUMN_TITLE + "=?", new String[] {"title"}, null);
			fail();
		} catch (SecurityException expected) {
		}
	}

	public void testBulkInsertAddsEachProgram() {
		assertEquals(3, resolver.bulkInsert(WatchNextPrograms.CONTENT_URI, new ContentValues[] {program("a"), program("b"), program("c")}));
		assertEquals(3, count(WatchNextPrograms.CONTENT_URI));
	}

	public void testBatchWithAnErrorAddsNothing() {
		ContentValues noType = program("no type");
		noType.remove(WatchNextPrograms.COLUMN_TYPE);
		ArrayList<ContentProviderOperation> operations = new ArrayList<>();
		operations.add(ContentProviderOperation.newInsert(WatchNextPrograms.CONTENT_URI).withValues(program("title")).build());
		operations.add(ContentProviderOperation.newInsert(WatchNextPrograms.CONTENT_URI).withValues(noType).build());
		try {
			resolver.applyBatch(TvContract.AUTHORITY, operations);
			fail();
		} catch (Exception expected) {
		}
		assertEquals(0, count(WatchNextPrograms.CONTENT_URI));
	}

	public void testChannelDeletesItsPreviewPrograms() {
		Uri channel = insertChannel();
		ContentValues values = new ContentValues();
		values.put(PreviewPrograms.COLUMN_CHANNEL_ID, ContentUris.parseId(channel));
		values.put(PreviewPrograms.COLUMN_TYPE, PreviewPrograms.TYPE_CLIP);
		values.put(PreviewPrograms.COLUMN_TITLE, "clip");
		Uri program = resolver.insert(PreviewPrograms.CONTENT_URI, values);
		assertEquals("clip", value(program, PreviewPrograms.COLUMN_TITLE));
		assertEquals(1, resolver.delete(channel, null, null));
		assertEquals("no row", value(program, PreviewPrograms.COLUMN_TITLE));
	}

	public void testRequestToShowAChannelIsAccepted() {
		Uri channel = insertChannel();
		TvContract.requestChannelBrowsable(getInstrumentation().getTargetContext(), ContentUris.parseId(channel));
		assertEquals("channel", value(channel, Channels.COLUMN_DISPLAY_NAME));
	}

	public void testChannelWithoutALogoHasNoFile() throws Exception {
		Uri channel = insertChannel();
		try {
			resolver.openInputStream(TvContract.buildChannelLogoUri(channel)).close();
			fail();
		} catch (FileNotFoundException expected) {
		}
	}

	public void testChannelLogoIsStored() throws Exception {
		Uri logo = TvContract.buildChannelLogoUri(insertChannel());
		Bitmap bitmap = Bitmap.createBitmap(8, 4, Bitmap.Config.ARGB_8888);
		bitmap.eraseColor(Color.RED);
		OutputStream out = resolver.openOutputStream(logo);
		assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
		out.close();
		Bitmap result = null;
		for (int i = 0; i < 50 && result == null; i++) {
			SystemClock.sleep(100);
			try {
				InputStream in = resolver.openInputStream(logo);
				result = BitmapFactory.decodeStream(in);
				in.close();
			} catch (FileNotFoundException notYetStored) {
			}
		}
		assertEquals(8, result.getWidth());
		assertEquals(4, result.getHeight());
		assertEquals(Color.RED, result.getPixel(3, 2));
	}
}
