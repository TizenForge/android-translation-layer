package test.junit;

import android.content.res.AssetFileDescriptor;
import android.content.res.AssetManager;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;

public class AssetManagerTest extends ResourceTestCase {
	private AssetManager assets() {
		return context().getAssets();
	}

	private static int openFiles() {
		return new File("/proc/self/fd").list().length;
	}

	private static int mappings() throws IOException {
		BufferedReader reader = new BufferedReader(new FileReader("/proc/self/maps"));
		int lines = 0;
		while (reader.readLine() != null)
			lines++;
		reader.close();
		return lines;
	}

	public void testListReturnsTheFilesAndFoldersOfAFolder() throws Exception {
		String[] files = assets().list("dir");
		Arrays.sort(files);
		assertEquals("[a.txt, b.txt, sub]", Arrays.toString(files));
		assertEquals("[c.txt]", Arrays.toString(assets().list("dir/sub")));
		List<String> root = Arrays.asList(assets().list(""));
		assertTrue(root.contains("dir"));
		assertTrue(root.contains("tone.ogg"));
	}

	public void testListOfAMissingFolderIsEmpty() throws Exception {
		assertEquals(0, assets().list("missing/none").length);
		try {
			assets().list(null);
			fail();
		} catch (NullPointerException expected) {
		}
	}

	public void testOpenFdGivesTheStoredFile() throws Exception {
		AssetFileDescriptor file = assets().openFd("tone.ogg");
		assertEquals(4096, file.getLength());
		assertTrue(file.getStartOffset() > 0);
		file.close();
	}

	public void testOpenFdRefusesACompressedOrMissingFile() throws Exception {
		try {
			assets().openFd("big.txt");
			fail();
		} catch (FileNotFoundException e) {
			assertEquals("This file can not be opened as a file descriptor; it is probably compressed", e.getMessage());
		}
		try {
			assets().openFd("none.ogg");
			fail();
		} catch (FileNotFoundException expected) {
		}
	}

	public void testClosedDescriptorsLeaveNoFileOrMapping() throws Exception {
		int raw = id("raw", "sound");
		for (int i = 0; i < 20; i++)
			assets().openFd("tone.ogg").close();
		int files = openFiles();
		int mappings = mappings();
		for (int i = 0; i < 500; i++) {
			assets().openFd("tone.ogg").close();
			resources().openRawResourceFd(raw).close();
		}
		assertTrue(openFiles() - files < 50);
		assertTrue(mappings() - mappings < 50);
	}

	public void testStreamReadsIntoARange() throws Exception {
		InputStream stream = assets().open("data.txt");
		assertEquals(0, stream.read(new byte[4], 0, 0));
		assertEquals(0, stream.read(new byte[0]));
		assertEquals(0, stream.read(new byte[4], 3, 0));
		byte[] buffer = new byte[16];
		assertEquals(5, stream.read(buffer, 2, 10));
		assertEquals("hello", new String(buffer, 2, 5, "UTF-8"));
		assertEquals(-1, stream.read(buffer, 0, 4));
		stream.close();
	}

	public void testStreamRefusesARangeOutsideTheBuffer() throws Exception {
		InputStream stream = assets().open("data.txt");
		int[][] ranges = {{-1, 2}, {0, 5}, {2, 3}, {4, 1}, {0, -1}};
		for (int[] range : ranges) {
			try {
				stream.read(new byte[4], range[0], range[1]);
				fail(Arrays.toString(range));
			} catch (IndexOutOfBoundsException expected) {
			}
		}
		stream.close();
	}

	private static void assertClosed(Callable<?> operation) throws Exception {
		try {
			operation.call();
			fail();
		} catch (IllegalStateException expected) {
		}
	}

	public void testClosedStreamRefusesEachOperation() throws Exception {
		final InputStream stream = assets().open("data.txt");
		stream.close();
		stream.close();
		assertClosed(new Callable<Object>() {
			@Override
			public Object call() throws Exception {
				return stream.read();
			}
		});
		assertClosed(new Callable<Object>() {
			@Override
			public Object call() throws Exception {
				return stream.read(new byte[4]);
			}
		});
		assertClosed(new Callable<Object>() {
			@Override
			public Object call() throws Exception {
				return stream.read(new byte[4], 0, 2);
			}
		});
		assertClosed(new Callable<Object>() {
			@Override
			public Object call() throws Exception {
				return stream.skip(1);
			}
		});
		assertClosed(new Callable<Object>() {
			@Override
			public Object call() throws Exception {
				return stream.available();
			}
		});
		assertClosed(new Callable<Object>() {
			@Override
			public Object call() {
				stream.mark(1);
				return null;
			}
		});
		assertClosed(new Callable<Object>() {
			@Override
			public Object call() throws Exception {
				stream.reset();
				return null;
			}
		});
	}
}
