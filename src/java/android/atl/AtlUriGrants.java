package android.atl;

import android.content.Intent;
import android.content.UriPermission;
import android.net.Uri;
import android.os.Environment;
import android.provider.DocumentsContract;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class AtlUriGrants {
	private static final int MODES = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
	private static final Map<String, Integer> persistable = new HashMap<String, Integer>();

	private AtlUriGrants() {}

	private static File store() {
		return new File(new File(Environment.getExternalStorageDirectory(), AtlExternalStorageProvider.ATL_PRIVATE_DIR), "persisted_uri_permissions");
	}

	private static Map<String, long[]> load() {
		Map<String, long[]> persisted = new LinkedHashMap<String, long[]>();
		try {
			BufferedReader reader = new BufferedReader(new FileReader(store()));
			try {
				String line;
				while ((line = reader.readLine()) != null) {
					String[] fields = line.split(" ", 3);
					if (fields.length != 3)
						continue;
					try {
						persisted.put(fields[2], new long[] {Integer.parseInt(fields[0]), Long.parseLong(fields[1])});
					} catch (NumberFormatException e) {
						android.util.Slog.w("AtlUriGrants", "skipping a bad line: " + line);
					}
				}
			} finally {
				reader.close();
			}
		} catch (IOException e) {
		}
		return persisted;
	}

	private static void save(Map<String, long[]> persisted) {
		try {
			store().getParentFile().mkdirs();
			File tmp = new File(store().getPath() + ".tmp");
			FileOutputStream out = new FileOutputStream(tmp);
			try {
				StringBuilder text = new StringBuilder();
				for (Map.Entry<String, long[]> entry : persisted.entrySet())
					text.append(entry.getValue()[0]).append(' ').append(entry.getValue()[1]).append(' ').append(entry.getKey()).append('\n');
				out.write(text.toString().getBytes(StandardCharsets.UTF_8));
				out.getFD().sync();
			} finally {
				out.close();
			}
			if (!tmp.renameTo(store()))
				android.util.Slog.w("AtlUriGrants", "cannot rename " + tmp + " to " + store());
		} catch (IOException e) {
			android.util.Slog.w("AtlUriGrants", "cannot save the persisted grants: " + e);
		}
	}

	private static void checkModes(int modeFlags) {
		if ((modeFlags & ~MODES) != 0)
			throw new IllegalArgumentException("Requested flags 0x" + Integer.toHexString(modeFlags) + ", but only 0x" + Integer.toHexString(MODES) + " are allowed");
	}

	public static synchronized void grant(Uri uri, int flags) {
		if (uri == null || (flags & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) == 0)
			return;
		String key = uri.toString();
		Integer old = persistable.get(key);
		persistable.put(key, (old != null ? old : 0) | (flags & MODES));
	}

	public static synchronized void take(Uri uri, int modeFlags) {
		checkModes(modeFlags);
		String key = uri.toString();
		Map<String, long[]> persisted = load();
		long[] entry = persisted.get(key);
		Integer granted = persistable.get(key);
		int allowed = (granted != null ? granted : 0) | (entry != null ? (int)entry[0] : 0);
		if ((granted == null && entry == null) || (allowed & modeFlags) != modeFlags)
			throw new SecurityException("No persistable permission grants found for UID " + android.os.Process.myUid() + " and Uri " + key);
		if (modeFlags == 0)
			return;
		persisted.put(key, new long[] {(entry != null ? entry[0] : 0) | modeFlags, System.currentTimeMillis()});
		save(persisted);
	}

	public static synchronized void release(Uri uri, int modeFlags) {
		checkModes(modeFlags);
		String key = uri.toString();
		Map<String, long[]> persisted = load();
		long[] entry = persisted.get(key);
		Integer granted = persistable.get(key);
		if (entry == null && granted == null)
			throw new SecurityException("No permission grants found for UID " + android.os.Process.myUid() + " and Uri " + key);
		if (entry == null)
			return;
		entry[0] &= ~modeFlags;
		if (entry[0] == 0)
			persisted.remove(key);
		save(persisted);
	}

	private static boolean coversDocument(Uri uri, String authority, String docId) {
		if (!authority.equals(uri.getAuthority()))
			return false;
		String id;
		try {
			id = DocumentsContract.isTreeUri(uri) && uri.getPathSegments().size() == 2 ? DocumentsContract.getTreeDocumentId(uri) : DocumentsContract.getDocumentId(uri);
		} catch (IllegalArgumentException e) {
			return false;
		}
		return id.equals(docId) || id.startsWith(docId.endsWith("/") ? docId : docId + "/");
	}

	public static synchronized void revokeDocument(String authority, String docId) {
		Iterator<String> keys = persistable.keySet().iterator();
		while (keys.hasNext())
			if (coversDocument(Uri.parse(keys.next()), authority, docId))
				keys.remove();
		Map<String, long[]> persisted = load();
		boolean changed = false;
		Iterator<String> stored = persisted.keySet().iterator();
		while (stored.hasNext()) {
			if (coversDocument(Uri.parse(stored.next()), authority, docId)) {
				stored.remove();
				changed = true;
			}
		}
		if (changed)
			save(persisted);
	}

	public static synchronized List<UriPermission> list() {
		List<UriPermission> list = new ArrayList<UriPermission>();
		for (Map.Entry<String, long[]> entry : load().entrySet())
			list.add(new UriPermission(Uri.parse(entry.getKey()), (int)entry.getValue()[0], entry.getValue()[1]));
		return list;
	}
}
