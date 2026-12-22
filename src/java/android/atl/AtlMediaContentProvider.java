package android.atl;

import android.content.ContentProvider;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

// Nothing indexes the storage, so the provider knows only the files that the app inserts or gives to the media scanner.
public class AtlMediaContentProvider extends ContentProvider {

	@Override
	public boolean onCreate() {
		return true;
	}

	private static final String[] DEFAULT_PROJECTION = {
		"_id", "_data", "_size", "_display_name", "title", "mime_type", "media_type",
		"date_added", "date_modified", "datetaken", "width", "height", "orientation",
		"bucket_id", "bucket_display_name", "relative_path", "volume_name", "is_pending",
	};

	private static boolean isItem(Uri uri) {
		String last = uri.getLastPathSegment();
		if (last == null || last.isEmpty())
			return false;
		for (int i = 0; i < last.length(); i++)
			if (!Character.isDigit(last.charAt(i)))
				return false;
		return true;
	}

	private static final String[] COLUMNS = {
		"_id INTEGER PRIMARY KEY AUTOINCREMENT", "_data TEXT UNIQUE", "_size INTEGER", "_display_name TEXT", "title TEXT", "mime_type TEXT",
		"media_type INTEGER", "date_added INTEGER", "date_modified INTEGER", "datetaken INTEGER", "width INTEGER", "height INTEGER",
		"orientation INTEGER", "duration INTEGER", "artist TEXT", "album TEXT", "album_artist TEXT", "bucket_id INTEGER",
		"bucket_display_name TEXT", "relative_path TEXT", "volume_name TEXT", "owner_package_name TEXT", "is_pending INTEGER DEFAULT 0",
		"is_trashed INTEGER DEFAULT 0", "is_favorite INTEGER DEFAULT 0", "is_download INTEGER DEFAULT 0", "is_drm INTEGER DEFAULT 0",
		"is_music INTEGER DEFAULT 0",
	};
	private static final Set<String> COLUMN_NAMES = new HashSet<>();
	static {
		for (String column : COLUMNS)
			COLUMN_NAMES.add(column.substring(0, column.indexOf(' ')));
	}

	// null until the app inserts or scans a file
	private SQLiteDatabase files;
	// items that the app opened for writing, so their size and metadata can be old
	private final Set<Long> written = new HashSet<>();

	private synchronized SQLiteDatabase files(boolean create) {
		if (files != null)
			return files;
		File path = new File(getContext().getDataDir(), "atl_media.db");
		if (!create && !path.exists())
			return null;
		files = SQLiteDatabase.openOrCreateDatabase(path, null);
		files.execSQL("CREATE TABLE IF NOT EXISTS files (" + String.join(", ", COLUMNS) + ")");
		List<String> missing = new ArrayList<>();
		try (Cursor cursor = files.query("files", new String[] {"_data"}, null, null, null, null, null)) {
			while (cursor.moveToNext())
				if (!new File(cursor.getString(0)).exists())
					missing.add(cursor.getString(0));
		}
		for (String file : missing)
			files.delete("files", "_data = ?", new String[] {file});
		return files;
	}

	private void readWrittenItems() {
		Long[] ids;
		synchronized (written) {
			ids = written.toArray(new Long[0]);
			written.clear();
		}
		for (long id : ids) {
			File file = fileOf(ContentUris.withAppendedId(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), id));
			if (file != null)
				scanFile(file.getPath());
		}
	}

	private static String where(Uri uri, String selection) {
		List<String> segments = uri.getPathSegments();
		String where = "1";
		switch (segments.size() > 1 ? segments.get(1) : "") {
			case "images":
				where = "media_type = " + MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE;
				break;
			case "audio":
				where = "media_type = " + MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO;
				break;
			case "video":
				where = "media_type = " + MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO;
				break;
			case "downloads":
				where = "is_download = 1";
				break;
			case "file":
				break;
			default:
				where = "0";
		}
		// "audio/media" holds the files; the other audio collections are lists of albums, artists and genres
		if (segments.size() > 2 && !isItem(uri) && !"media".equals(segments.get(2)))
			where = "0";
		if (isItem(uri))
			where += " AND _id = " + ContentUris.parseId(uri);
		return selection == null || selection.isEmpty() ? where : where + " AND (" + selection + ")";
	}

	@Override
	public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
		String[] names = projection != null ? projection : DEFAULT_PROJECTION;
		SQLiteDatabase db = files(false);
		if (db == null)
			return new MatrixCursor(names);
		readWrittenItems();
		String[] columns = names.clone();
		for (int i = 0; i < columns.length; i++)
			if (columns[i].matches("\\w+") && !COLUMN_NAMES.contains(columns[i]))
				columns[i] = "NULL AS " + columns[i];
		try {
			Cursor cursor = db.query("files", columns, where(uri, selection), selectionArgs, null, null, sortOrder);
			cursor.getCount();
			return cursor;
		} catch (SQLiteException e) {
			// the selection names a column that only the Android database has
			return new MatrixCursor(names);
		}
	}

	private static String mimeTypeOf(String name) {
		String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT));
		return type != null ? type : "application/octet-stream";
	}

	private static int mediaTypeOf(String mimeType) {
		if (mimeType.startsWith("image/"))
			return MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE;
		if (mimeType.startsWith("audio/"))
			return MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO;
		if (mimeType.startsWith("video/"))
			return MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO;
		return MediaStore.Files.FileColumns.MEDIA_TYPE_NONE;
	}

	private Uri scanFile(String path) {
		File file = new File(path);
		if (!file.isFile()) {
			SQLiteDatabase db = files(false);
			if (db != null)
				db.delete("files", "_data = ?", new String[] {path});
			return null;
		}
		String name = file.getName();
		int dot = name.lastIndexOf('.');
		String mimeType = mimeTypeOf(name);
		File parent = file.getParentFile();
		ContentValues values = new ContentValues();
		values.put("_data", path);
		values.put("_size", file.length());
		values.put("_display_name", name);
		values.put("title", dot > 0 ? name.substring(0, dot) : name);
		values.put("mime_type", mimeType);
		values.put("media_type", mediaTypeOf(mimeType));
		values.put("date_modified", file.lastModified() / 1000);
		values.put("volume_name", MediaStore.VOLUME_EXTERNAL_PRIMARY);
		values.put("owner_package_name", getContext().getPackageName());
		values.put("bucket_id", parent.getPath().toLowerCase(Locale.ROOT).hashCode());
		values.put("bucket_display_name", parent.getName());
		String root = Environment.getExternalStorageDirectory().getPath() + "/";
		if (path.startsWith(root)) {
			String relative = path.substring(root.length(), path.length() - name.length());
			values.put("relative_path", relative.isEmpty() ? "/" : relative);
			values.put("is_download", relative.startsWith(Environment.DIRECTORY_DOWNLOADS + "/") ? 1 : 0);
		}
		Uri collection;
		if (mimeType.startsWith("image/")) {
			collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
			BitmapFactory.Options options = new BitmapFactory.Options();
			options.inJustDecodeBounds = true;
			BitmapFactory.decodeFile(path, options);
			if (options.outWidth > 0) {
				values.put("width", options.outWidth);
				values.put("height", options.outHeight);
			}
		} else if (mimeType.startsWith("audio/")) {
			collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
			values.put("is_music", 1);
			readMetadata(path, values);
		} else if (mimeType.startsWith("video/")) {
			collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
			readMetadata(path, values);
		} else {
			collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
		}
		long id = -1;
		SQLiteDatabase db = files(true);
		db.beginTransaction();
		try {
			if (db.update("files", values, "_data = ?", new String[] {path}) == 0) {
				values.put("date_added", System.currentTimeMillis() / 1000);
				id = db.insert("files", null, values);
			} else {
				try (Cursor cursor = db.query("files", new String[] {"_id"}, "_data = ?", new String[] {path}, null, null, null)) {
					if (cursor.moveToFirst())
						id = cursor.getLong(0);
				}
			}
			db.setTransactionSuccessful();
		} finally {
			db.endTransaction();
		}
		if (id < 0)
			return null;
		Uri item = ContentUris.withAppendedId(collection, id);
		getContext().getContentResolver().notifyChange(item, null);
		return item;
	}

	private static void readMetadata(String path, ContentValues values) {
		MediaMetadataRetriever retriever = new MediaMetadataRetriever();
		try {
			retriever.setDataSource(path);
			putMetadata(values, "duration", retriever, MediaMetadataRetriever.METADATA_KEY_DURATION);
			putMetadata(values, "width", retriever, MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
			putMetadata(values, "height", retriever, MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
			putMetadata(values, "title", retriever, MediaMetadataRetriever.METADATA_KEY_TITLE);
			putMetadata(values, "artist", retriever, MediaMetadataRetriever.METADATA_KEY_ARTIST);
			putMetadata(values, "album", retriever, MediaMetadataRetriever.METADATA_KEY_ALBUM);
			putMetadata(values, "album_artist", retriever, MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST);
		} catch (RuntimeException e) {
			// a file without readable metadata stays in the list
		} finally {
			try {
				retriever.release();
			} catch (IOException e) {
				throw new IllegalStateException(e);
			}
		}
	}

	private static void putMetadata(ContentValues values, String column, MediaMetadataRetriever retriever, int key) {
		String value = retriever.extractMetadata(key);
		if (value != null && !value.isEmpty())
			values.put(column, value);
	}

	private File fileOf(Uri uri) {
		SQLiteDatabase db = files(false);
		if (db == null || !isItem(uri))
			return null;
		try (Cursor cursor = db.query("files", new String[] {"_data"}, where(uri, null), null, null, null, null)) {
			return cursor.moveToFirst() ? new File(cursor.getString(0)) : null;
		}
	}

	@Override
	public String getType(Uri uri) {
		List<String> segments = uri.getPathSegments();
		if (isItem(uri)) {
			try (Cursor cursor = query(uri, new String[] {"mime_type"}, null, null, null)) {
				return cursor.moveToFirst() ? cursor.getString(0) : null;
			}
		}
		if (segments.size() < 2)
			return null;
		switch (segments.get(1)) {
			case "images":
				return "vnd.android.cursor.dir/image";
			case "audio":
				return "vnd.android.cursor.dir/audio";
			case "video":
				return "vnd.android.cursor.dir/video";
			case "downloads":
				return "vnd.android.cursor.dir/download";
			default:
				return null;
		}
	}

	@Override
	public Bundle call(String method, String arg, Bundle extras) {
		Bundle result = new Bundle();
		switch (method) {
			case MediaStore.SCAN_FILE_CALL:
				result.putParcelable(Intent.EXTRA_STREAM, scanFile(arg));
				break;
			case MediaStore.GET_VERSION_CALL:
				result.putString(Intent.EXTRA_TEXT, "0");
				break;
			case MediaStore.GET_GENERATION_CALL:
				result.putLong(Intent.EXTRA_INDEX, 0);
				break;
			case MediaStore.GET_REDACTED_MEDIA_URI_LIST_CALL:
				result.putParcelableArrayList(MediaStore.EXTRA_URI_LIST, new ArrayList<Uri>());
				break;
		}
		return result;
	}

	@Override
	public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
		File file = fileOf(uri);
		if (file == null)
			throw new FileNotFoundException("No item at " + uri);
		if (mode.indexOf('w') >= 0) {
			synchronized (written) {
				written.add(ContentUris.parseId(uri));
			}
		}
		return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode));
	}

	@Override
	public Uri insert(Uri uri, ContentValues initialValues) {
		List<String> segments = uri.getPathSegments();
		String kind = segments.size() > 1 ? segments.get(1) : "";
		String directory;
		String defaultType = null;
		switch (kind) {
			case "images":
				directory = Environment.DIRECTORY_PICTURES;
				defaultType = "image/jpeg";
				break;
			case "audio":
				directory = Environment.DIRECTORY_MUSIC;
				defaultType = "audio/mpeg";
				break;
			case "video":
				directory = Environment.DIRECTORY_MOVIES;
				defaultType = "video/mp4";
				break;
			case "downloads":
			case "file":
				directory = Environment.DIRECTORY_DOWNLOADS;
				break;
			default:
				return null;
		}
		if (isItem(uri) || (segments.size() > 2 && !"media".equals(segments.get(2))))
			return null;
		ContentValues values = initialValues != null ? new ContentValues(initialValues) : new ContentValues();
		File file;
		String data = values.getAsString("_data");
		if (data != null) {
			file = new File(data);
		} else {
			String name = values.getAsString("_display_name");
			if (name == null || name.isEmpty())
				name = String.valueOf(System.currentTimeMillis());
			name = name.replace('/', '_');
			String relative = values.getAsString("relative_path");
			File parent = new File(Environment.getExternalStorageDirectory(), relative != null ? relative : directory);
			String mimeType = values.getAsString("mime_type");
			file = uniqueFile(parent, name, mimeType != null ? mimeType : defaultType);
		}
		file.getParentFile().mkdirs();
		try {
			file.createNewFile();
			String path = file.getCanonicalPath();
			Uri scanned = scanFile(path);
			if (scanned == null)
				return null;
			values.put("_data", path);
			if (defaultType != null)
				values.put("media_type", mediaTypeOf(defaultType));
			if ("downloads".equals(kind))
				values.put("is_download", 1);
			values.remove("relative_path");
			values.remove("_display_name");
			values.remove("_id");
			values.keySet().retainAll(COLUMN_NAMES);
			long id = ContentUris.parseId(scanned);
			files(true).update("files", values, "_id = " + id, null);
			return ContentUris.withAppendedId(uri, id);
		} catch (IOException e) {
			throw new IllegalStateException("Cannot make " + file, e);
		}
	}

	private static File uniqueFile(File parent, String name, String mimeType) {
		int dot = name.lastIndexOf('.');
		MimeTypeMap types = MimeTypeMap.getSingleton();
		String extension = dot > 0 ? name.substring(dot + 1) : null;
		String base = dot > 0 ? name.substring(0, dot) : name;
		if (mimeType != null && (extension == null || !mimeType.equals(types.getMimeTypeFromExtension(extension.toLowerCase(Locale.ROOT))))) {
			String other = types.getExtensionFromMimeType(mimeType);
			if (other != null) {
				base = name;
				extension = other;
			}
		}
		String end = extension != null ? "." + extension : "";
		File file = new File(parent, base + end);
		for (int i = 1; file.exists(); i++)
			file = new File(parent, base + " (" + i + ")" + end);
		return file;
	}

	@Override
	public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
		if (isItem(uri) && fileOf(uri) == null)
			throw new SecurityException("No access to " + uri);
		SQLiteDatabase db = files(false);
		if (db == null)
			return 0;
		ContentValues known = new ContentValues(values);
		known.keySet().retainAll(COLUMN_NAMES);
		known.remove("_id");
		known.remove("_data");
		return known.isEmpty() ? 0 : db.update("files", known, where(uri, selection), selectionArgs);
	}

	@Override
	public int delete(Uri uri, String selection, String[] selectionArgs) {
		if (isItem(uri) && fileOf(uri) == null)
			throw new SecurityException("No access to " + uri);
		SQLiteDatabase db = files(false);
		if (db == null)
			return 0;
		String where = where(uri, selection);
		try (Cursor cursor = db.query("files", new String[] {"_data"}, where, selectionArgs, null, null, null)) {
			while (cursor.moveToNext())
				new File(cursor.getString(0)).delete();
		}
		return db.delete("files", where, selectionArgs);
	}
}
