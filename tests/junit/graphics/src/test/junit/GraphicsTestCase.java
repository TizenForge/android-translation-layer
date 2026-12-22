package test.junit;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.HardwareRenderer;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RenderNode;
import android.hardware.HardwareBuffer;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.test.InstrumentationTestCase;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

abstract class GraphicsTestCase extends InstrumentationTestCase {
	interface Drawing {
		void draw(Canvas canvas);
	}

	private static final List<HardwareRenderer> renderers = new ArrayList<HardwareRenderer>();
	private static final List<ImageReader> readers = new ArrayList<ImageReader>();

	@Override
	protected void tearDown() throws Exception {
		for (HardwareRenderer renderer : renderers)
			renderer.destroy();
		for (ImageReader reader : readers)
			reader.close();
		renderers.clear();
		readers.clear();
		super.tearDown();
	}

	static Bitmap bitmap(int width, int height) {
		return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
	}

	static Bitmap draw(int width, int height, Drawing drawing) {
		Bitmap bitmap = bitmap(width, height);
		drawing.draw(new Canvas(bitmap));
		return bitmap;
	}

	static RenderNode record(int width, int height, Drawing drawing) {
		RenderNode node = new RenderNode("test");
		node.setPosition(0, 0, width, height);
		drawing.draw(node.beginRecording());
		node.endRecording();
		return node;
	}

	// A node loses its content when the renderer that shows it is destroyed, so the renderers stay until the end of the test.
	static Bitmap drawHardware(int width, int height, Drawing drawing) throws Exception {
		HandlerThread thread = new HandlerThread("frames");
		thread.start();
		ImageReader reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2,
		        HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE | HardwareBuffer.USAGE_GPU_COLOR_OUTPUT);
		readers.add(reader);
		HardwareRenderer renderer = new HardwareRenderer();
		renderers.add(renderer);
		try {
			final CountDownLatch frame = new CountDownLatch(1);
			reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
				@Override
				public void onImageAvailable(ImageReader source) {
					frame.countDown();
				}
			}, new Handler(thread.getLooper()));
			renderer.setOpaque(false);
			renderer.setContentRoot(record(width, height, drawing));
			renderer.setSurface(reader.getSurface());
			renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw();
			assertTrue("no frame", frame.await(20, TimeUnit.SECONDS));
			try (Image image = reader.acquireNextImage(); HardwareBuffer buffer = image.getHardwareBuffer()) {
				return Bitmap.wrapHardwareBuffer(buffer, null).copy(Bitmap.Config.ARGB_8888, false);
			}
		} finally {
			thread.quit();
		}
	}

	static Paint fill(int color) {
		Paint paint = new Paint();
		paint.setColor(color);
		return paint;
	}

	static Paint stroke(int color, float width) {
		Paint paint = fill(color);
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeWidth(width);
		return paint;
	}

	static Path square(float left, float top, float right, float bottom) {
		Path path = new Path();
		path.addRect(left, top, right, bottom, Path.Direction.CW);
		return path;
	}

	static int[] pixels(Bitmap bitmap) {
		int[] pixels = new int[bitmap.getWidth() * bitmap.getHeight()];
		bitmap.getPixels(pixels, 0, bitmap.getWidth(), 0, 0, bitmap.getWidth(), bitmap.getHeight());
		return pixels;
	}

	static void assertPixel(int color, Bitmap bitmap, int x, int y) {
		assertEquals(x + "," + y, Integer.toHexString(color), Integer.toHexString(bitmap.getPixel(x, y)));
	}

	static void assertPixelNear(int color, Bitmap bitmap, int x, int y) {
		int actual = bitmap.getPixel(x, y);
		for (int shift = 0; shift < 32; shift += 8)
			assertEquals(x + "," + y + " " + Integer.toHexString(actual), color >>> shift & 255, actual >>> shift & 255, 2);
	}

	static void assertSame(Bitmap expected, Bitmap actual) {
		assertTrue(Arrays.equals(pixels(expected), pixels(actual)));
	}

	static String ink(Bitmap bitmap) {
		int left = Integer.MAX_VALUE, top = Integer.MAX_VALUE, right = -1, bottom = -1;
		for (int y = 0; y < bitmap.getHeight(); y++)
			for (int x = 0; x < bitmap.getWidth(); x++)
				if (Color.alpha(bitmap.getPixel(x, y)) > 128) {
					left = Math.min(left, x);
					top = Math.min(top, y);
					right = Math.max(right, x);
					bottom = Math.max(bottom, y);
				}
		return right < 0 ? "none" : left + "," + top + "," + right + "," + bottom;
	}
}
