package android.atl;

import android.app.DownloadManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

public class AtlDownloadsContentProvider extends ContentProvider {

	@Override
	public boolean onCreate() {
		return true;
	}

	private static boolean isDownloadsPath(String segment) {
		return "all_downloads".equals(segment) || "my_downloads".equals(segment);
	}

	private static long downloadId(Uri uri) {
		List<String> segments = uri.getPathSegments();
		if (segments.size() != 2 || !isDownloadsPath(segments.get(0)))
			return -1;
		try {
			return Long.parseLong(segments.get(1));
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	@Override
	public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
		return DownloadManager.atl_query_download(downloadId(uri), projection);
	}

	@Override
	public String getType(Uri uri) {
		List<String> segments = uri.getPathSegments();
		if (segments.size() == 1 && isDownloadsPath(segments.get(0)))
			return "vnd.android.cursor.dir/download";
		long id = downloadId(uri);
		return id < 0 ? null : DownloadManager.atl_get_type(id);
	}

	@Override
	public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
		File file = DownloadManager.atl_get_file(downloadId(uri));
		if (file == null)
			throw new FileNotFoundException("No filename found for " + uri);
		return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode));
	}

	@Override
	public Uri insert(Uri uri, ContentValues values) {
		return null;
	}

	@Override
	public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
		return 0;
	}

	@Override
	public int delete(Uri uri, String selection, String[] selectionArgs) {
		return 0;
	}
}
