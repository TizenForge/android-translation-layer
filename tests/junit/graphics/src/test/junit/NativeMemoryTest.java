package test.junit;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LevelListDrawable;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;

public class NativeMemoryTest extends GraphicsTestCase {
	private static long residentMegabytes() throws Exception {
		for (int i = 0; i < 3; i++) {
			System.gc();
			System.runFinalization();
		}
		BufferedReader reader = new BufferedReader(new FileReader("/proc/self/statm"));
		try {
			return Long.parseLong(reader.readLine().split(" ")[1]) >> 8;
		} finally {
			reader.close();
		}
	}

	private static void assertFreed(int limit, int batches, Runnable batch) throws Exception {
		batch.run();
		long before = residentMegabytes();
		for (int i = 0; i < batches; i++) {
			batch.run();
			residentMegabytes();
		}
		long growth = residentMegabytes() - before;
		assertTrue(growth + " MB", growth < limit);
	}

	public void testPaintsAndShadersAreFreed() throws Exception {
		assertFreed(24, 20, new Runnable() {
			@Override
			public void run() {
				for (int i = 0; i < 10000; i++) {
					Paint paint = new Paint();
					paint.setShader(new LinearGradient(0, 0, i + 1, 0, Color.RED, Color.BLUE, Shader.TileMode.CLAMP));
					new Paint(paint).setColor(i);
				}
			}
		});
	}

	public void testPathsAreFreed() throws Exception {
		final Matrix matrix = new Matrix();
		matrix.setTranslate(1, 0);
		assertFreed(24, 20, new Runnable() {
			@Override
			public void run() {
				for (int i = 0; i < 10000; i++) {
					Path path = new Path();
					path.lineTo(10, 0);
					path.lineTo(10, 10);
					path.transform(matrix);
				}
			}
		});
	}

	public void testDrawablesFreeTheirBitmaps() throws Exception {
		final File file = new File(getInstrumentation().getTargetContext().getCacheDir(), "big.png");
		Bitmap bitmap = bitmap(1024, 1024);
		bitmap.eraseColor(Color.BLUE);
		FileOutputStream out = new FileOutputStream(file);
		bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
		out.close();
		assertFreed(48, 10, new Runnable() {
			@Override
			public void run() {
				for (int i = 0; i < 4; i++) {
					LevelListDrawable levels = new LevelListDrawable();
					Bitmap image = bitmap(1024, 1024);
					image.eraseColor(Color.RED);
					levels.addLevel(0, 1, new BitmapDrawable(image));
					assertNotNull(Drawable.createFromPath(file.getPath()));
				}
			}
		});
		assertTrue(file.delete());
	}
}
