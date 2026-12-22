package test.junit;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.test.InstrumentationTestCase;

public class DocumentUriTest extends InstrumentationTestCase {
	private static final String AUTHORITY = "com.android.externalstorage.documents";
	private final Uri document = DocumentsContract.buildDocumentUri(AUTHORITY, "primary:a/b.txt");
	private final Uri tree = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "primary:a");
	private final Uri inTree = DocumentsContract.buildDocumentUriUsingTree(tree, "primary:a/b.txt");

	public void testUrisEncodeTheDocumentId() {
		String base = "content://com.android.externalstorage.documents/";
		assertEquals(base + "document/primary%3Aa%2Fb.txt", document.toString());
		assertEquals(base + "tree/primary%3Aa", tree.toString());
		assertEquals(base + "tree/primary%3Aa/document/primary%3Aa%2Fb.txt", inTree.toString());
		assertEquals(base + "tree/primary%3Aa/document/primary%3Aa/children", DocumentsContract.buildChildDocumentsUriUsingTree(tree, "primary:a").toString());
	}

	public void testIdsComeFromTheUri() {
		assertEquals("primary:a/b.txt", DocumentsContract.getDocumentId(document));
		assertEquals("primary:a/b.txt", DocumentsContract.getDocumentId(inTree));
		assertEquals("primary:a", DocumentsContract.getTreeDocumentId(inTree));
		assertTrue(DocumentsContract.isTreeUri(tree));
		assertFalse(DocumentsContract.isTreeUri(document));
	}

	public void testDocumentUriNeedsADocumentsProvider() {
		Context context = getInstrumentation().getTargetContext();
		assertTrue(DocumentsContract.isDocumentUri(context, document));
		assertTrue(DocumentsContract.isDocumentUri(context, inTree));
		assertFalse(DocumentsContract.isDocumentUri(context, tree));
		assertFalse(DocumentsContract.isDocumentUri(context, Uri.parse("content://test.junit.none/document/x")));
	}

	public void testPersistWithoutAGrantThrows() {
		assertEquals("java.lang.SecurityException", persist(Intent.FLAG_GRANT_READ_URI_PERMISSION));
		assertEquals("java.lang.SecurityException", persist(0));
		assertEquals("java.lang.IllegalArgumentException", persist(Intent.FLAG_ACTIVITY_NEW_TASK));
	}

	private String persist(int flags) {
		try {
			getInstrumentation().getTargetContext().getContentResolver().takePersistableUriPermission(document, flags);
			return "no exception";
		} catch (RuntimeException e) {
			return e.getClass().getName();
		}
	}
}
