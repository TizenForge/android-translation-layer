package test.junit;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Shader;

public class BitmapShaderTest extends GraphicsTestCase {
	private static Shader shader() {
		Bitmap texels = Bitmap.createBitmap(new int[] {Color.RED, Color.GREEN, Color.BLUE, Color.WHITE}, 2, 2, Bitmap.Config.ARGB_8888);
		BitmapShader shader = new BitmapShader(texels, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
		Matrix matrix = new Matrix();
		matrix.setScale(50, 50);
		shader.setLocalMatrix(matrix);
		return shader;
	}

	private static void assertFiltered(boolean filtered, final Paint paint) {
		Bitmap bitmap = draw(100, 100, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawRect(0, 0, 100, 100, paint);
			}
		});
		if (filtered) {
			assertEquals(0x9a, Color.red(bitmap.getPixel(45, 10)), 24);
			assertEquals(0x9a, Color.green(bitmap.getPixel(55, 10)), 24);
		} else {
			assertPixel(Color.RED, bitmap, 45, 10);
			assertPixel(Color.GREEN, bitmap, 55, 10);
		}
	}

	public void testPaintSelectsTheFilterAfterTheShaderIsSet() {
		Paint paint = new Paint();
		paint.setShader(shader());
		assertFiltered(true, paint);
		paint.setFilterBitmap(false);
		assertFiltered(false, paint);
		paint.setFilterBitmap(true);
		assertFiltered(true, paint);
	}

	public void testShaderInAComposeShaderIsNotFiltered() {
		Shader clear = new LinearGradient(0, 0, 1, 0, 0, 0, Shader.TileMode.CLAMP);
		Paint paint = new Paint();
		paint.setShader(new ComposeShader(shader(), clear, PorterDuff.Mode.SRC_OVER));
		assertFiltered(false, paint);
	}
}
