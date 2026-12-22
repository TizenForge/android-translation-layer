package test.junit;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class AsyncCodecTest extends InstrumentationTestCase {
	private static final long LIMIT_MS = 10000;
	private static final int QUIET_MS = 300;

	private final CodecCallback callback = new CodecCallback();
	private HandlerThread thread;
	private Handler handler;
	private MediaCodec codec;
	private AacClip clip;
	private boolean ended;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		clip = new AacClip(getInstrumentation().getContext().getAssets());
		thread = new HandlerThread("codec");
		thread.start();
		handler = new Handler(thread.getLooper());
		codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
	}

	@Override
	protected void tearDown() throws Exception {
		codec.release();
		thread.quit();
		super.tearDown();
	}

	private void start() {
		codec.setCallback(callback, handler);
		codec.configure(AacClip.format(), null, null, 0);
		codec.start();
	}

	private void queue(int index, int frame, long baseUs) {
		if (frame == clip.frames.size()) {
			codec.queueInputBuffer(index, 0, 0, baseUs + AacClip.timeUs(frame), MediaCodec.BUFFER_FLAG_END_OF_STREAM);
			return;
		}
		byte[] data = clip.frames.get(frame);
		codec.getInputBuffer(index).put(data);
		codec.queueInputBuffer(index, 0, data.length, baseUs + AacClip.timeUs(frame), 0);
	}

	private List<Long> decode(int from, int to, long baseUs) throws InterruptedException {
		List<Long> times = new ArrayList<Long>();
		boolean toTheEnd = to == clip.frames.size();
		int last = toTheEnd ? to : to - 1;
		int next = from;
		long limit = SystemClock.uptimeMillis() + LIMIT_MS;
		while (toTheEnd ? !ended : times.size() < to - from - 2) {
			assertTrue("decoded " + times.size(), SystemClock.uptimeMillis() < limit);
			Integer input = next <= last ? callback.pollInput() : null;
			if (input != null)
				queue(input, next++, baseUs);
			CodecCallback.Output output = callback.takeOutput();
			if (output == null)
				continue;
			if (output.info.size > 0)
				times.add(output.info.presentationTimeUs / 1000);
			ended |= (output.info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
			codec.releaseOutputBuffer(output.index, false);
		}
		return times;
	}

	private void assertFails(Class<? extends RuntimeException> type, Runnable action) {
		try {
			action.run();
		} catch (RuntimeException error) {
			assertEquals(type, error.getClass());
			return;
		}
		fail("no " + type.getName());
	}

	private void awaitQuiet() {
		final int[] seen = {-1};
		final long[] since = {0};
		new Condition() {
			@Override
			boolean met() {
				int events = callback.eventCount();
				if (seen[0] != events) {
					seen[0] = events;
					since[0] = SystemClock.uptimeMillis();
				}
				return SystemClock.uptimeMillis() - since[0] >= QUIET_MS;
			}
		}.await();
	}

	public void testCallbackCannotChangeWhileTheCodecRuns() {
		codec.configure(AacClip.format(), null, null, 0);
		codec.start();
		Runnable change = new Runnable() {
			@Override
			public void run() {
				codec.setCallback(callback);
			}
		};
		assertFails(IllegalStateException.class, change);
		codec.stop();
		codec.setCallback(callback);
		codec.release();
		assertFails(IllegalStateException.class, change);
	}

	public void testPollingFailsWithACallback() {
		start();
		assertFails(IllegalStateException.class, new Runnable() {
			@Override
			public void run() {
				codec.dequeueInputBuffer(0);
			}
		});
		assertFails(IllegalStateException.class, new Runnable() {
			@Override
			public void run() {
				codec.dequeueOutputBuffer(new MediaCodec.BufferInfo(), 0);
			}
		});
		assertFails(IllegalStateException.class, new Runnable() {
			@Override
			public void run() {
				codec.getInputBuffers();
			}
		});
		assertFails(IllegalStateException.class, new Runnable() {
			@Override
			public void run() {
				codec.getOutputBuffers();
			}
		});
	}

	public void testFormatComesBeforeTheFirstOutput() throws Exception {
		start();
		List<Long> times = decode(0, 15, 0);
		assertEquals(46, (long)times.get(2));
		assertSame(thread, callback.thread);
		assertEquals(0, callback.order.indexOf("FOOO"));
		assertEquals(0, callback.order.lastIndexOf("F"));
		assertEquals(AacClip.RATE, callback.format.getInteger(MediaFormat.KEY_SAMPLE_RATE));
		assertEquals(2, callback.format.getInteger(MediaFormat.KEY_CHANNEL_COUNT));
		assertEquals(MediaFormat.MIMETYPE_AUDIO_RAW, callback.format.getString(MediaFormat.KEY_MIME));
		assertEquals(AacClip.RATE, codec.getOutputFormat().getInteger(MediaFormat.KEY_SAMPLE_RATE));
	}

	public void testOldBuffersComeBeforeAMessagePostedAfterFlush() throws Exception {
		start();
		decode(0, 15, 0);
		codec.flush();
		callback.ignoreBuffers();
		final CountDownLatch posted = new CountDownLatch(1);
		handler.post(new Runnable() {
			@Override
			public void run() {
				callback.useNewBuffers();
				posted.countDown();
			}
		});
		codec.start();
		// The deque of the callback holds old indexes until the posted message clears it.
		assertTrue(posted.await(LIMIT_MS, TimeUnit.MILLISECONDS));
		assertEquals(10348, (long)decode(15, 30, 10000000).get(0));
	}

	public void testFlushedCodecWaitsForStart() throws Exception {
		start();
		decode(0, 15, 0);
		awaitQuiet();
		assertTrue(callback.hasInput());
		final int[] flushed = new int[1];
		final Runnable flush = new Runnable() {
			@Override
			public void run() {
				codec.flush();
				callback.useNewBuffers();
				flushed[0] = callback.inputEventCount();
			}
		};
		runOnCodecThread(flush);
		awaitQuiet();
		assertEquals(flushed[0], callback.inputEventCount());
		codec.start();
		int first = 30;
		List<Long> times = decode(first, clip.frames.size(), 20000000);
		assertEquals(20696, (long)times.get(0));
		assertEquals(clip.frames.size() - first, times.size());
	}

	private void runOnCodecThread(final Runnable action) {
		final boolean[] done = new boolean[1];
		handler.post(new Runnable() {
			@Override
			public void run() {
				action.run();
				done[0] = true;
			}
		});
		new Condition() {
			@Override
			boolean met() {
				return done[0];
			}
		}.await();
	}

	public void testStoppedCodecSendsNoEvents() throws Exception {
		start();
		decode(0, 15, 0);
		awaitQuiet();
		codec.stop();
		int events = callback.eventCount();
		awaitQuiet();
		assertEquals(events, callback.eventCount());
	}

	public void testReleasedBufferCannotBeReleasedAgain() throws Exception {
		start();
		decode(0, clip.frames.size(), 0);
		assertFails(MediaCodec.CodecException.class, new Runnable() {
			@Override
			public void run() {
				codec.releaseOutputBuffer(0, false);
			}
		});
	}
}
