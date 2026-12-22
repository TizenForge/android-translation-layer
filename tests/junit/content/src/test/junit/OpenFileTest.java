package test.junit;

import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.test.InstrumentationTestCase;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

public class OpenFileTest extends InstrumentationTestCase {
	private static final Uri WHOLE = Uri.parse("content://test.junit.files/whole");
	private static final Uri PART = Uri.parse("content://test.junit.files/part");
	private static final Uri ASSET = Uri.parse("content://test.junit.files/asset");
	private static final Uri BARE = Uri.parse("content://test.junit.bare/x");
	private static final Uri UNKNOWN = Uri.parse("content://test.junit.unknown/x");

	private static final List<String> calls = new ArrayList<>();

	public static class BareProvider extends ContentProvider {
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
			return "text/plain";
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

	public static class FileProvider extends BareProvider {
		private ParcelFileDescriptor open(String mode) throws FileNotFoundException {
			File file = new File(getContext().getCacheDir(), "open-file.txt");
			try (FileOutputStream out = new FileOutputStream(file)) {
				out.write("0123456789".getBytes());
			} catch (IOException e) {
				throw new FileNotFoundException(e.toString());
			}
			return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode));
		}

		@Override
		public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
			calls.add("file " + mode);
			return open(mode);
		}

		@Override
		public AssetFileDescriptor openAssetFile(Uri uri, String mode) throws FileNotFoundException {
			calls.add("asset " + mode);
			if (uri.equals(PART))
				return new AssetFileDescriptor(open("r"), 2, 4);
			if (uri.equals(ASSET))
				return new AssetFileDescriptor(open(mode), 0, AssetFileDescriptor.UNKNOWN_LENGTH);
			return super.openAssetFile(uri, mode);
		}

		@Override
		public AssetFileDescriptor openTypedAssetFile(Uri uri, String mimeTypeFilter, Bundle opts) throws FileNotFoundException {
			calls.add("typed " + mimeTypeFilter);
			return super.openTypedAssetFile(uri, mimeTypeFilter, opts);
		}
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		calls.clear();
	}

	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	private ContentResolver resolver() {
		return context().getContentResolver();
	}

	private static String read(InputStream stream) throws IOException {
		StringBuilder text = new StringBuilder();
		int c;
		while ((c = stream.read()) >= 0)
			text.append((char)c);
		stream.close();
		return text.toString();
	}

	private static String read(ParcelFileDescriptor file) throws IOException {
		return read(new ParcelFileDescriptor.AutoCloseInputStream(file));
	}

	private static void assertRange(AssetFileDescriptor file, long start, long length, String text) throws IOException {
		assertEquals(start, file.getStartOffset());
		assertEquals(length, file.getDeclaredLength());
		assertEquals(text, read(file.createInputStream()));
	}

	private static void assertCalls(String expected) {
		assertEquals(expected, calls.toString());
		calls.clear();
	}

	public void testReadAsksForAnyType() throws Exception {
		assertEquals("0123456789", read(resolver().openFileDescriptor(WHOLE, "r")));
		assertCalls("[typed */*, asset r, file r]");
		assertEquals("0123456789", read(resolver().openFileDescriptor(ASSET, "r")));
		assertCalls("[typed */*, asset r]");
		assertEquals("0123456789", read(resolver().openInputStream(WHOLE)));
		assertCalls("[typed */*, asset r, file r]");
		assertEquals("0123456789", read(resolver().openInputStream(ASSET)));
		assertCalls("[typed */*, asset r]");
	}

	public void testWriteOpensTheAssetFile() throws Exception {
		resolver().openFileDescriptor(WHOLE, "rw").close();
		assertCalls("[asset rw, file rw]");
		resolver().openFileDescriptor(ASSET, "rw").close();
		assertCalls("[asset rw]");
		OutputStream out = resolver().openOutputStream(ASSET);
		out.write('x');
		out.close();
		assertCalls("[asset w]");
		resolver().openOutputStream(WHOLE, "wa").close();
		assertCalls("[asset wa, file wa]");
		AssetFileDescriptor file = resolver().openAssetFileDescriptor(WHOLE, "w");
		assertEquals(0, file.getStartOffset());
		assertEquals(AssetFileDescriptor.UNKNOWN_LENGTH, file.getDeclaredLength());
		file.close();
		assertCalls("[asset w, file w]");
	}

	public void testPartOfAFileIsNoWholeFile() throws Exception {
		try {
			resolver().openFileDescriptor(PART, "r");
			fail();
		} catch (FileNotFoundException e) {
			assertEquals("Not a whole file", e.getMessage());
		}
		assertEquals("2345", read(resolver().openInputStream(PART)));
		assertRange(resolver().openAssetFileDescriptor(PART, "r"), 2, 4, "2345");
	}

	public void testTypedFileMustMatchTheTypeOfTheProvider() throws Exception {
		long unknown = AssetFileDescriptor.UNKNOWN_LENGTH;
		assertRange(resolver().openTypedAssetFileDescriptor(WHOLE, "text/*", null), 0, unknown, "0123456789");
		assertCalls("[typed text/*, asset r, file r]");
		assertRange(resolver().openTypedAssetFile(WHOLE, "text/plain", null, null), 0, unknown, "0123456789");
		assertCalls("[typed text/plain, asset r, file r]");
		assertRange(resolver().openTypedAssetFileDescriptor(PART, "*/*", null, null), 2, 4, "2345");
		assertCalls("[typed */*, asset r]");
		try {
			resolver().openTypedAssetFileDescriptor(WHOLE, "image/png", null);
			fail();
		} catch (FileNotFoundException e) {
			assertEquals("Can't open " + WHOLE + " as type image/png", e.getMessage());
		}
		assertCalls("[typed image/png]");
	}

	public void testProviderWithoutFiles() throws Exception {
		String message = "No files supported by provider at " + BARE;
		for (int i = 0; i < 5; i++) {
			try {
				if (i == 0)
					resolver().openFileDescriptor(BARE, "r");
				else if (i == 1)
					resolver().openFileDescriptor(BARE, "w");
				else if (i == 2)
					resolver().openInputStream(BARE);
				else if (i == 3)
					resolver().openTypedAssetFileDescriptor(BARE, "text/plain", null);
				else
					new BareProvider().openFile(BARE, "r");
				fail("call " + i);
			} catch (FileNotFoundException e) {
				assertEquals("call " + i, message, e.getMessage());
			}
		}
		try {
			resolver().openTypedAssetFile(BARE, "image/*", null, null);
			fail();
		} catch (FileNotFoundException e) {
			assertEquals("Can't open " + BARE + " as type image/*", e.getMessage());
		}
	}

	public void testUnknownAuthorityHasNoFile() throws Exception {
		for (int i = 0; i < 3; i++) {
			try {
				if (i == 0)
					resolver().openInputStream(UNKNOWN);
				else if (i == 1)
					resolver().openFileDescriptor(UNKNOWN, "r");
				else
					resolver().openAssetFileDescriptor(UNKNOWN, "r");
				fail("call " + i);
			} catch (FileNotFoundException expected) {
			}
		}
	}

	public void testUnknownAuthorityRefusesAWrite() {
		for (int i = 0; i < 3; i++) {
			try {
				if (i == 0)
					resolver().insert(UNKNOWN, new ContentValues());
				else if (i == 1)
					resolver().update(UNKNOWN, new ContentValues(), null, null);
				else
					resolver().delete(UNKNOWN, null, null);
				fail("call " + i);
			} catch (IllegalArgumentException expected) {
			}
		}
	}

	public void testResourceUriOpensTheResource() throws Exception {
		String base = "android.resource://" + context().getPackageName() + "/";
		int id = context().getResources().getIdentifier("paths", "xml", context().getPackageName());
		byte[] binaryXml = {3, 0, 8, 0};
		String[] paths = {base + id, base + "xml/paths"};
		for (String path : paths) {
			InputStream stream = resolver().openInputStream(Uri.parse(path));
			for (byte b : binaryXml)
				assertEquals(path, b, stream.read());
			stream.close();
		}
		try {
			resolver().openInputStream(Uri.parse(base + "xml/none"));
			fail();
		} catch (FileNotFoundException expected) {
		}
	}
}
