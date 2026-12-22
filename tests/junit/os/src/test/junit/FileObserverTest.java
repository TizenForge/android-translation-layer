package test.junit;

import android.os.FileObserver;
import android.test.InstrumentationTestCase;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public class FileObserverTest extends InstrumentationTestCase {
	private final LinkedBlockingQueue<String> events = new LinkedBlockingQueue<>();
	private File folder;
	private FileObserver observer;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		folder = new File(getInstrumentation().getTargetContext().getCacheDir(), "observed");
		folder.mkdirs();
		for (File file : folder.listFiles())
			file.delete();
	}

	@Override
	protected void tearDown() throws Exception {
		if (observer != null)
			observer.stopWatching();
		super.tearDown();
	}

	private void watch(int mask) {
		observer = new FileObserver(folder.getPath(), mask) {
			@Override
			public void onEvent(int event, String path) {
				// The stop gives an event without a path (IN_IGNORED of inotify).
				if (path != null)
					events.add((event & ALL_EVENTS) + " " + path);
			}
		};
		observer.startWatching();
	}

	private void write(String name) throws IOException {
		FileOutputStream stream = new FileOutputStream(new File(folder, name));
		stream.write(1);
		stream.close();
	}

	private String next() throws InterruptedException {
		return events.poll(5, TimeUnit.SECONDS);
	}

	public void testReportsTheEventsOfAFolderInOrder() throws Exception {
		watch(FileObserver.CREATE | FileObserver.CLOSE_WRITE | FileObserver.MOVED_FROM | FileObserver.MOVED_TO | FileObserver.DELETE);
		write("a");
		assertTrue(new File(folder, "a").renameTo(new File(folder, "b")));
		assertTrue(new File(folder, "b").delete());
		assertEquals(FileObserver.CREATE + " a", next());
		assertEquals(FileObserver.CLOSE_WRITE + " a", next());
		assertEquals(FileObserver.MOVED_FROM + " a", next());
		assertEquals(FileObserver.MOVED_TO + " b", next());
		assertEquals(FileObserver.DELETE + " b", next());
	}

	public void testReportsOnlyTheEventsOfTheMask() throws Exception {
		watch(FileObserver.DELETE);
		write("a");
		assertTrue(new File(folder, "a").delete());
		assertEquals(FileObserver.DELETE + " a", next());
		assertTrue(events.isEmpty());
	}

	public void testReportsNothingAfterTheStop() throws Exception {
		watch(FileObserver.CLOSE_WRITE);
		write("a");
		assertEquals(FileObserver.CLOSE_WRITE + " a", next());
		observer.stopWatching();
		write("b");
		assertNull(events.poll(500, TimeUnit.MILLISECONDS));
	}
}
