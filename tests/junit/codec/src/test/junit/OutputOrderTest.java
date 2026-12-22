package test.junit;

import android.content.res.AssetFileDescriptor;
import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import android.view.Surface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class OutputOrderTest extends InstrumentationTestCase {
	private static final long LIMIT_MS = 20000;
	private static final long WAIT_US = 10000;

	private final List<Long> queued = new ArrayList<Long>();
	private final List<Long> decoded = new ArrayList<Long>();
	private MediaExtractor extractor;
	private MediaCodec codec;
	private SurfaceTexture texture;
	private Surface surface;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		extractor = new MediaExtractor();
		AssetFileDescriptor clip = getInstrumentation().getContext().getAssets().openFd("reordered.mp4");
		extractor.setDataSource(clip.getFileDescriptor(), clip.getStartOffset(), clip.getLength());
		clip.close();
		extractor.selectTrack(0);
		texture = new SurfaceTexture(0);
		surface = new Surface(texture);
		codec = MediaCodec.createDecoderByType("video/avc");
		codec.configure(extractor.getTrackFormat(0), surface, null, 0);
		codec.start();
	}

	@Override
	protected void tearDown() throws Exception {
		codec.release();
		extractor.release();
		surface.release();
		texture.release();
		super.tearDown();
	}

	private void decodeAll() {
		MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
		long limit = SystemClock.uptimeMillis() + LIMIT_MS;
		boolean inputEnded = false;
		while (true) {
			assertTrue("decoded " + decoded.size() + " of " + queued.size(), SystemClock.uptimeMillis() < limit);
			int input = inputEnded ? -1 : codec.dequeueInputBuffer(WAIT_US);
			if (input >= 0)
				inputEnded = queueNext(input);
			int output = codec.dequeueOutputBuffer(info, WAIT_US);
			if (output < 0)
				continue;
			codec.releaseOutputBuffer(output, false);
			if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0)
				return;
			decoded.add(info.presentationTimeUs);
		}
	}

	private boolean queueNext(int input) {
		int size = extractor.readSampleData(codec.getInputBuffer(input), 0);
		if (size < 0) {
			codec.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
			return true;
		}
		queued.add(extractor.getSampleTime());
		codec.queueInputBuffer(input, 0, size, extractor.getSampleTime(), 0);
		extractor.advance();
		return false;
	}

	public void testFramesComeInPresentationOrder() {
		decodeAll();
		List<Long> sorted = new ArrayList<Long>(queued);
		Collections.sort(sorted);
		assertFalse(sorted.equals(queued));
		assertEquals(sorted, decoded);
	}
}
