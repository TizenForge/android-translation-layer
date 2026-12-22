package test.junit;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import android.test.InstrumentationTestCase;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;

public class MediaStoreTest extends InstrumentationTestCase {
	private static final Uri IMAGES = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
	private static final Uri MISSING = Uri.withAppendedPath(IMAGES, "999999");
	private static final String[] NONE = {"-1"};

	private ContentResolver resolver() {
		return getInstrumentation().getTargetContext().getContentResolver();
	}

	private void assertEmpty(Uri uri, String... projection) {
		Cursor cursor = resolver().query(uri, projection, "_id=?", NONE, null);
		assertEquals(0, cursor.getCount());
		assertEquals(Arrays.toString(projection), Arrays.toString(cursor.getColumnNames()));
		cursor.close();
	}

	public void testEmptyResultHasTheColumnsOfTheProjection() {
		assertEmpty(IMAGES, "_id", "_display_name");
		assertEmpty(MediaStore.Files.getContentUri("external"), "_id", "_data", "title", "mime_type", "_size");
		assertEmpty(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, "_id", "title");
		assertEmpty(MISSING, "_id", "_data");
		Cursor cursor = resolver().query(IMAGES, null, "_id=?", NONE, null);
		assertTrue(cursor.getColumnCount() > 8);
		assertTrue(cursor.getColumnIndex("_id") >= 0);
		cursor.close();
	}

	public void testCollectionHasATypeAndAMissingItemHasNone() {
		assertEquals("vnd.android.cursor.dir/image", resolver().getType(IMAGES));
		assertNull(resolver().getType(MISSING));
		String[] collections = {"audio/media", "video/media", "file", "downloads", "images/thumbnails"};
		String[] types = {"audio", "video", null, "download", "image"};
		for (int i = 0; i < types.length; i++) {
			String expected = types[i] == null ? null : "vnd.android.cursor.dir/" + types[i];
			assertEquals(expected, resolver().getType(Uri.parse("content://media/external/" + collections[i])));
		}
	}

	public void testCollectionAndMissingItemHaveNoFile() throws Exception {
		Uri[] uris = {IMAGES, MISSING};
		for (Uri uri : uris) {
			try {
				resolver().openFileDescriptor(uri, "r");
				fail(uri.toString());
			} catch (FileNotFoundException expected) {
			}
		}
	}

	public void testChangeOfNoItemGivesZero() {
		ContentValues values = new ContentValues();
		values.put("title", "x");
		assertEquals(0, resolver().update(IMAGES, values, "_id=?", NONE));
		assertEquals(0, resolver().delete(IMAGES, "_id=?", NONE));
	}

	public void testMissingItemCannotChange() {
		ContentValues values = new ContentValues();
		values.put("title", "x");
		try {
			resolver().update(MISSING, values, null, null);
			fail();
		} catch (SecurityException expected) {
		}
		try {
			resolver().delete(MISSING, null, null);
			fail();
		} catch (SecurityException expected) {
		}
	}

	public void testInsertGivesTheItem() {
		ContentValues values = new ContentValues();
		values.put("_display_name", "test.png");
		values.put("mime_type", "image/png");
		Uri item = resolver().insert(IMAGES, values);
		assertEquals(IMAGES.getPath(), item.getPath().substring(0, item.getPath().lastIndexOf('/')));
		assertEquals(1, resolver().delete(item, null, null));
	}

	public void testInsertedItemKeepsItsData() throws Exception {
		ContentValues values = new ContentValues();
		values.put("_display_name", "junit note.txt");
		values.put("mime_type", "text/plain");
		Uri item = resolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
		try {
			OutputStream out = resolver().openOutputStream(item);
			out.write("hello".getBytes("US-ASCII"));
			out.close();
			InputStream in = resolver().openInputStream(item);
			byte[] data = new byte[10];
			assertEquals(5, in.read(data));
			in.close();
			assertEquals("text/plain", resolver().getType(item));
			Cursor cursor = resolver().query(item, new String[] {"_display_name", "relative_path", "is_pending"}, null, null, null);
			assertTrue(cursor.moveToFirst());
			assertEquals("junit note.txt", cursor.getString(0));
			assertEquals("Download/", cursor.getString(1));
			assertEquals(0, cursor.getInt(2));
			cursor.close();
		} finally {
			assertEquals(1, resolver().delete(item, null, null));
		}
		Cursor cursor = resolver().query(item, null, null, null, null);
		assertEquals(0, cursor.getCount());
		cursor.close();
	}

	public void testPendingItemCanBePublished() throws Exception {
		ContentValues values = new ContentValues();
		values.put("_display_name", "junit pending.txt");
		values.put("mime_type", "text/plain");
		values.put("relative_path", "Download/JUnit");
		values.put("is_pending", 1);
		Uri item = resolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
		try {
			OutputStream out = resolver().openOutputStream(item);
			out.write("hello".getBytes("US-ASCII"));
			out.close();
			values.clear();
			values.put("is_pending", 0);
			assertEquals(1, resolver().update(item, values, null, null));
			Cursor cursor = resolver().query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, new String[] {"_id", "relative_path", "bucket_display_name"}, "_display_name=?", new String[] {"junit pending.txt"}, null);
			assertTrue(cursor.moveToFirst());
			assertEquals(item.getLastPathSegment(), cursor.getString(0));
			assertEquals("Download/JUnit/", cursor.getString(1));
			assertEquals("JUnit", cursor.getString(2));
			cursor.close();
		} finally {
			resolver().delete(item, null, null);
		}
	}

	public void testFileUriHasNoCursor() {
		Uri uri = Uri.fromFile(new File("/system/build.prop"));
		assertNull(resolver().query(uri, new String[] {"_display_name", "_size"}, null, null, null));
		assertNull(resolver().query(uri, null, null, null, null));
	}

	public void testUriParameters() {
		Uri item = Uri.parse("content://media/external/images/media/7?x=1");
		assertEquals(item + "&includePending=1", MediaStore.setIncludePending(item).toString());
		assertEquals(item + "&requireOriginal=1", MediaStore.setRequireOriginal(item).toString());
	}

	public void testVolumeNamesExist() {
		assertNotNull(MediaStore.getExternalVolumeNames(getInstrumentation().getTargetContext()));
	}
}
