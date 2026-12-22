package test.junit;

import android.content.Context;
import android.content.SharedPreferences;
import android.test.InstrumentationTestCase;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;

public class ContextFilesTest extends InstrumentationTestCase {
	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	private void write(String name, int mode, char c) throws Exception {
		FileOutputStream out = context().openFileOutput(name, mode);
		out.write(c);
		out.close();
	}

	public void testOpenFileOutputCanAppend() throws Exception {
		write("append.txt", Context.MODE_PRIVATE, 'a');
		write("append.txt", Context.MODE_APPEND, 'b');
		InputStream in = context().openFileInput("append.txt");
		byte[] buffer = new byte[8];
		assertEquals(2, in.read(buffer));
		assertEquals("ab", new String(buffer, 0, 2));
		in.close();
		assertEquals(2, new File(context().getFilesDir(), "append.txt").length());
		assertTrue(context().deleteFile("append.txt"));
	}

	public void testFileNameHasNoSeparator() throws Exception {
		try {
			context().openFileOutput("a/b.txt", Context.MODE_PRIVATE);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testDeleteFileRemovesTheFileFromTheList() throws Exception {
		write("delete.txt", Context.MODE_PRIVATE, 'a');
		assertTrue(Arrays.asList(context().fileList()).contains("delete.txt"));
		assertTrue(context().deleteFile("delete.txt"));
		assertFalse(Arrays.asList(context().fileList()).contains("delete.txt"));
		assertFalse(context().deleteFile("delete.txt"));
	}

	public void testFoldersExist() {
		assertEquals("code_cache", context().getCodeCacheDir().getName());
		assertTrue(context().getCodeCacheDir().isDirectory());
		File folder = context().getDir("x", Context.MODE_PRIVATE);
		assertEquals(new File(context().getDataDir(), "app_x"), folder);
		assertTrue(folder.isDirectory());
	}

	public void testDeleteDatabaseRemovesTheSideFiles() throws Exception {
		File database = context().getDatabasePath("delete.db");
		database.getParentFile().mkdirs();
		String[] suffixes = {"", "-journal", "-shm", "-wal"};
		for (String suffix : suffixes)
			new FileOutputStream(database + suffix).close();
		assertTrue(context().deleteDatabase("delete.db"));
		for (String suffix : suffixes)
			assertFalse(suffix, new File(database + suffix).exists());
		assertFalse(context().deleteDatabase("delete.db"));
	}

	private void assertExternal(String tail, File folder, File[] folders) {
		assertTrue(folder.getPath(), folder.getPath().endsWith("/Android/" + tail.replace("PACKAGE", context().getPackageName())));
		assertTrue(folder.isDirectory());
		assertEquals(folder, folders[0]);
	}

	public void testExternalFoldersBelongToThePackage() {
		File files = context().getExternalFilesDir(null);
		assertExternal("data/PACKAGE/files", files, context().getExternalFilesDirs(null));
		assertExternal("data/PACKAGE/files/Movies", context().getExternalFilesDir("Movies"), context().getExternalFilesDirs("Movies"));
		assertExternal("data/PACKAGE/cache", context().getExternalCacheDir(), context().getExternalCacheDirs());
		File[] media = context().getExternalMediaDirs();
		assertExternal("media/PACKAGE", media[0], media);
		assertFalse(files.equals(context().getFilesDir()));
		assertFalse(context().getExternalCacheDir().equals(context().getCacheDir()));
	}

	public void testThreadsShareThePreferences() throws Exception {
		final SharedPreferences[] results = new SharedPreferences[8];
		final CountDownLatch start = new CountDownLatch(1);
		Thread[] threads = new Thread[results.length];
		for (int i = 0; i < threads.length; i++) {
			final int index = i;
			threads[i] = new Thread() {
				@Override
				public void run() {
					try {
						start.await();
					} catch (InterruptedException e) {
						return;
					}
					results[index] = context().getSharedPreferences("race", Context.MODE_PRIVATE);
				}
			};
			threads[i].start();
		}
		start.countDown();
		for (Thread thread : threads)
			thread.join();
		for (SharedPreferences result : results) {
			assertNotNull(result);
			assertSame(results[0], result);
		}
	}
}
