package test.junit;

import android.content.Context;
import android.os.DropBoxManager;
import android.test.InstrumentationTestCase;
import java.io.InputStream;

public class DropBoxManagerTest extends InstrumentationTestCase {
	public void testTextEntry() {
		DropBoxManager.Entry entry = new DropBoxManager.Entry("tag", 1234, "hello world");
		assertEquals("tag", entry.getTag());
		assertEquals(1234, entry.getTimeMillis());
		assertEquals("hello world", entry.getText(100));
		assertEquals("hello", entry.getText(5));
		assertEquals(DropBoxManager.IS_TEXT, entry.getFlags());
		entry.close();
	}

	public void testEmptyEntry() throws Exception {
		DropBoxManager.Entry entry = new DropBoxManager.Entry("tag", 1);
		assertNull(entry.getText(10));
		assertNull(entry.getInputStream());
		assertEquals(DropBoxManager.IS_EMPTY, entry.getFlags());
		entry.close();
	}

	public void testDataEntry() throws Exception {
		DropBoxManager.Entry entry = new DropBoxManager.Entry("tag", 1, new byte[] {1, 2, 3}, 0);
		assertNull(entry.getText(10));
		InputStream in = entry.getInputStream();
		assertEquals(1, in.read());
		assertEquals(2, in.read());
		assertEquals(3, in.read());
		assertEquals(-1, in.read());
		entry.close();
	}

	public void testNextEntryNeedsReadLogs() {
		DropBoxManager manager = (DropBoxManager) getInstrumentation().getTargetContext().getSystemService(Context.DROPBOX_SERVICE);
		try {
			manager.getNextEntry("system_app_crash", 0);
			fail();
		} catch (SecurityException expected) {
		}
	}
}
