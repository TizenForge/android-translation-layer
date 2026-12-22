package test.junit;

import android.app.Activity;
import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.test.InstrumentationTestCase;
import android.view.TextureView;
import android.view.ViewTreeObserver;
import java.util.concurrent.atomic.AtomicInteger;

public class TextureViewReleaseTest extends InstrumentationTestCase {
	public static class TestActivity extends Activity {
		TextureView view;

		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			view = new TextureView(this);
			setContentView(view);
		}
	}

	private static void swap(EGLDisplay display, EGLSurface surface, int times) {
		for (int i = 0; i < times; i++) {
			GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
			EGL14.eglSwapBuffers(display, surface);
		}
	}

	private void draw(final TextureView view, final int times) throws Throwable {
		final AtomicInteger draws = new AtomicInteger();
		final ViewTreeObserver.OnPreDrawListener listener = new ViewTreeObserver.OnPreDrawListener() {
			@Override
			public boolean onPreDraw() {
				draws.incrementAndGet();
				view.postInvalidate();
				return true;
			}
		};
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				view.getViewTreeObserver().addOnPreDrawListener(listener);
				view.invalidate();
			}
		});
		Wait.until("the view draws", new Wait() {
			@Override
			boolean done() {
				return draws.get() >= times;
			}
		});
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				view.getViewTreeObserver().removeOnPreDrawListener(listener);
			}
		});
	}

	public void testRendererOfAReleasedTextureFailsAndTheViewStillDraws() throws Throwable {
		TestActivity activity = launchActivity(getInstrumentation().getTargetContext().getPackageName(), TestActivity.class, null);
		final TextureView view = activity.view;
		Wait.until("the texture is available", new Wait() {
			@Override
			boolean done() {
				return view.isAvailable();
			}
		});
		final SurfaceTexture texture = view.getSurfaceTexture();
		final AtomicInteger frames = new AtomicInteger();
		texture.setOnFrameAvailableListener(new SurfaceTexture.OnFrameAvailableListener() {
			@Override
			public void onFrameAvailable(SurfaceTexture surfaceTexture) {
				frames.incrementAndGet();
			}
		}, new Handler(Looper.getMainLooper()));

		EGLDisplay display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
		int[] version = new int[2];
		assertTrue(EGL14.eglInitialize(display, version, 0, version, 1));
		EGLConfig config = GlTestCase.config(display);
		EGLContext context = GlTestCase.context(display, config);
		EGLSurface surface = EGL14.eglCreateWindowSurface(display, config, texture, new int[] {EGL14.EGL_NONE}, 0);
		assertTrue(EGL14.eglMakeCurrent(display, surface, surface, context));
		swap(display, surface, 20);
		Wait.until("a frame is available", new Wait() {
			@Override
			boolean done() {
				return frames.get() > 0;
			}
		});

		texture.release();
		assertTrue(texture.isReleased());
		getInstrumentation().waitForIdleSync();
		int before = frames.get();
		GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
		assertFalse(EGL14.eglSwapBuffers(display, surface));
		assertEquals(EGL14.EGL_BAD_SURFACE, EGL14.eglGetError());
		swap(display, surface, 20);
		EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
		EGL14.eglDestroySurface(display, surface);
		EGL14.eglDestroyContext(display, context);

		draw(view, 5);
		assertEquals(before, frames.get());
		assertSame(texture, view.getSurfaceTexture());
		activity.finish();
	}
}
