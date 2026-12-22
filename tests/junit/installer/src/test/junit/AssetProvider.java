package test.junit;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Gives the APKs of the assets as content. */
public class AssetProvider extends ContentProvider {
	@Override
	public boolean onCreate() {
		return true;
	}

	@Override
	public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
		File file = new File(getContext().getCacheDir(), uri.getLastPathSegment());
		try (InputStream in = getContext().getAssets().open(file.getName()); OutputStream out = new FileOutputStream(file)) {
			byte[] buffer = new byte[8192];
			for (int count = in.read(buffer); count >= 0; count = in.read(buffer))
				out.write(buffer, 0, count);
		} catch (IOException e) {
			throw new FileNotFoundException(e.getMessage());
		}
		return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
	}

	@Override
	public String getType(Uri uri) {
		return "application/vnd.android.package-archive";
	}

	@Override
	public Cursor query(Uri uri, String[] columns, String where, String[] args, String order) {
		return null;
	}

	@Override
	public Uri insert(Uri uri, ContentValues values) {
		return null;
	}

	@Override
	public int delete(Uri uri, String where, String[] args) {
		return 0;
	}

	@Override
	public int update(Uri uri, ContentValues values, String where, String[] args) {
		return 0;
	}
}
