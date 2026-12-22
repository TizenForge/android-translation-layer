package android.os.storage;

import android.content.Context;
import android.os.Environment;
import java.io.File;

public class StorageVolume {
	private final File directory;
	private final boolean primary;
	private final String uuid;
	private final String state;

	// The internal storage of the app, which is the primary volume.
	public StorageVolume() {
		this(null, true, null, Environment.MEDIA_MOUNTED);
	}

	StorageVolume(File directory, boolean primary, String uuid, String state) {
		this.directory = directory;
		this.primary = primary;
		this.uuid = uuid;
		this.state = state;
	}

	public boolean isPrimary() { return primary; }

	@Override
	public boolean equals(Object obj) {
		return obj instanceof StorageVolume && getPath().equals(((StorageVolume) obj).getPath());
	}

	@Override
	public int hashCode() {
		return getPath().hashCode();
	}
	public boolean isRemovable() { return !primary; }
	public boolean isEmulated() { return primary; }
	public String getPath() { return getPathFile().getPath(); }
	public File getPathFile() { return primary ? Environment.getExternalStorageDirectory() : directory; }
	public File getDirectory() {
		String s = getState();
		return Environment.MEDIA_MOUNTED.equals(s) || Environment.MEDIA_MOUNTED_READ_ONLY.equals(s) ? getPathFile() : null;
	}
	public String getDescription(Context context) { return primary ? "Internal storage" : "USB drive"; }
	/** @hide */
	public String getUserLabel() { return getDescription(null); }
	/** @hide */
	public String getId() { return primary ? "emulated" : uuid; }
	public String getUuid() { return uuid; }
	public String getState() { return state; }
	// The TV has no dialog for the access to a folder.
	public android.content.Intent createAccessIntent(String directoryName) { return null; }
	public long getMaxFileSize() { return 0; }
	public String getMediaStoreVolumeName() { return primary ? "external_primary" : uuid == null ? null : uuid.toLowerCase(java.util.Locale.ROOT); }

	@Override
	public String toString() {
		return "StorageVolume: " + getDescription(null) + " " + getPath();
	}
}
