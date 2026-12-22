package android.atl;

import android.app.Application;
import android.content.Intent;
import android.net.Uri;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.util.Slog;
import java.io.File;
import java.util.HashMap;
import java.util.Map;

/** Tells the app when a USB drive is mounted or removed, as StorageManagerService does. */
public final class AtlStorages {
	private static final String TAG = "AtlStorages";
	private static Application application;
	private static Map<String, String> states = new HashMap<>();

	private AtlStorages() {}

	public static void start(Application app) {
		application = app;
		states = drives();
		if (!native_watch())
			Slog.w(TAG, "no watch of the storages");
	}

	private static Map<String, String> drives() {
		Map<String, String> map = new HashMap<>();
		for (StorageVolume volume : StorageManager.volumes())
			if (!volume.isPrimary())
				map.put(volume.getPath(), volume.getState());
		return map;
	}

	private static void onStoragesChanged() {
		Map<String, String> now = drives();
		for (Map.Entry<String, String> old : states.entrySet()) {
			String state = now.get(old.getKey());
			if (isMounted(old.getValue()) && !isMounted(state)) {
				Slog.i(TAG, "removed " + old.getKey());
				send(Intent.ACTION_MEDIA_EJECT, old.getKey());
				send(Intent.ACTION_MEDIA_UNMOUNTED, old.getKey());
				send(Intent.ACTION_MEDIA_BAD_REMOVAL, old.getKey());
			}
		}
		for (Map.Entry<String, String> drive : now.entrySet()) {
			if (isMounted(drive.getValue()) && !isMounted(states.get(drive.getKey()))) {
				Slog.i(TAG, "mounted " + drive.getKey());
				send(Intent.ACTION_MEDIA_MOUNTED, drive.getKey());
			}
		}
		states = now;
	}

	private static boolean isMounted(String state) {
		return Environment.MEDIA_MOUNTED.equals(state) || Environment.MEDIA_MOUNTED_READ_ONLY.equals(state);
	}

	private static void send(String action, String path) {
		application.sendBroadcast(new Intent(action, Uri.fromFile(new File(path))));
	}

	private static native boolean native_watch();
}
