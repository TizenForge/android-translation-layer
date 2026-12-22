package test.junit;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;

public class BitmapDecodeTest extends GraphicsTestCase {
	private static class CutStream extends InputStream {
		private final InputStream in;

		CutStream(byte[] data, int length) {
			in = new ByteArrayInputStream(data, 0, length);
		}

		@Override
		public int read() throws IOException {
			throw new IOException("not used");
		}

		@Override
		public int read(byte[] buffer, int offset, int length) throws IOException {
			int count = in.read(buffer, offset, length);
			if (count < 0)
				throw new IOException("cut");
			return count;
		}
	}

	private static class SlowStream extends ByteArrayInputStream {
		private int calls;

		SlowStream(byte[] data) {
			super(data);
		}

		@Override
		public synchronized int read(byte[] buffer, int offset, int length) {
			calls++;
			return calls % 2 == 0 ? 0 : super.read(buffer, offset, Math.min(length, 1 + calls % 7));
		}
	}

	private static Bitmap noise() {
		Random random = new Random(7);
		int[] pixels = new int[64 * 64];
		for (int i = 0; i < pixels.length; i++)
			pixels[i] = 0xff000000 | random.nextInt(0x1000000);
		return Bitmap.createBitmap(pixels, 64, 64, Bitmap.Config.ARGB_8888);
	}

	private static byte[] compress(Bitmap bitmap, Bitmap.CompressFormat format) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		assertTrue(bitmap.compress(format, 100, out));
		return out.toByteArray();
	}

	private static byte[] bytes(int... values) {
		byte[] bytes = new byte[values.length];
		for (int i = 0; i < values.length; i++)
			bytes[i] = (byte) values[i];
		return bytes;
	}

	private static void assertDecodes(String type, int width, int height, int[] colors, byte[] data) {
		BitmapFactory.Options options = new BitmapFactory.Options();
		Bitmap bitmap = BitmapFactory.decodeByteArray(data, 0, data.length, options);
		assertEquals(type, options.outMimeType);
		assertEquals(width, bitmap.getWidth());
		assertEquals(height, bitmap.getHeight());
		for (int i = 0; i < colors.length; i++)
			assertPixel(colors[i], bitmap, i % width, i / width);
	}

	public void testSmallFormats() {
		assertDecodes("image/gif", 2, 1, new int[] {Color.RED, Color.BLUE}, bytes(
		    0x47, 0x49, 0x46, 0x38, 0x39, 0x61, 0x02, 0x00, 0x01, 0x00, 0x80, 0x00, 0x00, 0xff, 0x00, 0x00, 0x00, 0x00, 0xff,
		    0x2c, 0x00, 0x00, 0x00, 0x00, 0x02, 0x00, 0x01, 0x00, 0x00, 0x02, 0x02, 0x44, 0x0a, 0x00, 0x3b));
		assertDecodes("image/bmp", 2, 1, new int[] {Color.RED, Color.GREEN}, bytes(
		    0x42, 0x4d, 62, 0, 0, 0, 0, 0, 0, 0, 54, 0, 0, 0, 40, 0, 0, 0, 2, 0, 0, 0, 1, 0, 0, 0, 1, 0, 24, 0, 0, 0, 0, 0, 8, 0, 0, 0,
		    0x13, 0x0b, 0, 0, 0x13, 0x0b, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x00, 0x00, 0xff, 0x00, 0xff, 0x00, 0, 0));
		assertDecodes("image/vnd.wap.wbmp", 4, 2, new int[] {Color.WHITE, Color.BLACK, Color.WHITE, Color.BLACK, Color.BLACK},
		              bytes(0x00, 0x00, 0x04, 0x02, 0xa0, 0x50));
		Bitmap green = bitmap(3, 2);
		green.eraseColor(Color.GREEN);
		byte[] png = compress(green, Bitmap.CompressFormat.PNG);
		ByteBuffer ico = ByteBuffer.allocate(22 + png.length).order(ByteOrder.LITTLE_ENDIAN);
		ico.putShort((short) 0).putShort((short) 1).putShort((short) 1).put((byte) 3).put((byte) 2).putShort((short) 0);
		ico.putShort((short) 1).putShort((short) 32).putInt(png.length).putInt(22).put(png);
		assertDecodes("image/x-ico", 3, 2, new int[] {Color.GREEN, Color.GREEN, Color.GREEN, Color.GREEN}, ico.array());
	}

	public void testCutImageKeepsTheFirstRows() {
		Bitmap source = noise();
		byte[] png = compress(source, Bitmap.CompressFormat.PNG);
		Bitmap[] halves = {BitmapFactory.decodeByteArray(png, 0, png.length / 2),
		    BitmapFactory.decodeStream(new CutStream(png, png.length / 2))};
		for (Bitmap half : halves) {
			assertEquals(64, half.getHeight());
			assertPixel(source.getPixel(1, 1), half, 1, 1);
			assertPixel(0, half, 62, 62);
		}
	}

	public void testDamagedImageGivesNull() {
		byte[] png = compress(noise(), Bitmap.CompressFormat.PNG);
		for (int i = png.length / 2; i < png.length / 2 + 64; i++)
			png[i] ^= 0x5a;
		assertNull(BitmapFactory.decodeByteArray(png, 0, png.length));
		BitmapFactory.Options options = new BitmapFactory.Options();
		assertNull(BitmapFactory.decodeByteArray(new byte[64], 0, 64, options));
		assertEquals(-1, options.outWidth);
		assertNull(options.outMimeType);
	}

	public void testStreamCanGiveFewBytesOrNone() {
		Bitmap source = noise();
		assertSame(source, BitmapFactory.decodeStream(new SlowStream(compress(source, Bitmap.CompressFormat.PNG))));
		BitmapFactory.Options options = new BitmapFactory.Options();
		options.inJustDecodeBounds = true;
		BitmapFactory.decodeStream(new SlowStream(compress(source, Bitmap.CompressFormat.JPEG)), null, options);
		assertEquals(64, options.outWidth);
		assertEquals("image/jpeg", options.outMimeType);
	}

	public void testStreamCanBeResetAfterTheBoundsAreRead() throws IOException {
		Bitmap source = noise();
		InputStream in = new BufferedInputStream(new ByteArrayInputStream(compress(source, Bitmap.CompressFormat.PNG)), 1024);
		in.mark(8192);
		BitmapFactory.Options options = new BitmapFactory.Options();
		options.inJustDecodeBounds = true;
		assertNull(BitmapFactory.decodeStream(in, null, options));
		assertEquals(64, options.outWidth);
		in.reset();
		assertSame(source, BitmapFactory.decodeStream(in));
	}

	public void testSampledBoundsAreTheSizeOfTheBitmap() {
		byte[] png = compress(Bitmap.createBitmap(noise(), 0, 0, 5, 7), Bitmap.CompressFormat.PNG);
		byte[] jpeg = compress(Bitmap.createBitmap(noise(), 0, 0, 9, 9), Bitmap.CompressFormat.JPEG);
		BitmapFactory.Options options = new BitmapFactory.Options();
		options.inSampleSize = 2;
		for (int i = 0; i < 2; i++) {
			options.inJustDecodeBounds = i == 0;
			BitmapFactory.decodeByteArray(png, 0, png.length, options);
			assertEquals("2x3", options.outWidth + "x" + options.outHeight);
			BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, options);
			assertEquals("5x5", options.outWidth + "x" + options.outHeight);
		}
	}

	public void testUnfilteredScaleOfAPartHasSharpEdges() {
		int[] colors = {Color.RED, Color.GREEN, Color.BLUE, Color.WHITE};
		Bitmap source = Bitmap.createBitmap(colors, 4, 1, Bitmap.Config.ARGB_8888);
		Matrix matrix = new Matrix();
		matrix.setScale(2, 2);
		Bitmap part = Bitmap.createBitmap(source, 2, 0, 2, 1, matrix, false);
		assertEquals(4, part.getWidth());
		assertEquals(2, part.getHeight());
		for (int x = 0; x < 4; x++)
			assertPixel(x < 2 ? Color.BLUE : Color.WHITE, part, x, 1);
	}
}
