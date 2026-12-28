package test.junit;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import java.util.Arrays;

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

	/* Its GL picture is green with an alpha of 0. "after" gets the GL state after the swap. */
	private SurfaceView transparentGreen(final int format, final StringBuffer after) {
		SurfaceView view = new SurfaceView(activity);
		view.setZOrderMediaOverlay(true);
		view.getHolder().setFormat(format);
		view.getHolder().addCallback(new SurfaceHolder.Callback() {
			@Override
			public void surfaceCreated(SurfaceHolder holder) {
			}

			@Override
			public void surfaceChanged(final SurfaceHolder holder, int format, int width, int height) {
				new Thread() {
					@Override
					public void run() {
						after.append(drawTransparentGreen(holder));
					}
				}.start();
			}

			@Override
			public void surfaceDestroyed(SurfaceHolder holder) {
			}
		});
		return view;
	}

	private static String drawTransparentGreen(SurfaceHolder holder) {
		EGLDisplay display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
		EGL14.eglInitialize(display, new int[1], 0, new int[1], 0);
		int[] wanted = {EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE};
		EGLConfig[] configs = new EGLConfig[1];
		EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, new int[1], 0);
		EGLContext context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, new int[] {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
		EGLSurface surface = EGL14.eglCreateWindowSurface(display, configs[0], holder, new int[] {EGL14.EGL_NONE}, 0);
		EGL14.eglMakeCurrent(display, surface, surface, context);

		GLES20.glClearColor(0, 1, 0, 0);
		GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
		int[] framebuffer = new int[1];
		GLES20.glGenFramebuffers(1, framebuffer, 0);
		GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer[0]);
		GLES20.glEnable(GLES20.GL_SCISSOR_TEST);
		GLES20.glScissor(0, 0, 1, 1);
		GLES20.glColorMask(true, false, true, false);
		boolean swapped = EGL14.eglSwapBuffers(display, surface);

		int[] bound = new int[1];
		boolean[] mask = new boolean[4];
		float[] color = new float[4];
		GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, bound, 0);
		GLES20.glGetBooleanv(GLES20.GL_COLOR_WRITEMASK, mask, 0);
		GLES20.glGetFloatv(GLES20.GL_COLOR_CLEAR_VALUE, color, 0);
		String state = swapped + " " + (bound[0] == framebuffer[0]) + " " + GLES20.glIsEnabled(GLES20.GL_SCISSOR_TEST) + " " + Arrays.toString(mask) + " " + Arrays.toString(color) + " " + GLES20.glGetError();
		EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
		EGL14.eglDestroySurface(display, surface);
		EGL14.eglDestroyContext(display, context);
		return state;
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

	public void testOpaqueSurfaceIgnoresTheAlphaOfItsPicture() throws Throwable {
		StringBuffer after = new StringBuffer();
		show(Color.RED, new int[] {100, 200}, transparentGreen(PixelFormat.OPAQUE, after), filled(Color.BLUE));
		assertBoxPixel(150, 150, Color.BLUE);
		assertBoxPixel(50, 50, Color.GREEN);
		assertEquals("true true true [true, false, true, false] [0.0, 1.0, 0.0, 0.0] 0", after.toString());
	}

	public void testTranslucentSurfaceUsesTheAlphaOfItsPicture() throws Throwable {
		StringBuffer after = new StringBuffer();
		show(Color.RED, new int[] {100, 200}, transparentGreen(PixelFormat.TRANSLUCENT, after), filled(Color.BLUE));
		assertBoxPixel(150, 150, Color.BLUE);
		assertBoxPixel(50, 50, Color.CYAN);
		assertEquals("true true true [true, false, true, false] [0.0, 1.0, 0.0, 0.0] 0", after.toString());
	}
}
