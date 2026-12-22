package test.junit;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.test.InstrumentationTestCase;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.ViewGroup;
import android.widget.FrameLayout;

public class NativeWindowTest extends InstrumentationTestCase {
	static {
		System.loadLibrary("confnative");
	}

	private static final int DEFAULT = 0;

	private static native void open(Surface surface);
	private static native void release();
	private static native int format();
	private static native int setFormat(int format);
	private static native int lock();
	private static native int post();
	private static native int buffer(int field);
	private static native void fillRgba(int abgr);
	private static native void fillYv12();

	public static class TestActivity extends Activity {
		FrameLayout root;

		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			root = new FrameLayout(this);
			setContentView(root);
		}
	}

	private TestActivity activity;
	private SurfaceView view;
	private volatile int changes;
	private volatile int format;
	private volatile int size;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		activity = launchActivity(getInstrumentation().getTargetContext().getPackageName(), TestActivity.class, null);
	}

	@Override
	protected void tearDown() throws Exception {
		release();
		activity.finish();
		super.tearDown();
	}

	private void show(final int holderFormat, final int viewSize) throws Exception {
		changes = 0;
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				view = new SurfaceView(activity);
				if (holderFormat != DEFAULT)
					view.getHolder().setFormat(holderFormat);
				view.getHolder().addCallback(new SurfaceHolder.Callback() {
					@Override
					public void surfaceCreated(SurfaceHolder holder) {}

					@Override
					public void surfaceChanged(SurfaceHolder holder, int changedFormat, int width, int height) {
						format = changedFormat;
						size = width;
						changes++;
					}

					@Override
					public void surfaceDestroyed(SurfaceHolder holder) {}
				});
				activity.root.removeAllViews();
				activity.root.addView(view, new FrameLayout.LayoutParams(viewSize, viewSize));
			}
		});
		awaitChange(1);
		release();
		open(view.getHolder().getSurface());
	}

	private void awaitChange(final int count) throws Exception {
		Wait.until("surfaceChanged", new Wait() {
			@Override
			boolean done() {
				return changes >= count;
			}
		});
	}

	private Bitmap copy(Rect source, int expected) throws Exception {
		Bitmap bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
		final int[] result = {-1};
		PixelCopy.request(view, source, bitmap, new PixelCopy.OnPixelCopyFinishedListener() {
			@Override
			public void onPixelCopyFinished(int copyResult) {
				result[0] = copyResult;
			}
		}, new Handler(Looper.getMainLooper()));
		Wait.until("pixel copy", new Wait() {
			@Override
			boolean done() {
				return result[0] != -1;
			}
		});
		assertEquals(expected, result[0]);
		return bitmap;
	}

	private static void assertColor(Bitmap bitmap, int x, int y, int expected) {
		int actual = bitmap.getPixel(x, y);
		int[] shifts = {0, 8, 16, 24};
		for (int shift : shifts)
			if (Math.abs((actual >> shift & 0xff) - (expected >> shift & 0xff)) > 8)
				fail(x + "," + y + " is " + Integer.toHexString(actual) + ", not " + Integer.toHexString(expected));
	}

	private void checkFormat(int requested, int reported, int nativeFormat) throws Exception {
		show(requested, 60);
		assertEquals(reported, format);
		checkBuffer(nativeFormat);
	}

	private void checkBuffer(int nativeFormat) {
		assertEquals(nativeFormat, format());
		assertEquals(0, lock());
		assertEquals(nativeFormat, buffer(3));
		assertEquals(60, buffer(0));
		assertEquals(60, buffer(1));
		assertTrue(buffer(2) >= 60);
		assertEquals(0, post());
	}

	public void testBufferHasTheFormatOfTheHolder() throws Exception {
		checkFormat(DEFAULT, PixelFormat.RGB_565, PixelFormat.RGB_565);
		checkFormat(PixelFormat.RGBX_8888, PixelFormat.RGBX_8888, PixelFormat.RGBX_8888);
		checkFormat(PixelFormat.TRANSLUCENT, PixelFormat.TRANSLUCENT, PixelFormat.RGBA_8888);
		checkFormat(PixelFormat.RGBA_8888, PixelFormat.RGBA_8888, PixelFormat.RGBA_8888);
		checkFormat(PixelFormat.RGBA_F16, PixelFormat.RGBA_F16, PixelFormat.RGBA_F16);
		checkFormat(PixelFormat.RGBA_1010102, PixelFormat.RGBA_1010102, PixelFormat.RGBA_1010102);
		checkFormat(ImageFormat.YV12, ImageFormat.YV12, ImageFormat.YV12);
		assertEquals(64, buffer(2));
	}

	public void testRgb888BufferCannotBeLocked() throws Exception {
		show(PixelFormat.RGB_888, 60);
		assertEquals(PixelFormat.RGB_888, format);
		assertEquals(PixelFormat.RGB_888, format());
		assertEquals(-22, lock());
	}

	public void testFormatZeroGivesTheFormatOfTheHolder() throws Exception {
		show(PixelFormat.RGBX_8888, 60);
		assertEquals(0, setFormat(PixelFormat.RGBA_8888));
		assertEquals(PixelFormat.RGBA_8888, format());
		assertEquals(0, setFormat(0));
		assertEquals(PixelFormat.RGBX_8888, format());
	}

	public void testNewHolderFormatChangesTheSurface() throws Exception {
		show(DEFAULT, 60);
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				view.getHolder().setFormat(PixelFormat.RGBX_8888);
			}
		});
		awaitChange(2);
		assertEquals(PixelFormat.RGBX_8888, format);
		release();
		open(view.getHolder().getSurface());
		checkBuffer(PixelFormat.RGBX_8888);
	}

	private void checkResizeOfALockedWindow(int from, final int to) throws Exception {
		show(DEFAULT, from);
		setFormat(PixelFormat.RGBA_8888);
		assertEquals(0, lock());
		assertEquals(from, buffer(0));
		fillRgba(0xff0000ff);
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				ViewGroup.LayoutParams params = view.getLayoutParams();
				params.width = to;
				params.height = to;
				view.setLayoutParams(params);
			}
		});
		Wait.until("new size", new Wait() {
			@Override
			boolean done() {
				return size == to;
			}
		});
		assertEquals(0, post());
		Wait.until("buffer with the new size", new Wait() {
			@Override
			boolean done() {
				assertEquals(0, lock());
				fillRgba(0xff00ff00);
				boolean resized = buffer(0) == to && buffer(1) == to;
				assertEquals(0, post());
				return resized;
			}
		});
	}

	public void testLockedWindowCanGrow() throws Exception {
		checkResizeOfALockedWindow(100, 160);
	}

	public void testLockedWindowCanShrink() throws Exception {
		checkResizeOfALockedWindow(160, 100);
	}

	public void testPostWithoutLockFails() throws Exception {
		show(DEFAULT, 60);
		assertEquals(0, lock());
		assertEquals(0, post());
		assertTrue(post() != 0);
	}

	public void testPixelCopyConvertsAYv12Buffer() throws Exception {
		show(ImageFormat.YV12, 64);
		assertEquals(0, lock());
		fillYv12();
		assertEquals(0, post());
		Bitmap all = copy(null, PixelCopy.SUCCESS);
		assertColor(all, 16, 16, Color.WHITE);
		assertColor(all, 48, 16, Color.BLACK);
		assertColor(all, 16, 48, Color.RED);
		assertColor(all, 48, 48, Color.GREEN);
		Bitmap part = copy(new Rect(32, 32, 96, 96), PixelCopy.SUCCESS);
		assertColor(part, 4, 4, Color.GREEN);
		assertColor(part, 60, 60, Color.GREEN);
		copy(new Rect(100, 100, 120, 120), PixelCopy.ERROR_UNKNOWN);
	}

	private void checkCanvas(boolean hardware) throws Exception {
		show(DEFAULT, 64);
		SurfaceHolder holder = view.getHolder();
		Canvas canvas = hardware ? holder.lockHardwareCanvas() : holder.lockCanvas();
		assertEquals(hardware, canvas.isHardwareAccelerated());
		Paint paint = new Paint();
		canvas.drawColor(Color.RED);
		paint.setColor(Color.GREEN);
		canvas.drawRect(32, 0, 64, 32, paint);
		paint.setColor(Color.BLUE);
		canvas.drawRect(0, 32, 32, 64, paint);
		paint.setColor(Color.WHITE);
		canvas.drawRect(32, 32, 64, 64, paint);
		holder.unlockCanvasAndPost(canvas);
		Bitmap bitmap = copy(null, PixelCopy.SUCCESS);
		assertColor(bitmap, 16, 16, Color.RED);
		assertColor(bitmap, 48, 16, Color.GREEN);
		assertColor(bitmap, 16, 48, Color.BLUE);
		assertColor(bitmap, 48, 48, Color.WHITE);
	}

	public void testLockedCanvasShowsItsContent() throws Exception {
		checkCanvas(false);
	}

	public void testLockedHardwareCanvasShowsItsContent() throws Exception {
		checkCanvas(true);
	}
}
