package test.junit;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.SystemClock;
import android.test.AndroidTestCase;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Constructor;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

public class MediaCodecTest extends AndroidTestCase {
	private static final int RATE = 44100;
	private static final long LIMIT_MS = 20000;
	private static final byte[] SILENT_AAC = {0x21, 0x10, 0x04, 0x60, (byte)0x8c, 0x1c};
	private static final byte[] OPUS_120_MS = {(byte)0xff, 0x06};

	private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
	private MediaCodec codec;

	@Override
	protected void tearDown() {
		if (codec != null)
			codec.release();
	}

	private void start(MediaFormat format) throws Exception {
		codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
		codec.configure(format, null, null, 0);
		codec.start();
	}

	private static MediaFormat aac(int channels, int... config) {
		MediaFormat format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, channels);
		format.setByteBuffer("csd-0", ByteBuffer.wrap(new byte[] {(byte)config[0], (byte)config[1]}));
		return format;
	}

	private boolean queue(byte[] data, long time, int flags) {
		int index = codec.dequeueInputBuffer(5000);
		if (index < 0)
			return false;
		ByteBuffer buffer = codec.getInputBuffer(index);
		buffer.clear();
		buffer.put(data);
		codec.queueInputBuffer(index, 0, data.length, time, flags);
		return true;
	}

	private long decodeSilence(long time, int outputs) {
		long first = -1;
		long end = SystemClock.elapsedRealtime() + LIMIT_MS;
		while (outputs > 0) {
			assertTrue("the decoder gives an output", SystemClock.elapsedRealtime() < end);
			if (queue(SILENT_AAC, time, 0))
				time += 1024L * 1000000 / RATE;
			int index = codec.dequeueOutputBuffer(info, 5000);
			if (index < 0)
				continue;
			if (info.size > 0) {
				outputs--;
				if (first < 0)
					first = info.presentationTimeUs;
			}
			codec.releaseOutputBuffer(index, false);
		}
		return first;
	}

	public void testOutputWaitsForItsTimeout() throws Exception {
		start(aac(2, 0x12, 0x10));
		long start = SystemClock.elapsedRealtime();
		int index;
		do
			index = codec.dequeueOutputBuffer(info, 300000);
		while (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED || index == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED);
		assertEquals(MediaCodec.INFO_TRY_AGAIN_LATER, index);
		assertTrue(SystemClock.elapsedRealtime() - start >= 290);
	}

	public void testAudioOutputFormatIsPcm() throws Exception {
		MediaFormat input = aac(6, 0x12, 0x30);
		start(input);
		MediaFormat output = codec.getOutputFormat();
		assertEquals("audio/raw", output.getString(MediaFormat.KEY_MIME));
		assertEquals(RATE, output.getInteger(MediaFormat.KEY_SAMPLE_RATE));
		assertNotSame(output, codec.getOutputFormat());
		assertEquals("audio/mp4a-latm", input.getString(MediaFormat.KEY_MIME));
		assertEquals(6, input.getInteger(MediaFormat.KEY_CHANNEL_COUNT));
	}

	public void testHeAacOutputHasTheFramesOfTheOutputRate() throws Exception {
		MediaFormat format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2);
		format.setByteBuffer("csd-0", ByteBuffer.wrap(new byte[] {0x2b, (byte)0x92, 0x08}));
		start(format);
		int size = 0;
		long time = 0;
		long end = SystemClock.elapsedRealtime() + LIMIT_MS;
		for (int outputs = 3; outputs > 0;) {
			assertTrue("the decoder gives an output", SystemClock.elapsedRealtime() < end);
			if (queue(SILENT_AAC, time, 0))
				time += 2048L * 1000000 / RATE;
			int index = codec.dequeueOutputBuffer(info, 5000);
			if (index < 0)
				continue;
			if (info.size > 0) {
				outputs--;
				size = info.size;
			}
			codec.releaseOutputBuffer(index, false);
		}
		assertEquals(2048 * 2 * 2, size);
	}

	public void testVideoOutputFormatIsRaw() throws Exception {
		start(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 640, 360));
		MediaFormat output = codec.getOutputFormat();
		assertEquals("video/raw", output.getString(MediaFormat.KEY_MIME));
		assertEquals(640, output.getInteger(MediaFormat.KEY_WIDTH));
		assertEquals(360, output.getInteger(MediaFormat.KEY_HEIGHT));
	}

	public void testNoOutputBeforeInput() throws Exception {
		start(aac(2, 0x12, 0x10));
		assertEquals(MediaCodec.INFO_TRY_AGAIN_LATER, codec.dequeueOutputBuffer(info, 0));
		codec.flush();
		assertEquals(MediaCodec.INFO_TRY_AGAIN_LATER, codec.dequeueOutputBuffer(info, 0));
	}

	public void testMp3DecoderStarts() throws Exception {
		start(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_MPEG, RATE, 2));
		assertTrue(codec.dequeueInputBuffer(1000000) >= 0);
	}

	public void testDequeueInputWaitsWhenTheAppHoldsAllBuffers() throws Exception {
		start(aac(2, 0x12, 0x10));
		long waited = 0;
		int index = 0;
		for (int held = 0; index >= 0; held++) {
			assertTrue("the number of input buffers has a limit", held < 64);
			long begin = SystemClock.elapsedRealtime();
			index = codec.dequeueInputBuffer(300000);
			waited = SystemClock.elapsedRealtime() - begin;
		}
		assertEquals(MediaCodec.INFO_TRY_AGAIN_LATER, index);
		assertTrue("waited " + waited, waited >= 250);
	}

	public void testFlushDropsTheOldOutput() throws Exception {
		start(aac(2, 0x12, 0x10));
		assertEquals(0, decodeSilence(0, 3));
		codec.flush();
		assertEquals(10000000, decodeSilence(10000000, 1));
	}

	public void testOpusPacketOf120MsFitsTheOutputBuffer() throws Exception {
		MediaFormat format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, 48000, 2);
		ByteBuffer head = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN);
		head.put("OpusHead".getBytes("US-ASCII")).put((byte)1).put((byte)2).putShort((short)0).putInt(48000).putShort((short)0).put((byte)0);
		head.flip();
		format.setByteBuffer("csd-0", head);
		format.setByteBuffer("csd-1", ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(0, 0));
		format.setByteBuffer("csd-2", ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(0, 80000000L));
		start(format);
		List<Integer> sizes = new ArrayList<Integer>();
		long end = SystemClock.elapsedRealtime() + LIMIT_MS;
		for (int queued = 0; sizes.size() < 3;) {
			assertTrue("the decoder gives an output", SystemClock.elapsedRealtime() < end);
			if (queued < 3 && queue(OPUS_120_MS, queued * 120000, 0))
				queued++;
			int index = codec.dequeueOutputBuffer(info, 5000);
			if (index < 0)
				continue;
			if (info.size > 0) {
				assertEquals(info.size, codec.getOutputBuffer(index).remaining());
				sizes.add(info.size);
			}
			codec.releaseOutputBuffer(index, false);
		}
		assertEquals("[23040, 23040, 23040]", sizes.toString());
	}

	private static List<byte[]> units(byte[] stream) {
		List<Integer> starts = new ArrayList<Integer>();
		for (int i = 0; i + 3 <= stream.length; i++)
			if (stream[i] == 0 && stream[i + 1] == 0 && stream[i + 2] == 1)
				starts.add(i);
		List<byte[]> units = new ArrayList<byte[]>();
		for (int i = 0; i < starts.size(); i++) {
			int end = i + 1 < starts.size() ? starts.get(i + 1) : stream.length;
			ByteArrayOutputStream unit = new ByteArrayOutputStream();
			unit.write(0);
			unit.write(stream, starts.get(i), end - starts.get(i));
			units.add(unit.toByteArray());
		}
		return units;
	}

	private MediaFormat clip(List<byte[]> frames) throws Exception {
		MediaFormat format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 320, 240);
		for (byte[] unit : units(MediaFiles.asset(getContext(), "clip.h264"))) {
			int type = unit[4] & 31;
			if (type == 7 && !format.containsKey("csd-0"))
				format.setByteBuffer("csd-0", ByteBuffer.wrap(unit));
			else if (type == 8 && !format.containsKey("csd-1"))
				format.setByteBuffer("csd-1", ByteBuffer.wrap(unit));
			else if (type == 1 || type == 5)
				frames.add(unit);
		}
		return format;
	}

	public void testNewVideoSizeChangesTheOutputFormat() throws Exception {
		List<byte[]> frames = new ArrayList<byte[]>();
		ByteArrayOutputStream frame = new ByteArrayOutputStream();
		for (byte[] unit : units(MediaFiles.asset(getContext(), "resize.h264"))) {
			frame.write(unit);
			if ((unit[4] & 31) == 5) {
				frames.add(frame.toByteArray());
				frame.reset();
			}
		}
		assertEquals(2, frames.size());
		start(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 320, 240));
		int queued = 0;
		String events = "";
		long end = SystemClock.elapsedRealtime() + LIMIT_MS;
		do {
			assertTrue("the decoder ends after " + events, SystemClock.elapsedRealtime() < end);
			if (queued < 2 && queue(frames.get(queued), queued * 100000L, 0))
				queued++;
			else if (queued == 2 && queue(new byte[0], 200000, MediaCodec.BUFFER_FLAG_END_OF_STREAM))
				queued++;
			info.set(0, 0, 0, 0);
			int index = codec.dequeueOutputBuffer(info, 5000);
			if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
				MediaFormat format = codec.getOutputFormat();
				events += format.getInteger(MediaFormat.KEY_WIDTH) + "x" + format.getInteger(MediaFormat.KEY_HEIGHT) + " ";
			} else if (index >= 0) {
				if (info.size > 0)
					events += info.presentationTimeUs + " ";
				codec.releaseOutputBuffer(index, false);
			}
		} while ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) == 0);
		assertEquals("320x240 0 176x144 100000 ", events);
	}

	public void testVideoDecoderStopsWhenTheAppHoldsTheOutputs() throws Exception {
		List<byte[]> frames = new ArrayList<byte[]>();
		MediaFormat format = clip(frames);
		assertEquals(50, frames.size());
		start(format);

		List<Integer> held = new ArrayList<Integer>();
		int queued = 0, outputs = 0, idle = 0;
		while (idle < 200 && queued < frames.size()) {
			idle++;
			if (queue(frames.get(queued), queued * 100000L, 0)) {
				queued++;
				idle = 0;
			}
			int index = codec.dequeueOutputBuffer(info, 5000);
			if (index >= 0) {
				held.add(index);
				outputs++;
				idle = 0;
			}
		}
		assertTrue("the decoder took all frames", queued < frames.size());
		for (int index : held)
			codec.releaseOutputBuffer(index, true);

		boolean endQueued = false, ended = false;
		long end = SystemClock.elapsedRealtime() + LIMIT_MS;
		while (!ended) {
			assertTrue("the decoder comes to the end", SystemClock.elapsedRealtime() < end);
			if (queued < frames.size()) {
				if (queue(frames.get(queued), queued * 100000L, 0))
					queued++;
			} else if (!endQueued) {
				endQueued = queue(new byte[0], queued * 100000L, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
			}
			int index = codec.dequeueOutputBuffer(info, 5000);
			if (index < 0)
				continue;
			ended = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
			if (info.size > 0 || !ended)
				outputs++;
			codec.releaseOutputBuffer(index, true);
		}
		assertEquals(50, outputs);
	}

	// SmartTube configures its video codec seconds after its audio codec gave the first output.
	public void testVideoCodecConfiguredAfterTheAudioCodecGivesFrames() throws Exception {
		start(aac(2, 0x12, 0x10));
		decodeSilence(0, 5);
		List<byte[]> frames = new ArrayList<byte[]>();
		MediaFormat format = clip(frames);
		MediaCodec video = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
		try {
			video.configure(format, null, null, 0);
			video.start();
			int queued = 0;
			long end = SystemClock.elapsedRealtime() + LIMIT_MS;
			while (true) {
				assertTrue("the video decoder gives a frame", SystemClock.elapsedRealtime() < end);
				int input = queued < frames.size() ? video.dequeueInputBuffer(5000) : -1;
				if (input >= 0) {
					ByteBuffer buffer = video.getInputBuffer(input);
					buffer.clear();
					buffer.put(frames.get(queued));
					video.queueInputBuffer(input, 0, frames.get(queued).length, queued * 100000L, 0);
					queued++;
				}
				int index = video.dequeueOutputBuffer(info, 5000);
				if (index >= 0) {
					video.releaseOutputBuffer(index, false);
					break;
				}
			}
		} finally {
			video.release();
		}
	}

	// SmartTube turns the audio off during playback: ExoPlayer pauses and releases its AudioTrack and the audio codec, and renders the video alone.
	public void testVideoGoesOnAfterTheAppReleasesTheAudio() throws Exception {
		start(aac(2, 0x12, 0x10));
		List<byte[]> frames = new ArrayList<byte[]>();
		MediaFormat format = clip(frames);
		MediaCodec video = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
		AudioTrack track = null;
		try {
			video.configure(format, null, null, 0);
			video.start();
			int queued = 0;
			while (queued < 5) {
				int input = video.dequeueInputBuffer(5000);
				if (input < 0)
					continue;
				ByteBuffer buffer = video.getInputBuffer(input);
				buffer.clear();
				buffer.put(frames.get(queued));
				video.queueInputBuffer(input, 0, frames.get(queued).length, queued * 100000L, 0);
				queued++;
			}
			decodeSilence(0, 20);
			track = new AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT, 8192, AudioTrack.MODE_STREAM);
			track.play();
			track.write(new byte[4096], 0, 4096);
			SystemClock.sleep(300);
			track.pause();
			track.flush();
			track.release();
			track = null;
			codec.release();
			codec = null;

			int outputs = 0;
			boolean endQueued = false, ended = false;
			long end = SystemClock.elapsedRealtime() + LIMIT_MS;
			while (!ended) {
				assertTrue("the video decoder comes to the end", SystemClock.elapsedRealtime() < end);
				int input = endQueued ? -1 : video.dequeueInputBuffer(5000);
				if (input >= 0) {
					ByteBuffer buffer = video.getInputBuffer(input);
					buffer.clear();
					if (queued < frames.size()) {
						buffer.put(frames.get(queued));
						video.queueInputBuffer(input, 0, frames.get(queued).length, queued * 100000L, 0);
						queued++;
					} else {
						video.queueInputBuffer(input, 0, 0, queued * 100000L, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
						endQueued = true;
					}
				}
				int index = video.dequeueOutputBuffer(info, 5000);
				if (index < 0)
					continue;
				ended = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
				if (info.size > 0 || !ended)
					outputs++;
				video.releaseOutputBuffer(index, true);
			}
			assertEquals(50, outputs);
		} finally {
			if (track != null)
				track.release();
			video.release();
		}
	}

	public void testAudioCodecStartedDuringVideoPlaybackGivesOutputs() throws Exception {
		List<byte[]> frames = new ArrayList<byte[]>();
		MediaFormat format = clip(frames);
		MediaCodec video = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
		try {
			video.configure(format, null, null, 0);
			video.start();
			int queued = 0, rendered = 0;
			long end = SystemClock.elapsedRealtime() + LIMIT_MS;
			while (rendered < 10) {
				assertTrue("the video decoder gives frames", SystemClock.elapsedRealtime() < end);
				int input = queued < frames.size() ? video.dequeueInputBuffer(5000) : -1;
				if (input >= 0) {
					ByteBuffer buffer = video.getInputBuffer(input);
					buffer.clear();
					buffer.put(frames.get(queued));
					video.queueInputBuffer(input, 0, frames.get(queued).length, queued * 100000L, 0);
					queued++;
				}
				int index = video.dequeueOutputBuffer(info, 5000);
				if (index < 0)
					continue;
				if (info.size > 0)
					rendered++;
				video.releaseOutputBuffer(index, true);
			}
			start(aac(2, 0x12, 0x10));
			assertTrue(decodeSilence(rendered * 100000L, 20) >= 0);
		} finally {
			video.release();
		}
	}

	public void testFlushOfTheAudioCodecAloneKeepsTheVideoGoing() throws Exception {
		List<byte[]> frames = new ArrayList<byte[]>();
		MediaFormat format = clip(frames);
		MediaCodec video = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
		try {
			video.configure(format, null, null, 0);
			video.start();
			int[] state = new int[2];
			renderVideo(video, frames, state, 30);
			start(aac(2, 0x12, 0x10));
			decodeSilence(0, 10);
			codec.flush();
			long time = 0;
			long end = SystemClock.elapsedRealtime() + LIMIT_MS;
			while (state[1] < frames.size() - 5) {
				assertTrue("the video decoder gives frames after the flush, " + state[1] + " so far", SystemClock.elapsedRealtime() < end);
				if (queue(SILENT_AAC, time, 0))
					time += 1024L * 1000000 / RATE;
				int index = codec.dequeueOutputBuffer(info, 0);
				if (index >= 0)
					codec.releaseOutputBuffer(index, false);
				stepVideo(video, frames, state);
			}
		} finally {
			video.release();
		}
	}

	private void renderVideo(MediaCodec video, List<byte[]> frames, int[] state, int target) {
		long end = SystemClock.elapsedRealtime() + LIMIT_MS;
		while (state[1] < target) {
			assertTrue("the video decoder gives frames", SystemClock.elapsedRealtime() < end);
			stepVideo(video, frames, state);
		}
	}

	private void stepVideo(MediaCodec video, List<byte[]> frames, int[] state) {
		int input = state[0] < frames.size() ? video.dequeueInputBuffer(5000) : -1;
		if (input >= 0) {
			ByteBuffer buffer = video.getInputBuffer(input);
			buffer.clear();
			buffer.put(frames.get(state[0]));
			video.queueInputBuffer(input, 0, frames.get(state[0]).length, state[0] * 100000L, 0);
			state[0]++;
		}
		int index = video.dequeueOutputBuffer(info, 5000);
		if (index < 0)
			return;
		if (info.size > 0)
			state[1]++;
		video.releaseOutputBuffer(index, true);
	}

	private static MediaCodec.CodecException error(int code, int action, String message) throws Exception {
		Constructor<MediaCodec.CodecException> constructor = MediaCodec.CodecException.class.getDeclaredConstructor(int.class, int.class, String.class);
		constructor.setAccessible(true);
		return constructor.newInstance(code, action, message);
	}

	public void testCodecExceptionDescribesTheError() throws Exception {
		MediaCodec.CodecException recoverable = error(1100, 2, "text");
		assertTrue(recoverable.isRecoverable());
		assertFalse(recoverable.isTransient());
		assertEquals(1100, recoverable.getErrorCode());
		assertEquals("android.media.MediaCodec.error_1100", recoverable.getDiagnosticInfo());
		assertEquals("text", recoverable.getMessage());
		MediaCodec.CodecException temporary = error(-5, 1, "text");
		assertFalse(temporary.isRecoverable());
		assertTrue(temporary.isTransient());
		assertEquals("android.media.MediaCodec.error_neg_5", temporary.getDiagnosticInfo());
		MediaCodec.CodecException fatal = error(7, 0, "text");
		assertFalse(fatal.isRecoverable());
		assertFalse(fatal.isTransient());
	}
}
