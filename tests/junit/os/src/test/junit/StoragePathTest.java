package test.junit;

import android.content.Context;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.test.AndroidTestCase;
import java.io.File;
import java.io.IOException;

public class StoragePathTest extends AndroidTestCase {
	private StorageManager storage;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		storage = (StorageManager)getContext().getSystemService(Context.STORAGE_SERVICE);
	}

	public void testVolumeOfAPath() {
		assertNull(storage.getStorageVolume((File)null));
		assertNull(storage.getStorageVolume(new File("/system")));
		assertTrue(storage.getStorageVolume(Environment.getExternalStorageDirectory()).isPrimary());
	}

	public void testKernelFilesHaveNoStorage() throws Exception {
		assertEquals(StorageManager.UUID_DEFAULT, storage.getUuidForPath(getContext().getDataDir()));
		assertEquals(StorageManager.UUID_DEFAULT, storage.getUuidForPath(getContext().getCacheDir()));
		for (String path : new String[] {"/", "/proc/self"}) {
			try {
				storage.getUuidForPath(new File(path));
				fail(path);
			} catch (IOException expected) {
			}
		}
	}

	public void testDownloadCacheIsAFolder() {
		assertTrue(Environment.getDownloadCacheDirectory().isDirectory());
	}
}
