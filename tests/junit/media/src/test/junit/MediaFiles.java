package test.junit;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

final class MediaFiles {
	private MediaFiles() {}

	static int raw(Context context, String name) {
		return context.getResources().getIdentifier(name, "raw", context.getPackageName());
	}

	static Uri resource(Context context, String name) {
		return Uri.parse("android.resource://" + context.getPackageName() + "/raw/" + name);
	}

	static Uri provided(Context context, String name) {
		return Uri.parse("content://" + context.getPackageName() + ".files/" + name);
	}

	private static byte[] read(InputStream in) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] buffer = new byte[4096];
		for (int n = in.read(buffer); n > 0; n = in.read(buffer))
			out.write(buffer, 0, n);
		in.close();
		return out.toByteArray();
	}

	static byte[] asset(Context context, String name) throws IOException {
		return read(context.getAssets().open(name));
	}

	private static File write(Context context, String name, byte[] data) throws IOException {
		File file = new File(context.getCacheDir(), name);
		FileOutputStream out = new FileOutputStream(file);
		out.write(data);
		out.close();
		return file;
	}

	static File assetFile(Context context, String name) throws IOException {
		return write(context, name, asset(context, name));
	}

	public static class Provider extends ContentProvider {
		@Override
		public boolean onCreate() {
			return true;
		}

		@Override
		public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
			String name = uri.getLastPathSegment();
			int id = raw(getContext(), name);
			if (id == 0)
				throw new FileNotFoundException(uri.toString());
			try {
				File file = write(getContext(), "provided-" + name, read(getContext().getResources().openRawResource(id)));
				return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
			} catch (IOException e) {
				throw new FileNotFoundException(e.toString());
			}
		}

		@Override
		public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
			return null;
		}

		@Override
		public String getType(Uri uri) {
			return "audio/mp4";
		}

		@Override
		public Uri insert(Uri uri, ContentValues values) {
			return null;
		}

		@Override
		public int delete(Uri uri, String selection, String[] selectionArgs) {
			return 0;
		}

		@Override
		public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
			return 0;
		}
	}
}
