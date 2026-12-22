package test.junit;

import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.system.Os;
import java.io.File;
import java.util.Arrays;
import java.util.concurrent.Callable;

public class ExternalStorageDocumentsTest extends DocumentsTestCase {
	private static final String SUB_ID = FOLDER_ID + "/sub";
	private Uri tree;
	private Uri sub;

	private boolean pickTree() throws Throwable {
		if (!hasPicker())
			return false;
		tree = pick(openTree(FOLDER_ID), "Use this folder");
		sub = inTree(SUB_ID);
		return true;
	}

	private Uri inTree(String documentId) {
		return DocumentsContract.buildDocumentUriUsingTree(tree, documentId);
	}

	private String nameOf(Uri uri) {
		Cursor cursor = resolver.query(uri, new String[] {Document.COLUMN_DISPLAY_NAME}, null, null, null);
		assertTrue(cursor.moveToFirst());
		String name = cursor.getString(0);
		cursor.close();
		return name;
	}

	private String create(String mimeType, String name) throws Exception {
		return nameOf(DocumentsContract.createDocument(resolver, sub, mimeType, name));
	}

	private static void assertThrows(Class<? extends Exception> type, Callable<?> call) {
		Object result;
		try {
			result = call.call();
		} catch (Exception e) {
			assertEquals(type, e.getClass());
			return;
		}
		fail("no exception, " + result);
	}

	public void testQueryDescribesADocument() throws Throwable {
		if (!pickTree())
			return;
		Uri uri = inTree(FOLDER_ID + "/b.txt");
		Cursor cursor = resolver.query(uri, null, null, null, null);
		assertEquals(Arrays.asList("document_id", "mime_type", "_display_name", "last_modified", "flags", "_size"), Arrays.asList(cursor.getColumnNames()));
		assertEquals(1, cursor.getCount());
		assertTrue(cursor.moveToFirst());
		assertEquals("text/plain", cursor.getString(1));
		assertEquals("b.txt", cursor.getString(2));
		assertEquals(326, cursor.getInt(4));
		assertEquals(13, cursor.getLong(5));
		cursor.close();
		assertEquals("text/plain", resolver.getType(uri));
		ParcelFileDescriptor descriptor = resolver.openFileDescriptor(uri, "r");
		assertEquals(13, descriptor.getStatSize());
		descriptor.close();
	}

	public void testChildrenHaveTypesAndFlags() throws Throwable {
		if (!pickTree())
			return;
		assertEquals(Arrays.asList("a.zip application/zip 326", "b.txt text/plain 326", "sub vnd.android.document/directory 16716"), children(tree, FOLDER_ID));
	}

	public void testDanglingLinkHasNoFlags() throws Throwable {
		if (!pickTree())
			return;
		Os.symlink("/nonexistent-junit-target", new File(folder, "sub/link").getPath());
		assertEquals(Arrays.asList("link application/octet-stream 0"), children(tree, SUB_ID));
	}

	public void testCreatedDocumentIsInTheTree() throws Throwable {
		if (!pickTree())
			return;
		Uri made = DocumentsContract.createDocument(resolver, sub, "text/plain", "made");
		assertTrue(DocumentsContract.isTreeUri(made));
		assertEquals(SUB_ID + "/made.txt", DocumentsContract.getDocumentId(made));
		write(made, "xyz");
		assertEquals("xyz", read(made));
		assertTrue(DocumentsContract.isChildDocument(resolver, inTree(FOLDER_ID), made));
	}

	public void testCreateChangesTheNameWhenNecessary() throws Throwable {
		if (!pickTree())
			return;
		assertEquals("made.txt", create("text/plain", "made"));
		assertEquals("made (1).txt", create("text/plain", "made"));
		assertEquals("a_b_.txt", create("text/plain", "a:b?.txt"));
		assertEquals("plain", create(null, "plain"));
		assertEquals("a.xyz", create("application/x-junit", "a.xyz"));
		assertEquals("a.xyz (1)", create("application/x-junit", "a.xyz"));
	}

	public void testDeleteRemovesADirectoryWithItsContent() throws Throwable {
		if (!pickTree())
			return;
		final Uri directory = DocumentsContract.createDocument(resolver, sub, Document.MIME_TYPE_DIR, "d");
		DocumentsContract.createDocument(resolver, directory, "text/plain", "f.txt");
		assertTrue(DocumentsContract.deleteDocument(resolver, directory));
		assertFalse(new File(folder, "sub/d").exists());
		assertThrows(IllegalArgumentException.class, new Callable<Object>() {
			@Override
			public Object call() {
				return resolver.query(directory, null, null, null, null);
			}
		});
	}

	public void testMissingDocumentThrows() throws Throwable {
		if (!pickTree())
			return;
		final Uri outside = document(FOLDER_ID + "/missing");
		final Uri inside = inTree(FOLDER_ID + "/missing");
		assertThrows(java.io.FileNotFoundException.class, new Callable<Object>() {
			@Override
			public Object call() throws Exception {
				return DocumentsContract.createDocument(resolver, outside, "text/plain", "x");
			}
		});
		assertThrows(java.io.FileNotFoundException.class, new Callable<Object>() {
			@Override
			public Object call() throws Exception {
				return DocumentsContract.deleteDocument(resolver, outside);
			}
		});
		assertThrows(IllegalArgumentException.class, new Callable<Object>() {
			@Override
			public Object call() throws Exception {
				return DocumentsContract.createDocument(resolver, inside, "text/plain", "x");
			}
		});
		assertThrows(IllegalArgumentException.class, new Callable<Object>() {
			@Override
			public Object call() throws Exception {
				return DocumentsContract.isChildDocument(resolver, inTree(FOLDER_ID), inside);
			}
		});
	}

	public void testCallNeedsTheAuthorityOfTheProvider() throws Throwable {
		if (!pickTree())
			return;
		Bundle own = new Bundle();
		own.putParcelable("uri", sub);
		assertNull(resolver.call(AUTHORITY, "foo", null, own));
		final Bundle other = new Bundle();
		other.putParcelable("uri", Uri.parse("content://test.junit.other/document/primary%3Ax"));
		other.putString(Document.COLUMN_DISPLAY_NAME, "x");
		assertThrows(SecurityException.class, new Callable<Object>() {
			@Override
			public Object call() {
				return resolver.call(AUTHORITY, "android:createDocument", null, other);
			}
		});
	}
}
