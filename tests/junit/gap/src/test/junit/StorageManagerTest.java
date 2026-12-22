package test.junit;

import android.content.Context;
import android.net.Uri;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.test.InstrumentationTestCase;

public class StorageManagerTest extends InstrumentationTestCase {
	private StorageManager manager() {
		return (StorageManager) getInstrumentation().getTargetContext().getSystemService(Context.STORAGE_SERVICE);
	}

	public void testPrimaryMediaUriIsOnThePrimaryVolume() {
		StorageVolume volume = manager().getStorageVolume(Uri.parse("content://media/external_primary/images/media"));
		assertNotNull(volume);
		assertTrue(volume.isPrimary());
		assertEquals(manager().getPrimaryStorageVolume(), volume);
	}

	public void testUnknownVolumeThrows() {
		try {
			manager().getStorageVolume(Uri.parse("content://media/nope/images/media"));
			fail();
		} catch (IllegalStateException expected) {
		}
	}
}
