package test.junit;

import android.graphics.SurfaceTexture;
import android.opengl.EGL14;

public class SurfaceTextureReleaseTest extends GlTestCase {
	private SurfaceTexture texture;

	@Override
	protected void setUp() {
		super.setUp();
		texture = new SurfaceTexture(false);
		texture.setDefaultBufferSize(4, 4);
		assertFalse(texture.isReleased());
		texture.release();
	}

	public void testCanBeReleasedTwice() {
		assertTrue(texture.isReleased());
		texture.release();
		assertTrue(texture.isReleased());
	}

	public void testGivesNoSurface() {
		assertEquals(EGL14.EGL_NO_SURFACE, EGL14.eglCreateWindowSurface(display, config, texture, new int[] {EGL14.EGL_NONE}, 0));
	}

	public void testGivesNoImage() {
		try {
			texture.updateTexImage();
			fail();
		} catch (RuntimeException e) {
			assertEquals("Error during updateTexImage (see logcat for details)", e.getMessage());
		}
	}

	public void testGivesTheTransformMatrix() {
		float[] matrix = new float[16];
		texture.getTransformMatrix(matrix);
		for (int i = 0; i < 16; i += 5)
			assertEquals(1f, matrix[i]);
		try {
			texture.getTransformMatrix(new float[4]);
			fail();
		} catch (IllegalArgumentException e) {
			assertNull(e.getMessage());
		}
	}
}
