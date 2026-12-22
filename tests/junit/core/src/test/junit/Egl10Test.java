package test.junit;

import junit.framework.TestCase;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLContext;
import javax.microedition.khronos.egl.EGLDisplay;
import javax.microedition.khronos.egl.EGLSurface;

public class Egl10Test extends TestCase {
	private static final int EGL_CONTEXT_CLIENT_VERSION = 0x3098;
	private static final int EGL_OPENGL_ES2_BIT = 4;

	public void testContextOnAPbufferSurface() {
		EGL10 egl = (EGL10)EGLContext.getEGL();
		EGLDisplay display = egl.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY);
		int[] version = new int[2];
		assertTrue(egl.eglInitialize(display, version));
		assertEquals(1, version[0]);
		EGLConfig[] configs = new EGLConfig[1];
		int[] count = new int[1];
		int[] wanted = {EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL10.EGL_SURFACE_TYPE, EGL10.EGL_PBUFFER_BIT, EGL10.EGL_NONE};
		assertTrue(egl.eglChooseConfig(display, wanted, configs, 1, count));
		assertEquals(1, count[0]);
		int[] red = new int[1];
		assertTrue(egl.eglGetConfigAttrib(display, configs[0], EGL10.EGL_RED_SIZE, red));
		assertTrue(red[0] >= 8);
		EGLContext context = egl.eglCreateContext(display, configs[0], EGL10.EGL_NO_CONTEXT, new int[] {EGL_CONTEXT_CLIENT_VERSION, 2, EGL10.EGL_NONE});
		assertNotSame(EGL10.EGL_NO_CONTEXT, context);
		EGLSurface surface = egl.eglCreatePbufferSurface(display, configs[0], new int[] {EGL10.EGL_WIDTH, 4, EGL10.EGL_HEIGHT, 4, EGL10.EGL_NONE});
		assertNotSame(EGL10.EGL_NO_SURFACE, surface);
		assertTrue(egl.eglMakeCurrent(display, surface, surface, context));
		assertEquals(context, egl.eglGetCurrentContext());
		assertTrue(egl.eglMakeCurrent(display, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT));
		assertTrue(egl.eglDestroySurface(display, surface));
		assertTrue(egl.eglDestroyContext(display, context));
	}
}
