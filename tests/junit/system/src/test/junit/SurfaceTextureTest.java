package test.junit;

import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.test.InstrumentationTestCase;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public class SurfaceTextureTest extends InstrumentationTestCase {
	private final LinkedBlockingQueue<String> threads = new LinkedBlockingQueue<>();
	private final HandlerThread worker = new HandlerThread("worker");
	private SurfaceTexture texture;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		worker.start();
	}

	@Override
	protected void tearDown() throws Exception {
		texture.release();
		worker.quitSafely();
		super.tearDown();
	}

	private final Runnable create = new Runnable() {
		@Override
		public void run() {
			create(null);
		}
	};

	private void create(Handler handler) {
		texture = new SurfaceTexture(false);
		texture.setDefaultBufferSize(64, 64);
		texture.setOnFrameAvailableListener(new SurfaceTexture.OnFrameAvailableListener() {
			@Override
			public void onFrameAvailable(SurfaceTexture texture) {
				threads.add(Thread.currentThread().getName());
			}
		}, handler);
	}

	private void assertFrameOn(String thread) throws Exception {
		EGLDisplay display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
		int[] version = new int[2];
		assertTrue(EGL14.eglInitialize(display, version, 0, version, 1));
		int[] wanted = {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
			EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT, EGL14.EGL_NONE};
		EGLConfig[] configs = new EGLConfig[1];
		EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, new int[1], 0);
		EGLContext context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
			new int[] {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
		EGLSurface surface = EGL14.eglCreateWindowSurface(display, configs[0], texture, new int[] {EGL14.EGL_NONE}, 0);
		assertTrue(EGL14.eglMakeCurrent(display, surface, surface, context));
		GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
		assertTrue(EGL14.eglSwapBuffers(display, surface));
		assertEquals(thread, threads.poll(10, TimeUnit.SECONDS));
		EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
		EGL14.eglDestroySurface(display, surface);
		EGL14.eglDestroyContext(display, context);
	}

	public void testListenerRunsOnTheThreadOfItsHandler() throws Exception {
		create(new Handler(worker.getLooper()));
		assertFrameOn("worker");
	}

	public void testListenerRunsOnTheThreadOfTheCreator() throws Exception {
		getInstrumentation().runOnMainSync(create);
		assertFrameOn("main");
		texture.release();
		Handler handler = new Handler(worker.getLooper());
		assertTrue(handler.post(create));
		final CountDownLatch done = new CountDownLatch(1);
		handler.post(new Runnable() {
			@Override
			public void run() {
				done.countDown();
			}
		});
		assertTrue(done.await(10, TimeUnit.SECONDS));
		assertFrameOn("worker");
	}

	public void testListenerOfAThreadWithoutLooperRunsOnTheMainThread() throws Exception {
		Thread plain = new Thread(create);
		plain.start();
		plain.join();
		assertFrameOn("main");
	}
}
