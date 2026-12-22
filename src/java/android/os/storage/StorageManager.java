package android.os.storage;

import android.os.Environment;
import android.os.StatFs;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public class StorageManager {
	// AOSP: uuid -v5 ad99aa3d-308e-4191-a200-ebcab371c0ad default
	public static final UUID UUID_DEFAULT = UUID.fromString("41217664-9172-527a-b3d5-edabb50a7d69");
	private static final String FAT_UUID_PREFIX = "fafafafa-fafa-5afa-8afa-fafa";
	private static native String native_volumes();

	public StorageVolume[] getVolumeList() {
		return volumes();
	}

	/** @hide The internal storage, then the USB drives of the TV. */
	public static StorageVolume[] volumes() {
		ArrayList<StorageVolume> list = new ArrayList<StorageVolume>();
		list.add(new StorageVolume());
		String text = native_volumes();
		for (String line : text == null ? new String[0] : text.split("\n")) {
			int tab = line.indexOf('\t');
			if (tab <= 0)
				continue;
			String state = line.substring(tab + 1);
			if (state.equals("mounted_ro"))
				state = Environment.MEDIA_MOUNTED_READ_ONLY;
			String path = line.substring(0, tab);
			list.add(new StorageVolume(new File(path), false, fsUuid(path), state));
		}
		return list.toArray(new StorageVolume[list.size()]);
	}

	// The file system UUID of the device that is mounted at path, from /proc/mounts and /dev/disk/by-uuid, as vold reports it.
	private static String fsUuid(String path) {
		String device = null;
		try (BufferedReader reader = new BufferedReader(new FileReader("/proc/mounts"))) {
			String line;
			while ((line = reader.readLine()) != null) {
				String[] fields = line.split(" ");
				// AtlMounts adds a FUSE line without a real device for each drive.
				if (fields.length > 1 && fields[1].equals(path) && !fields[0].equals(android.atl.AtlMounts.FUSE_DEVICE))
					device = fields[0];
			}
		} catch (IOException e) {
			return null;
		}
		File[] links = device == null ? null : new File("/dev/disk/by-uuid").listFiles();
		if (links == null)
			return null;
		for (File link : links) {
			try {
				if (link.getCanonicalPath().equals(new File(device).getCanonicalPath()))
					return link.getName().toUpperCase(Locale.ROOT);
			} catch (IOException e) {
			}
		}
		return null;
	}

	public StorageVolume getStorageVolume(File file) {
		if (file == null)
			return null;
		String path = file.getAbsolutePath();
		for (StorageVolume volume : volumes()) {
			String root = volume.getPathFile().getAbsolutePath();
			if (path.equals(root) || path.startsWith(root + "/"))
				return volume;
		}
		return null;
	}

	public StorageVolume getStorageVolume(android.net.Uri uri) {
		java.util.List<String> segments = uri.getPathSegments();
		if (segments.isEmpty())
			throw new IllegalArgumentException("Missing volume name: " + uri);
		String volume = segments.get(0);
		if (volume.equals("external_primary") || volume.equals("external"))
			return getPrimaryStorageVolume();
		for (StorageVolume v : volumes())
			if (volume.equals(v.getMediaStoreVolumeName()))
				return v;
		throw new IllegalStateException("Unknown volume for " + uri);
	}

	public StorageVolume getPrimaryStorageVolume() {
		return new StorageVolume();
	}

	public List<StorageVolume> getRecentStorageVolumes() {
		return getStorageVolumes();
	}

	public List<StorageVolume> getStorageVolumes() {
		return Arrays.asList(getVolumeList());
	}

	// Each path that is not on a USB drive or in a kernel file system is on the internal storage.
	public UUID getUuidForPath(File path) throws IOException {
		String file = path.getCanonicalPath();
		if (file.equals("/") || file.matches("/(proc|sys|dev)(/.*)?"))
			throw new FileNotFoundException("Failed to find a storage device for " + path);
		StorageVolume volume = getStorageVolume(new File(file));
		return volume == null || volume.isPrimary() || volume.getUuid() == null ? UUID_DEFAULT : convert(volume.getUuid());
	}

	// AOSP gets the quota from installd, which shares free space between apps; no installd here
	public long getCacheQuotaBytes(UUID storageUuid) throws IOException {
		return new StatFs(Environment.getDataDirectory().getPath()).getAvailableBytes();
	}

	// AOSP also counts the cache files that installd can delete; there is no installd here
	public long getAllocatableBytes(UUID storageUuid) throws IOException {
		return new StatFs(pathOf(storageUuid).getPath()).getAvailableBytes();
	}

	public void allocateBytes(UUID storageUuid, long bytes) throws IOException {
		long available = getAllocatableBytes(storageUuid);
		if (bytes > available)
			throw new IOException("Failed to allocate " + bytes + " bytes; only " + available + " bytes are available");
	}

	public void allocateBytes(java.io.FileDescriptor fd, long bytes) throws IOException {
		try {
			android.system.Os.posix_fallocate(fd, 0, bytes);
		} catch (android.system.ErrnoException e) {
			throw new IOException("Failed to allocate " + bytes + " bytes", e);
		}
	}

	private static File pathOf(UUID storageUuid) throws FileNotFoundException {
		if (UUID_DEFAULT.equals(storageUuid))
			return Environment.getDataDirectory();
		String uuid = convert(storageUuid);
		for (StorageVolume volume : volumes())
			if (uuid.equalsIgnoreCase(volume.getUuid()))
				return volume.getPathFile();
		throw new FileNotFoundException("Failed to find a storage device for " + storageUuid);
	}

	public static final String UUID_PRIVATE_INTERNAL = null;

	public static String convert(UUID storageUuid) {
		if (UUID_DEFAULT.equals(storageUuid))
			return UUID_PRIVATE_INTERNAL;
		String uuid = storageUuid.toString();
		if (!uuid.startsWith(FAT_UUID_PREFIX))
			return uuid;
		String fat = uuid.substring(FAT_UUID_PREFIX.length()).toUpperCase(Locale.US);
		return fat.substring(0, 4) + "-" + fat.substring(4);
	}

	public static UUID convert(String storageUuid) {
		if (storageUuid == UUID_PRIVATE_INTERNAL)
			return UUID_DEFAULT;
		// FAT volumes of USB drives have a 32-bit number.
		if (storageUuid.length() == 9 && storageUuid.charAt(4) == '-')
			return UUID.fromString(FAT_UUID_PREFIX + storageUuid.replace("-", ""));
		return UUID.fromString(storageUuid);
	}

	public File translateAppToSystem(File file, int pid, int uid) {
		return file;
	}

	public File translateSystemToApp(File file, int pid, int uid) {
		return file;
	}
}
