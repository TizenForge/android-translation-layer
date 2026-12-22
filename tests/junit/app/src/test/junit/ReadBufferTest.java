package test.junit;

import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES30;
import junit.framework.TestCase;

public class ReadBufferTest extends TestCase {
	private EGLDisplay display;
	private EGLContext context;
	private EGLSurface surface;

	@Override
	protected void setUp() {
		display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
		assertTrue(EGL14.eglInitialize(display, new int[2], 0, new int[2], 1));
		EGLConfig[] configs = new EGLConfig[1];
		int[] wanted = {EGL14.EGL_RENDERABLE_TYPE, 0x40, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE};
		assertTrue(EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, new int[1], 0));
		context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, new int[] {EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE}, 0);
		surface = EGL14.eglCreatePbufferSurface(display, configs[0], new int[] {EGL14.EGL_WIDTH, 4, EGL14.EGL_HEIGHT, 4, EGL14.EGL_NONE}, 0);
		assertTrue(EGL14.eglMakeCurrent(display, surface, surface, context));
	}

	@Override
	protected void tearDown() {
		EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
		EGL14.eglDestroySurface(display, surface);
		EGL14.eglDestroyContext(display, context);
	}

	private static void assertValue(int expected, int name) {
		int[] value = {-1};
		GLES30.glGetIntegerv(name, value, 0);
		assertEquals(expected, value[0]);
	}

	public void testReadAndDrawBuffersCanBeNone() {
		GLES30.glReadBuffer(GLES30.GL_NONE);
		assertValue(GLES30.GL_NONE, GLES30.GL_READ_BUFFER);
		GLES30.glReadBuffer(GLES30.GL_BACK);
		assertValue(GLES30.GL_BACK, GLES30.GL_READ_BUFFER);
		GLES30.glDrawBuffers(1, new int[] {GLES30.GL_NONE}, 0);
		assertValue(GLES30.GL_NONE, GLES30.GL_DRAW_BUFFER0);
		assertEquals(GLES30.GL_NO_ERROR, GLES30.glGetError());
	}
}
