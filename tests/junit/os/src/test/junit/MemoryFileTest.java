package test.junit;

import android.os.MemoryFile;
import java.io.InputStream;
import java.io.OutputStream;
import junit.framework.TestCase;

public class MemoryFileTest extends TestCase {
	public void testWrittenBytesReadBack() throws Exception {
		MemoryFile file = new MemoryFile("atl-test", 64);
		assertEquals(64, file.length());
		byte[] data = {1, 2, 3, 4, 5};
		file.writeBytes(data, 0, 10, data.length);
		byte[] back = new byte[5];
		assertEquals(5, file.readBytes(back, 10, 0, 5));
		assertEquals(3, back[2]);
		OutputStream out = file.getOutputStream();
		out.write(42);
		InputStream in = file.getInputStream();
		assertEquals(42, in.read());
		assertFalse(file.allowPurging(true));
		file.close();
	}
}
