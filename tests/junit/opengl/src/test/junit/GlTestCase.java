package test.junit;

import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.test.AndroidTestCase;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public abstract class GlTestCase extends AndroidTestCase {
	private static final int ES3_BIT = 0x40;

	EGLDisplay display;
	EGLConfig config;
	EGLContext context;
	private EGLSurface pbuffer;

	@Override
	protected void setUp() {
		display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
		int[] version = new int[2];
		assertTrue(EGL14.eglInitialize(display, version, 0, version, 1));
		config = config(display);
		context = context(display, config);
		pbuffer = EGL14.eglCreatePbufferSurface(display, config, new int[] {EGL14.EGL_WIDTH, 4, EGL14.EGL_HEIGHT, 4, EGL14.EGL_NONE}, 0);
		assertTrue(EGL14.eglMakeCurrent(display, pbuffer, pbuffer, context));
	}

	static EGLConfig config(EGLDisplay display) {
		int[] attributes = {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
			EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT | EGL14.EGL_WINDOW_BIT, EGL14.EGL_RENDERABLE_TYPE, ES3_BIT, EGL14.EGL_NONE};
		EGLConfig[] configs = new EGLConfig[1];
		int[] count = new int[1];
		assertTrue(EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0));
		assertEquals(1, count[0]);
		return configs[0];
	}

	static EGLContext context(EGLDisplay display, EGLConfig config) {
		return EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, new int[] {EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE}, 0);
	}

	@Override
	protected void tearDown() {
		noContext();
		EGL14.eglDestroySurface(display, pbuffer);
		EGL14.eglDestroyContext(display, context);
		EGL14.eglGetError();
	}

	void noContext() {
		EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
	}

	static int texture() {
		int[] id = new int[1];
		GLES20.glGenTextures(1, id, 0);
		GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0]);
		GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
		GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST);
		return id[0];
	}

	static String textureBytes(int texture, int width, int height) {
		int[] id = new int[1];
		GLES20.glGenFramebuffers(1, id, 0);
		GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, id[0]);
		GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texture, 0);
		assertEquals(GLES20.GL_FRAMEBUFFER_COMPLETE, GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER));
		ByteBuffer bytes = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder());
		GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, bytes);
		GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
		GLES20.glDeleteFramebuffers(1, id, 0);
		StringBuilder text = new StringBuilder();
		while (bytes.hasRemaining())
			text.append(String.format("%02x", bytes.get() & 0xff));
		return text.toString();
	}

	static void assertNoGlError() {
		assertEquals(GLES20.GL_NO_ERROR, GLES20.glGetError());
	}
}
