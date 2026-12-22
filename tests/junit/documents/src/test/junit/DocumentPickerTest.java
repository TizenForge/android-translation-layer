package test.junit;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.view.KeyEvent;
import java.io.File;
import java.util.Arrays;

public class DocumentPickerTest extends DocumentsTestCase {
	private static final int ALL = READ | WRITE | PERSISTABLE | PREFIX;

	public void testRemoteKeysPickADocument() throws Throwable {
		if (!hasPicker())
			return;
		startPicker(openText());
		sendKeys(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER);
		Intent result = waitForResult(Activity.RESULT_OK);
		assertEquals(Arrays.asList("pause", "stop", "result7", "restart", "start", "resume"), activity.events);
		assertEquals(document(FOLDER_ID + "/b.txt"), result.getData());
		assertEquals(READ | WRITE | PERSISTABLE, result.getFlags() & ALL);
		assertNull(result.getClipData());
		assertEquals("hello picker\n", read(result.getData()));
	}

	public void testListShowsOnlyTheAcceptedTypes() throws Throwable {
		if (!hasPicker())
			return;
		startPicker(openText());
		assertEquals(Arrays.asList("sub/", "b.txt"), rows());
	}

	public void testPickedTreeGivesAPrefixGrant() throws Throwable {
		if (!hasPicker())
			return;
		startPicker(openTree(FOLDER_ID));
		choose("Use this folder");
		Intent result = waitForResult(Activity.RESULT_OK);
		assertEquals(ALL, result.getFlags() & ALL);
		assertTrue(DocumentsContract.isTreeUri(result.getData()));
		assertEquals(FOLDER_ID, DocumentsContract.getTreeDocumentId(result.getData()));
	}

	public void testStorageRootAndDownloadAreNotATree() throws Throwable {
		if (!hasPicker())
			return;
		startPicker(openTree("primary:Download"));
		assertFalse(rows().contains("Use this folder"));
		sendKeys(KeyEvent.KEYCODE_BACK);
		assertTrue(rows().contains("Download/"));
		assertFalse(rows().contains("Use this folder"));
		choose("Download/");
		choose("junit-picker/");
		assertTrue(rows().contains("Use this folder"));
	}

	public void testBackLeavesThePickerAtTheListOfLocations() throws Throwable {
		if (!hasPicker())
			return;
		startPicker(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*"));
		choose(rows().get(0));
		sendKeys(KeyEvent.KEYCODE_BACK);
		assertFalse(activity.hasResult);
		sendKeys(KeyEvent.KEYCODE_BACK);
		assertNull(waitForResult(Activity.RESULT_CANCELED));
	}

	public void testCreateMakesAnEmptyDocument() throws Throwable {
		if (!hasPicker())
			return;
		Uri uri = pick(create("new.txt"), "Save here");
		assertEquals(FOLDER_ID + "/new.txt", DocumentsContract.getDocumentId(uri));
		assertEquals("", read(uri));
		write(uri, "created");
		assertEquals("created", read(uri));
	}

	public void testCreateAsksBeforeItReplaces() throws Throwable {
		if (!hasPicker())
			return;
		startPicker(create("x.txt"));
		choose("b.txt");
		assertEquals(Arrays.asList("Replace", "Cancel"), rows());
		choose("Cancel");
		assertEquals(Arrays.asList("Save here", "sub/", "b.txt"), rows());
		choose("b.txt");
		choose("Replace");
		Uri uri = waitForResult(Activity.RESULT_OK).getData();
		assertEquals(FOLDER_ID + "/b.txt", DocumentsContract.getDocumentId(uri));
		write(uri, "replaced");
		assertEquals("replaced", read(uri));
	}

	public void testSharedFileIsSavedInTheChosenFolder() throws Throwable {
		if (!hasPicker())
			return;
		Intent share = new Intent(Intent.ACTION_SEND).setType("text/plain");
		share.putExtra(Intent.EXTRA_STREAM, document(FOLDER_ID + "/b.txt"));
		share.putExtra(DocumentsContract.EXTRA_INITIAL_URI, document(FOLDER_ID + "/sub"));
		startPicker(share);
		choose("Save here");
		waitForResult(Activity.RESULT_OK);
		assertEquals("hello picker\n", read(document(FOLDER_ID + "/sub/b.txt")));
	}

	public void testUsbVolumeIsARootThatCanBeATree() throws Throwable {
		if (!hasPicker())
			return;
		File mounts = new File(getInstrumentation().getTargetContext().getFilesDir(), "mounts");
		File volume = new File(mounts, "USBDriveA1");
		assertTrue(volume.mkdirs());
		write(new File(volume, "usb.txt"), "usb");
		System.setProperty(USB_ROOT_PROPERTY, mounts.getPath());
		try {
			startPicker(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE));
			choose("USBDriveA1");
			choose("Use this folder");
			Uri tree = waitForResult(Activity.RESULT_OK).getData();
			String id = DocumentsContract.getTreeDocumentId(tree);
			assertEquals("USBDriveA1:", id);
			assertEquals(Arrays.asList("usb.txt text/plain 326"), children(tree, id));
		} finally {
			System.clearProperty(USB_ROOT_PROPERTY);
			deleteTree(mounts);
		}
	}

	public void testPersistedGrantsStayUntilTheRelease() throws Throwable {
		if (!hasPicker())
			return;
		Uri picked = pick(openText(), "b.txt");
		resolver.takePersistableUriPermission(picked, READ);
		resolver.takePersistableUriPermission(picked, 0);
		Uri tree = pick(openTree(FOLDER_ID), "Use this folder");
		resolver.takePersistableUriPermission(tree, READ | WRITE);
		assertEquals("[document:r, tree:rw]", persistedPermissions());
		resolver.releasePersistableUriPermission(tree, READ | WRITE);
		assertEquals("[document:r]", persistedPermissions());
	}

	public void testDeleteDropsThePersistedGrant() throws Throwable {
		if (!hasPicker())
			return;
		Uri uri = pick(create("new.txt"), "Save here");
		resolver.takePersistableUriPermission(uri, READ | WRITE);
		assertEquals("[document:rw]", persistedPermissions());
		assertTrue(DocumentsContract.deleteDocument(resolver, uri));
		assertEquals("[]", persistedPermissions());
	}
}
