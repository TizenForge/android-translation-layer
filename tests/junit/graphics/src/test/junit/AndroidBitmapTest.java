package test.junit;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import java.io.ByteArrayOutputStream;

public class AndroidBitmapTest extends GraphicsTestCase {
	private static final int JNI_EXCEPTION = -2;
	private static final int FORMAT_RGBA_8888 = 1;

	static {
		System.loadLibrary("confnative");
	}

	private static native int writeFirst(Bitmap bitmap, int rgba);

	private static native int readFirst(Bitmap bitmap);

	private static native int lockTwice(Bitmap bitmap, int rgba);

	private static native int lockResult(Bitmap bitmap);

	private static native int lockOnly(Bitmap bitmap);

	private static native int unlockResult(Bitmap bitmap);

	private static Bitmap solid(int color) {
		Bitmap bitmap = bitmap(2, 2);
		bitmap.eraseColor(color);
		return bitmap;
	}

	public void testNativeCodeWritesPremultipliedPixels() {
		Bitmap bitmap = bitmap(2, 2);
		int generation = bitmap.getGenerationId();
		assertEquals(FORMAT_RGBA_8888, writeFirst(bitmap, 0x80000080));
		assertPixel(0x80ff0000, bitmap, 0, 0);
		assertPixel(0, bitmap, 1, 0);
		assertTrue(generation != bitmap.getGenerationId());
	}

	public void testNativeCodeReadsThePixels() {
		Bitmap bitmap = solid(Color.GREEN);
		final BitmapDrawable drawable = new BitmapDrawable(getInstrumentation().getTargetContext().getResources(), bitmap);
		drawable.setBounds(0, 0, 2, 2);
		assertEquals(0xff00ff00, readFirst(bitmap));
		Bitmap drawn = draw(2, 2, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				drawable.draw(canvas);
			}
		});
		assertPixel(Color.GREEN, drawn, 1, 1);
	}

	public void testImmutableBitmapCanBeLocked() {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		solid(Color.WHITE).compress(Bitmap.CompressFormat.PNG, 100, out);
		Bitmap bitmap = BitmapFactory.decodeByteArray(out.toByteArray(), 0, out.size());
		assertFalse(bitmap.isMutable());
		int generation = bitmap.getGenerationId();
		assertEquals(FORMAT_RGBA_8888, writeFirst(bitmap, 0xff0000ff));
		assertEquals(generation, bitmap.getGenerationId());
		assertPixel(Color.RED, bitmap, 0, 0);
		assertPixel(Color.WHITE, bitmap, 1, 0);
	}

	public void testTwoLocksGiveTheSameAddress() {
		Bitmap bitmap = bitmap(2, 2);
		assertEquals(111, lockTwice(bitmap, 0xff0000ff));
		assertPixel(Color.RED, bitmap, 0, 0);
	}

	public void testRecycledBitmapIsRefused() {
		Bitmap bitmap = bitmap(2, 2);
		bitmap.recycle();
		assertEquals(JNI_EXCEPTION, lockResult(bitmap));
		Bitmap locked = bitmap(2, 2);
		assertEquals(0, lockOnly(locked));
		locked.recycle();
		assertEquals(JNI_EXCEPTION, lockOnly(locked));
		assertEquals(JNI_EXCEPTION, unlockResult(locked));
	}
}
