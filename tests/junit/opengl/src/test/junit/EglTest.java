package test.junit;

import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLContext;

public class EglTest extends GlTestCase {
	private static final int UNKNOWN_ATTRIBUTE = 0x7777;

	private final EGL10 egl10 = (EGL10)EGLContext.getEGL();
	private SurfaceTexture texture;

	@Override
	protected void setUp() {
		super.setUp();
		texture = new SurfaceTexture(texture());
		noContext();
		EGL14.eglGetError();
	}

	private EGLSurface windowSurface() {
		return EGL14.eglCreateWindowSurface(display, config, texture, new int[] {EGL14.EGL_NONE}, 0);
	}

	private void failToCreateSurface() {
		texture.release();
		assertEquals(EGL14.EGL_NO_SURFACE, windowSurface());
	}

	private int query(EGLSurface surface, int attribute) {
		int[] value = new int[1];
		assertTrue(EGL14.eglQuerySurface(display, surface, attribute, value, 0));
		return value[0];
	}

	private void assertSurface(int width, int height) {
		EGLSurface surface = windowSurface();
		assertEquals(EGL14.EGL_SUCCESS, EGL14.eglGetError());
		assertEquals(width, query(surface, EGL14.EGL_WIDTH));
		assertEquals(height, query(surface, EGL14.EGL_HEIGHT));
		assertTrue(EGL14.eglMakeCurrent(display, surface, surface, context));
		GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
		assertNoGlError();
		assertTrue(EGL14.eglSwapBuffers(display, surface));
		assertEquals(EGL14.EGL_SUCCESS, EGL14.eglGetError());
		noContext();
		assertTrue(EGL14.eglDestroySurface(display, surface));
	}

	public void testWindowSurfaceTakesTheBufferSizeOfTheSurfaceTexture() {
		assertSurface(1, 1);
		texture.setDefaultBufferSize(64, 32);
		assertSurface(64, 32);
	}

	public void testWindowSurfaceOfAReleasedSurfaceTextureFails() {
		failToCreateSurface();
		assertEquals(EGL14.EGL_BAD_ALLOC, EGL14.eglGetError());
		assertEquals(EGL14.EGL_SUCCESS, EGL14.eglGetError());
	}

	public void testLastFailureSetsTheError() {
		failToCreateSurface();
		assertFalse(EGL14.eglGetConfigAttrib(display, config, UNKNOWN_ATTRIBUTE, new int[1], 0));
		assertEquals(EGL14.EGL_BAD_ATTRIBUTE, EGL14.eglGetError());
	}

	public void testEgl10AndEgl14ShareTheError() {
		failToCreateSurface();
		assertEquals(EGL10.EGL_BAD_ALLOC, egl10.eglGetError());
		assertEquals(EGL10.EGL_SUCCESS, egl10.eglGetError());
		assertFalse(EGL14.eglGetConfigAttrib(display, config, UNKNOWN_ATTRIBUTE, new int[1], 0));
		assertEquals(EGL10.EGL_BAD_ATTRIBUTE, egl10.eglGetError());
	}

	public void testSuccessfulCallClearsTheError() {
		failToCreateSurface();
		assertTrue(egl10.eglInitialize(egl10.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY), new int[2]));
		assertEquals(EGL14.EGL_SUCCESS, EGL14.eglGetError());
	}

	public void testContextNeedsAConfig() {
		try {
			EGL14.eglCreateContext(display, null, EGL14.EGL_NO_CONTEXT, new int[] {EGL14.EGL_NONE}, 0);
			fail();
		} catch (IllegalArgumentException e) {
			assertEquals("Object is set to null.", e.getMessage());
		}
	}
}
