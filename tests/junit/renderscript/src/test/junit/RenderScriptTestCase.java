package test.junit;

import android.graphics.Bitmap;
import android.renderscript.RenderScript;
import android.test.AndroidTestCase;
import java.util.zip.CRC32;

public abstract class RenderScriptTestCase extends AndroidTestCase {
	RenderScript rs;

	@Override
	protected void setUp() {
		rs = RenderScript.create(getContext());
	}

	@Override
	protected void tearDown() {
		rs.destroy();
	}

	static class Random {
		private int seed;

		Random(int seed) {
			this.seed = seed;
		}

		int next() {
			seed = seed * 1103515245 + 12345;
			return (seed >>> 16) & 0xff;
		}
	}

	static Bitmap pattern(int width, int height, boolean opaque, int seed) {
		Random random = new Random(seed);
		int[] pixels = new int[width * height];
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				int r = (x * 255 / Math.max(1, width - 1) + random.next() / 4) & 0xff;
				int g = (y * 255 / Math.max(1, height - 1)) & 0xff;
				int b = (x / 4 + y / 4) % 2 == 0 ? 230 : random.next();
				int a = opaque || (x + y) % 3 == 0 ? 255 : (x * 7 + y * 13) & 0xff;
				pixels[y * width + x] = a << 24 | r << 16 | g << 8 | b;
			}
		}
		Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
		bitmap.setPixels(pixels, 0, width, 0, 0, width, height);
		return bitmap;
	}

	static String crc(Bitmap bitmap) {
		int width = bitmap.getWidth(), height = bitmap.getHeight();
		int[] pixels = new int[width * height];
		bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
		CRC32 crc = new CRC32();
		for (int pixel : pixels)
			for (int shift = 24; shift >= 0; shift -= 8)
				crc.update(pixel >>> shift);
		return Long.toHexString(crc.getValue());
	}

	static String crc(byte[] data) {
		CRC32 crc = new CRC32();
		crc.update(data);
		return Long.toHexString(crc.getValue());
	}
}
