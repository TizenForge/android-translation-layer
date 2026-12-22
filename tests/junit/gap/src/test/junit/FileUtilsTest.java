package test.junit;

import android.os.FileUtils;
import android.os.ParcelFileDescriptor;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Arrays;
import junit.framework.TestCase;

public class FileUtilsTest extends TestCase {
	private static byte[] data(int size) {
		byte[] data = new byte[size];
		for (int i = 0; i < size; i++)
			data[i] = (byte) (i * 31);
		return data;
	}

	public void testCopyStreams() throws Exception {
		byte[] data = data(100000);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		assertEquals(data.length, FileUtils.copy(new ByteArrayInputStream(data), out));
		assertTrue(Arrays.equals(data, out.toByteArray()));
	}

	public void testCopyEmptyStream() throws Exception {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		assertEquals(0, FileUtils.copy(new ByteArrayInputStream(new byte[0]), out));
		assertEquals(0, out.size());
	}

	public void testCopyFiles() throws Exception {
		File dir = new File(System.getProperty("java.io.tmpdir"));
		File source = File.createTempFile("source", ".bin", dir);
		File target = File.createTempFile("target", ".bin", dir);
		byte[] data = data(20000);
		try (FileOutputStream out = new FileOutputStream(source)) {
			out.write(data);
		}
		try (FileInputStream in = new FileInputStream(source); FileOutputStream out = new FileOutputStream(target)) {
			assertEquals(data.length, FileUtils.copy(in.getFD(), out.getFD()));
		}
		byte[] copied = new byte[data.length];
		try (FileInputStream in = new FileInputStream(target)) {
			assertEquals(data.length, in.read(copied));
		}
		assertTrue(Arrays.equals(data, copied));
		source.delete();
		target.delete();
	}

	public void testCopyToAPipe() throws Exception {
		ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
		byte[] data = data(1000);
		try (ParcelFileDescriptor.AutoCloseOutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])) {
			assertEquals(data.length, FileUtils.copy(new ByteArrayInputStream(data), out));
		}
		ByteArrayOutputStream read = new ByteArrayOutputStream();
		try (ParcelFileDescriptor.AutoCloseInputStream in = new ParcelFileDescriptor.AutoCloseInputStream(pipe[0])) {
			FileUtils.copy(in, read);
		}
		assertTrue(Arrays.equals(data, read.toByteArray()));
	}
}
