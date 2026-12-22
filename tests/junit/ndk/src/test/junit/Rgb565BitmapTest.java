package test.junit;

import android.graphics.Bitmap;
import android.test.AndroidTestCase;

public class Rgb565BitmapTest extends AndroidTestCase {
	private final Bitmap bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.RGB_565);

	private int round(int color) {
		bitmap.setPixel(0, 0, color);
		return bitmap.getPixel(0, 0);
	}

	public void testComponentsRoundToTheNearestLevel() {
		for (int v = 0; v < 256; v++) {
			int five = (v * 31 + 127) / 255;
			int six = (v * 63 + 127) / 255;
			int expected = 0xff000000 | (five << 3 | five >> 2) << 16 | (six << 2 | six >> 4) << 8 | five << 3 | five >> 2;
			assertEquals(Integer.toHexString(v), Integer.toHexString(expected), Integer.toHexString(round(0xff000000 | v * 0x010101)));
		}
	}

	public void testAlphaIsIgnored() {
		assertEquals(0xffff8242, round(0x80ff8040));
		assertEquals(0xffffffff, round(0x01ffffff));
		assertEquals(0xffffffff, round(0x00ffffff));
		assertEquals(0xff103452, round(0xff123456));
		assertEquals(0xff7b7d7b, round(0x7f7f7f7f));
	}

	public void testBlockWritesRoundTheSameWay() {
		int[] row = {0xff7b7d7f};
		bitmap.setPixels(row, 0, 1, 0, 0, 1, 1);
		bitmap.getPixels(row, 0, 1, 0, 0, 1, 1);
		assertEquals(0xff7b7d7b, row[0]);
		bitmap.eraseColor(0xff7b7d7f);
		assertEquals(0xff7b7d7b, bitmap.getPixel(0, 0));
	}
}
