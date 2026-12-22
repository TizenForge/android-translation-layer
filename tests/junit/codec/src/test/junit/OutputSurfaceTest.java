package test.junit;

import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.view.Surface;
import junit.framework.TestCase;

public class OutputSurfaceTest extends TestCase {
	private SurfaceTexture firstTexture;
	private SurfaceTexture secondTexture;
	private Surface first;
	private Surface second;
	private MediaCodec codec;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		firstTexture = new SurfaceTexture(0);
		secondTexture = new SurfaceTexture(0);
		first = new Surface(firstTexture);
		second = new Surface(secondTexture);
		codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
	}

	@Override
	protected void tearDown() throws Exception {
		codec.release();
		first.release();
		second.release();
		firstTexture.release();
		secondTexture.release();
		super.tearDown();
	}

	private void configure(Surface surface) {
		codec.configure(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 320, 240), surface, null, 0);
	}

	private void assertRefused(Class<? extends RuntimeException> type, Surface surface) {
		try {
			codec.setOutputSurface(surface);
		} catch (RuntimeException error) {
			assertEquals(type, error.getClass());
			return;
		}
		fail("no " + type.getName());
	}

	public void testCodecWithoutASurfaceTakesNone() {
		configure(null);
		assertRefused(IllegalStateException.class, first);
	}

	public void testNewSurfaceMustBeValid() {
		configure(first);
		assertRefused(IllegalArgumentException.class, null);
		Surface released = new Surface(new SurfaceTexture(0));
		released.release();
		assertRefused(IllegalArgumentException.class, released);
	}

	public void testSurfaceChangesUntilTheCodecStops() {
		configure(first);
		codec.setOutputSurface(second);
		codec.start();
		codec.setOutputSurface(first);
		codec.stop();
		assertRefused(IllegalStateException.class, second);
	}
}
