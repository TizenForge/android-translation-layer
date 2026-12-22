package test.junit;

import android.graphics.SurfaceTexture;
import android.view.Surface;
import junit.framework.TestCase;

public class SurfaceFrameRateTest extends TestCase {
	private Surface surface;

	@Override
	protected void setUp() {
		surface = new Surface(new SurfaceTexture(0));
	}

	@Override
	protected void tearDown() {
		surface.release();
	}

	private void assertRefused(float rate, int compatibility) {
		try {
			surface.setFrameRate(rate, compatibility);
		} catch (IllegalArgumentException e) {
			assertEquals("Invalid argument to Surface.setFrameRate()", e.getMessage());
			return;
		}
		fail(rate + " " + compatibility);
	}

	public void testAcceptsAnyFiniteRateThatIsNotNegative() {
		for (float rate : new float[] {0f, 24f, 60f, 1000f}) {
			surface.setFrameRate(rate, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT);
			surface.setFrameRate(rate, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);
		}
	}

	public void testRefusesAWrongRate() {
		assertRefused(-1f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT);
		assertRefused(Float.NaN, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT);
		assertRefused(Float.POSITIVE_INFINITY, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT);
	}

	public void testRefusesAnUnknownCompatibility() {
		assertRefused(24f, 2);
		assertRefused(24f, 9);
	}

	public void testAcceptsEachChangeStrategy() {
		surface.setFrameRate(50f, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE, Surface.CHANGE_FRAME_RATE_ALWAYS);
		surface.setFrameRate(25f, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE, Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS);
		surface.setFrameRate(24f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT, 5);
	}

	public void testReleasedSurfaceThrows() {
		surface.release();
		assertFalse(surface.isValid());
		try {
			surface.setFrameRate(24f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT);
		} catch (IllegalStateException e) {
			assertEquals("Surface has already been released.", e.getMessage());
			return;
		}
		fail();
	}
}
