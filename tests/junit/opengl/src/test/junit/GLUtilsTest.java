package test.junit;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import java.io.ByteArrayOutputStream;

public class GLUtilsTest extends GlTestCase {
	private static Bitmap bitmap(Bitmap.Config config, boolean premultiplied, int... pixels) {
		Bitmap bitmap = Bitmap.createBitmap(pixels.length, 1, config);
		bitmap.setPremultiplied(premultiplied);
		bitmap.setPixels(pixels, 0, pixels.length, 0, 0, pixels.length, 1);
		return bitmap;
	}

	private static String upload(Bitmap bitmap) {
		int texture = texture();
		GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);
		assertNoGlError();
		return textureBytes(texture, bitmap.getWidth(), bitmap.getHeight());
	}

	public void testTextureTakesThePixelsAsTheBitmapHoldsThem() {
		assertEquals("ff0000ff", upload(bitmap(Bitmap.Config.ARGB_8888, true, 0xffff0000)));
		assertEquals("8000008000ff00ff", upload(bitmap(Bitmap.Config.ARGB_8888, true, 0x80ff0000, 0xff00ff00)));
		assertEquals("ff00008020408040", upload(bitmap(Bitmap.Config.ARGB_8888, false, 0x80ff0000, 0x40204080)));
	}

	public void testTextureOfARgb565Bitmap() {
		assertEquals("105552ffffffffff", upload(bitmap(Bitmap.Config.RGB_565, true, 0xff125556, 0xffffffff)));
	}

	public void testTextureOfABitmapThatWasDecodedWithStraightAlpha() {
		ByteArrayOutputStream png = new ByteArrayOutputStream();
		bitmap(Bitmap.Config.ARGB_8888, true, 0x80ff0000, 0xff00ff00).compress(Bitmap.CompressFormat.PNG, 100, png);
		BitmapFactory.Options options = new BitmapFactory.Options();
		options.inPremultiplied = false;
		assertEquals("ff00008000ff00ff", upload(BitmapFactory.decodeByteArray(png.toByteArray(), 0, png.size(), options)));
	}

	public void testUploadKeepsTheUnpackAlignment() {
		for (int alignment : new int[] {1, 2, 8}) {
			GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, alignment);
			upload(bitmap(Bitmap.Config.ARGB_8888, true, 0xffff0000));
			int[] value = new int[1];
			GLES20.glGetIntegerv(GLES20.GL_UNPACK_ALIGNMENT, value, 0);
			assertEquals(alignment, value[0]);
		}
	}

	public void testInvalidBitmapDoesNotChangeTheTexture() {
		int texture = texture();
		GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap(Bitmap.Config.ARGB_8888, true, 0xffff0000), 0);
		try {
			GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, null, 0);
			fail();
		} catch (NullPointerException e) {
			assertEquals("texImage2D can't be used with a null Bitmap", e.getMessage());
		}
		Bitmap recycled = bitmap(Bitmap.Config.ARGB_8888, true, 0xff00ff00);
		recycled.recycle();
		try {
			GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, recycled, 0);
			fail();
		} catch (IllegalArgumentException e) {
			assertEquals("bitmap is recycled", e.getMessage());
		}
		assertEquals("ff0000ff", textureBytes(texture, 1, 1));
		assertNoGlError();
	}
}
