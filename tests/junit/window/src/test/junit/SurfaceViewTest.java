package test.junit;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;

public class SurfaceViewTest extends WindowTestCase {
	private static final int LEFT = 300;
	private static final int TOP = 300;

	private FrameLayout box;

	private SurfaceView filled(final int color) {
		SurfaceView view = new SurfaceView(activity);
		view.getHolder().addCallback(new SurfaceHolder.Callback() {
			@Override
			public void surfaceCreated(SurfaceHolder holder) {
			}

			@Override
			public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
				Canvas canvas = holder.lockCanvas();
				canvas.drawColor(color);
				holder.unlockCanvasAndPost(canvas);
			}

			@Override
			public void surfaceDestroyed(SurfaceHolder holder) {
			}
		});
		return view;
	}

	private View cover(int color) {
		View view = new View(activity);
		view.setBackgroundColor(color);
		return view;
	}

	private void show(final int background, final int[] sizes, final View... views) throws Throwable {
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				box = new FrameLayout(activity);
				box.setBackgroundColor(background);
				for (int i = 0; i < views.length; i++)
					box.addView(views[i], new FrameLayout.LayoutParams(sizes[i], sizes[i]));
				FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(300, 300);
				params.leftMargin = LEFT;
				params.topMargin = TOP;
				activity.root.addView(box, params);
			}
		});
		waitForLayout(box);
	}

	private void assertBoxPixel(int x, int y, int color) {
		assertPixel(LEFT + x, TOP + y, color);
	}

	private int drawnPixel(final int x, final int y) throws Throwable {
		final int[] pixel = new int[1];
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				Bitmap bitmap = Bitmap.createBitmap(box.getWidth(), box.getHeight(), Bitmap.Config.ARGB_8888);
				box.draw(new Canvas(bitmap));
				pixel[0] = bitmap.getPixel(x, y);
			}
		});
		return pixel[0];
	}

	public void testSurfaceIsUnderTheViewsOfTheWindow() throws Throwable {
		show(Color.RED, new int[] {200, 100}, filled(Color.GREEN), cover(Color.YELLOW));
		assertBoxPixel(150, 150, Color.GREEN);
		assertBoxPixel(50, 50, Color.YELLOW);
		assertBoxPixel(250, 250, Color.RED);
		assertEquals(0, drawnPixel(150, 150));
	}

	public void testSurfaceOnTopCoversTheViewsOfTheWindow() throws Throwable {
		SurfaceView top = filled(Color.GREEN);
		top.setZOrderOnTop(true);
		show(Color.RED, new int[] {100, 200}, top, cover(Color.YELLOW));
		assertBoxPixel(50, 50, Color.GREEN);
		assertBoxPixel(150, 150, Color.YELLOW);
		assertEquals(Color.YELLOW, drawnPixel(50, 50));
	}

	public void testMediaOverlayIsAboveTheOtherSurfaces() throws Throwable {
		SurfaceView overlay = filled(Color.RED);
		overlay.setZOrderMediaOverlay(true);
		show(Color.WHITE, new int[] {100, 200}, overlay, filled(Color.BLUE));
		assertBoxPixel(50, 50, Color.RED);
		assertBoxPixel(150, 150, Color.BLUE);
		assertEquals(0, drawnPixel(50, 50));
	}

	public void testSurfaceFollowsItsView() throws Throwable {
		final SurfaceView view = filled(Color.GREEN);
		show(Color.RED, new int[] {100}, view);
		assertBoxPixel(50, 50, Color.GREEN);
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				view.setTranslationX(150);
			}
		});
		assertBoxPixel(200, 50, Color.GREEN);
		assertBoxPixel(50, 50, Color.RED);
	}

	public void testSurfaceGoesWithItsVisibility() throws Throwable {
		final SurfaceView view = filled(Color.GREEN);
		show(Color.RED, new int[] {100}, view);
		assertBoxPixel(50, 50, Color.GREEN);
		assertTrue(view.getHolder().getSurface().isValid());
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				view.setVisibility(View.INVISIBLE);
			}
		});
		assertBoxPixel(50, 50, Color.RED);
		assertFalse(view.getHolder().getSurface().isValid());
	}

	public void testFixedSizeIsScaledToTheView() throws Throwable {
		final SurfaceView view = new SurfaceView(activity);
		final Rect[] frame = new Rect[1];
		view.getHolder().setFixedSize(20, 10);
		view.getHolder().addCallback(new SurfaceHolder.Callback() {
			@Override
			public void surfaceCreated(SurfaceHolder holder) {
			}

			@Override
			public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
				frame[0] = holder.getSurfaceFrame();
				Canvas canvas = holder.lockCanvas();
				canvas.drawColor(Color.BLUE);
				canvas.clipRect(0, 0, 10, 10);
				canvas.drawColor(Color.GREEN);
				holder.unlockCanvasAndPost(canvas);
			}

			@Override
			public void surfaceDestroyed(SurfaceHolder holder) {
			}
		});
		show(Color.RED, new int[] {200}, view);
		assertBoxPixel(50, 180, Color.GREEN);
		assertBoxPixel(150, 180, Color.BLUE);
		assertEquals(new Rect(0, 0, 20, 10), frame[0]);
	}
}
