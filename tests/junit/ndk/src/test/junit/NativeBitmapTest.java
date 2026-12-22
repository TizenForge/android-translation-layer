package test.junit;

import android.graphics.Bitmap;
import android.test.AndroidTestCase;

public class NativeBitmapTest extends AndroidTestCase {
	static {
		System.loadLibrary("confnative");
	}

	private static final int WIDTH = 5;
	private static final int HEIGHT = 2;
	private static final int[] HALVES = {0, 0x3400, 0x3800, 0x3a00, 0x3c00};

	private static native int format(Bitmap bitmap);
	private static native int stride(Bitmap bitmap);
	private static native int alphaFlags(Bitmap bitmap);
	private static native int writeByte(Bitmap bitmap, int offset, int value);
	private static native int readByte(Bitmap bitmap, int offset);

	private static Bitmap bitmap(Bitmap.Config config) {
		return Bitmap.createBitmap(WIDTH, HEIGHT, config);
	}

	private static void write(Bitmap bitmap, int offset, int bytes, long value) {
		for (int i = 0; i < bytes; i++)
			assertEquals(0, writeByte(bitmap, offset + i, (int) (value >> (8 * i)) & 0xff));
	}

	private static long read(Bitmap bitmap, int offset, int bytes) {
		long value = 0;
		for (int i = 0; i < bytes; i++)
			value |= (long) readByte(bitmap, offset + i) << (8 * i);
		return value;
	}

	private static String pixels(Bitmap bitmap) {
		StringBuilder s = new StringBuilder();
		for (int y = 0; y < bitmap.getHeight(); y++)
			for (int x = 0; x < bitmap.getWidth(); x++)
				s.append(s.length() == 0 ? "" : ",").append(Integer.toHexString(bitmap.getPixel(x, y)));
		return s.toString();
	}

	private static void checkLayout(Bitmap.Config config, int format, int pixelBytes) {
		Bitmap bitmap = bitmap(config);
		assertEquals(format, format(bitmap));
		assertEquals(WIDTH * pixelBytes, stride(bitmap));
		assertEquals(WIDTH * pixelBytes, bitmap.getRowBytes());
		for (int width = 1; width <= 3; width++)
			assertEquals(width * pixelBytes, stride(Bitmap.createBitmap(width, 1, config)));
	}

	private static void checkJavaWrites(Bitmap.Config config, int pixelBytes, long first, long second) {
		Bitmap bitmap = bitmap(config);
		bitmap.setPixel(1, 0, 0x80ff4121);
		bitmap.setPixel(3, 1, 0xff10df9c);
		for (int y = 0; y < HEIGHT; y++) {
			for (int x = 0; x < WIDTH; x++) {
				long expected = x == 1 && y == 0 ? first : x == 3 && y == 1 ? second : 0;
				assertEquals(x + "," + y, Long.toHexString(expected), Long.toHexString(read(bitmap, (y * WIDTH + x) * pixelBytes, pixelBytes)));
			}
		}
	}

	public void testRowsHaveNoPadding() {
		checkLayout(Bitmap.Config.ALPHA_8, 8, 1);
		checkLayout(Bitmap.Config.RGB_565, 4, 2);
		checkLayout(Bitmap.Config.ARGB_8888, 1, 4);
		checkLayout(Bitmap.Config.RGBA_F16, 9, 8);
	}

	public void testNativeCodeReadsJavaPixels() {
		checkJavaWrites(Bitmap.Config.ALPHA_8, 1, 0x80, 0xff);
		checkJavaWrites(Bitmap.Config.RGB_565, 2, 0xfa04, 0x16f3);
		checkJavaWrites(Bitmap.Config.ARGB_8888, 4, 0x80112180L, 0xff9cdf10L);
	}

	public void testJavaReadsNativeAlphaPixels() {
		Bitmap bitmap = bitmap(Bitmap.Config.ALPHA_8);
		for (int y = 0; y < HEIGHT; y++)
			for (int x = 0; x < WIDTH; x++)
				write(bitmap, y * WIDTH + x, 1, 0x10 + x * 0x30 + y * 0x0f);
		assertEquals("10000000,40000000,70000000,a0000000,d0000000,1f000000,4f000000,7f000000,af000000,df000000", pixels(bitmap));
	}

	public void testJavaReadsNativeRgb565Pixels() {
		Bitmap bitmap = bitmap(Bitmap.Config.RGB_565);
		for (int y = 0; y < HEIGHT; y++)
			for (int x = 0; x < WIDTH; x++)
				write(bitmap, (y * WIDTH + x) * 2, 2, (x * 6) << 11 | (y * 20 + x * 5) << 5 | x * 7);
		assertEquals("ff000000,ff311439,ff632873,ff943cad,ffc651e7,ff005100,ff316539,ff637973,ff948ead,ffc6a2e7", pixels(bitmap));
	}

	public void testJavaReadsNativeArgb8888Pixels() {
		Bitmap bitmap = bitmap(Bitmap.Config.ARGB_8888);
		for (int y = 0; y < HEIGHT; y++)
			for (int x = 0; x < WIDTH; x++)
				write(bitmap, (y * WIDTH + x) * 4, 4, 0xff000000L | (0x20 + x * 0x11) << 16 | (y * 0x52) << 8 | x * 0x31);
		assertEquals("ff000020,ff310031,ff620042,ff930053,ffc40064,ff005220,ff315231,ff625242,ff935253,ffc45264", pixels(bitmap));
	}

	public void testJavaReadsNativeF16Pixels() {
		Bitmap bitmap = bitmap(Bitmap.Config.RGBA_F16);
		for (int y = 0; y < HEIGHT; y++)
			for (int x = 0; x < WIDTH; x++)
				write(bitmap, (y * WIDTH + x) * 8, 8, HALVES[x] | (long) HALVES[(x + y) % 5] << 16 | (long) HALVES[4 - x] << 32 | 0x3c00L << 48);
		assertEquals("ff0000ff,ff4040bf,ff808080,ffbfbf40,ffffff00,ff0040ff,ff4080bf,ff80bf80,ffbfff40,ffff0000", pixels(bitmap));
	}

	public void testArgb4444HasItsOwnFormat() {
		Bitmap source = Bitmap.createBitmap(2, 1, Bitmap.Config.ARGB_8888);
		source.setPixel(0, 0, 0xff336699);
		source.setPixel(1, 0, 0xffccaa88);
		Bitmap bitmap = source.copy(Bitmap.Config.ARGB_4444, true);
		assertEquals(Bitmap.Config.ARGB_4444, bitmap.getConfig());
		assertEquals(7, format(bitmap));
		assertEquals(4, stride(bitmap));
		assertEquals(0xca8f369fL, read(bitmap, 0, 4));
		write(bitmap, 0, 4, 0x0f0fe1df);
		assertEquals("ffee11dd,ff00ff00", pixels(bitmap));
	}

	public void testCreatedArgb4444BitmapIsArgb8888() {
		assertEquals(Bitmap.Config.ARGB_8888, Bitmap.createBitmap(2, 1, Bitmap.Config.ARGB_4444).getConfig());
	}

	public void testAlphaFlags() {
		assertEquals(0, alphaFlags(bitmap(Bitmap.Config.ARGB_8888)));
		Bitmap unpremultiplied = bitmap(Bitmap.Config.ARGB_8888);
		unpremultiplied.setPremultiplied(false);
		assertEquals(2, alphaFlags(unpremultiplied));
		Bitmap opaque = bitmap(Bitmap.Config.ARGB_8888);
		opaque.setHasAlpha(false);
		assertEquals(1, alphaFlags(opaque));
		assertFalse(opaque.isPremultiplied());
	}

	public void testNullBitmapIsABadParameter() {
		assertEquals(-1, format(null));
	}
}
