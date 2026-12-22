package test.junit;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import junit.framework.TestCase;

public class ContentProviderTest extends TestCase {
	private static class Provider extends ContentProvider {
		@Override
		public boolean onCreate() {
			return true;
		}

		@Override
		public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
			return null;
		}

		@Override
		public String getType(Uri uri) {
			return null;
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

	public void testPipeHelperWritesInTheBackground() throws Exception {
		final Thread caller = Thread.currentThread();
		final boolean[] other = {false};
		Uri uri = Uri.parse("content://test.junit/item");
		Bundle opts = new Bundle();
		ParcelFileDescriptor fd = new Provider().openPipeHelper(uri, "text/plain", opts, "payload", new ContentProvider.PipeDataWriter<String>() {
			@Override
			public void writeDataToPipe(ParcelFileDescriptor output, Uri u, String mimeType, Bundle o, String args) {
				other[0] = Thread.currentThread() != caller;
				try (FileOutputStream out = new FileOutputStream(output.getFileDescriptor())) {
					out.write((u + " " + mimeType + " " + args).getBytes("UTF-8"));
				} catch (IOException e) {
					throw new RuntimeException(e);
				}
			}
		});
		ByteArrayOutputStream read = new ByteArrayOutputStream();
		try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(fd)) {
			byte[] buffer = new byte[256];
			int count;
			while ((count = in.read(buffer)) != -1)
				read.write(buffer, 0, count);
		}
		assertEquals("content://test.junit/item text/plain payload", read.toString("UTF-8"));
		assertTrue(other[0]);
	}
}
