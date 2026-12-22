package test.junit;

import android.graphics.Bitmap;
import android.graphics.Color;
import junit.framework.Assert;

final class Pictures {
	private Pictures() {}

	static void assertPicture(int width, int height, int color, Bitmap picture) {
		Assert.assertNotNull(picture);
		Assert.assertEquals(width + "x" + height, picture.getWidth() + "x" + picture.getHeight());
		int[] pixels = new int[width * height];
		picture.getPixels(pixels, 0, width, 0, 0, width, height);
		long red = 0, green = 0, blue = 0;
		for (int pixel : pixels) {
			Assert.assertEquals(255, Color.alpha(pixel));
			red += Color.red(pixel);
			green += Color.green(pixel);
			blue += Color.blue(pixel);
		}
		int average = Color.rgb(level(red / pixels.length), level(green / pixels.length), level(blue / pixels.length));
		Assert.assertEquals(Integer.toHexString(color), Integer.toHexString(average));
	}

	private static int level(long value) {
		return value > 160 ? 255 : value < 96 ? 0 : 128;
	}
}
