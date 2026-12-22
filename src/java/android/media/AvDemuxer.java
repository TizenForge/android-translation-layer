package android.media;

import java.io.IOException;
import java.nio.ByteBuffer;

/* Reads a container with libavformat, for the files that the MP4 parser of MediaExtractor does not know. */
final class AvDemuxer {
	interface Source {
		long length() throws IOException;

		/* Reads at least one byte, and returns the count, or -1 at the end. */
		int readSome(long position, byte[] buffer, int offset, int count) throws IOException;
	}

	private static final int INFO_DURATION = 0;
	private static final int INFO_WIDTH = 1;
	private static final int INFO_HEIGHT = 2;
	private static final int INFO_SAMPLE_RATE = 3;
	private static final int INFO_CHANNELS = 4;
	private static final int INFO_ROTATION = 5;
	private static final int INFO_FRAME_RATE = 6;
	private static final int INFO_BIT_RATE = 7;
	private static final int INFO_PCM_ENCODING = 8;
	private static final int INFO_BIG_ENDIAN = 9;
	private static final int INFO_SAR_WIDTH = 10;
	private static final int INFO_SAR_HEIGHT = 11;
	private static final int INFO_COLOR_RANGE = 12;
	private static final int INFO_COLOR_PRIMARIES = 13;
	private static final int INFO_COLOR_TRANSFER = 14;
	private static final int INFO_TRACK_ID = 15;
	private static final int INFO_PROFILE = 16;

	private static final int AVCOL_RANGE_LIMITED = 1;
	private static final int AVCOL_RANGE_FULL = 2;

	private long handle;
	private final long[] sample = new long[3];

	private AvDemuxer(long handle) {
		this.handle = handle;
	}

	/* Returns null if FFmpeg is absent, or if it finds no track in the source. */
	static AvDemuxer open(Source source) throws IOException {
		long handle;
		try {
			handle = native_open(source, source.length());
		} catch (UnsatisfiedLinkError e) {
			return null;
		}
		return handle != 0 ? new AvDemuxer(handle) : null;
	}

	int count() {
		return native_count(handle);
	}

	MediaFormat format(int index) {
		long[] info = native_info(handle, index);
		String mime = native_mime(handle, index);
		MediaFormat format = new MediaFormat();
		format.setString(MediaFormat.KEY_MIME, mime);
		format.setInteger(MediaFormat.KEY_TRACK_ID, (int)info[INFO_TRACK_ID]);
		if (info[INFO_DURATION] >= 0)
			format.setLong(MediaFormat.KEY_DURATION, info[INFO_DURATION]);
		String language = native_language(handle, index);
		format.setString(MediaFormat.KEY_LANGUAGE, language != null ? language : "und");
		if (info[INFO_BIT_RATE] > 0)
			format.setInteger(MediaFormat.KEY_BIT_RATE, (int)info[INFO_BIT_RATE]);
		for (int i = 0; i < 3; i++) {
			byte[] csd = native_csd(handle, index, i);
			if (csd != null)
				format.setByteBuffer("csd-" + i, ByteBuffer.wrap(csd));
		}
		if (mime.startsWith("video/")) {
			addVideo(format, info);
			byte[] hdr = native_hdr_static_info(handle, index);
			if (hdr != null)
				format.setByteBuffer(MediaFormat.KEY_HDR_STATIC_INFO, ByteBuffer.wrap(hdr));
		} else if (mime.startsWith("audio/")) {
			addAudio(format, info);
		}
		return format;
	}

	private static void addVideo(MediaFormat format, long[] info) {
		int width = (int)info[INFO_WIDTH];
		int height = (int)info[INFO_HEIGHT];
		format.setInteger(MediaFormat.KEY_WIDTH, width);
		format.setInteger(MediaFormat.KEY_HEIGHT, height);
		// As MPEG4Extractor: half of a YUV420 picture, for a file that does not give the largest sample.
		format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, Math.max(width * height * 3 / 4, 256 * 1024));
		if (info[INFO_FRAME_RATE] > 0)
			format.setInteger(MediaFormat.KEY_FRAME_RATE, (int)info[INFO_FRAME_RATE]);
		if (info[INFO_ROTATION] != 0)
			format.setInteger(MediaFormat.KEY_ROTATION, (int)info[INFO_ROTATION]);
		if (info[INFO_SAR_WIDTH] > 0 && info[INFO_SAR_HEIGHT] > 0 && info[INFO_SAR_WIDTH] != info[INFO_SAR_HEIGHT]) {
			format.setInteger(MediaFormat.KEY_PIXEL_ASPECT_RATIO_WIDTH, (int)info[INFO_SAR_WIDTH]);
			format.setInteger(MediaFormat.KEY_PIXEL_ASPECT_RATIO_HEIGHT, (int)info[INFO_SAR_HEIGHT]);
		}
		if (info[INFO_COLOR_RANGE] == AVCOL_RANGE_LIMITED)
			format.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED);
		else if (info[INFO_COLOR_RANGE] == AVCOL_RANGE_FULL)
			format.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_FULL);
		int standard = colorStandard((int)info[INFO_COLOR_PRIMARIES]);
		if (standard != 0)
			format.setInteger(MediaFormat.KEY_COLOR_STANDARD, standard);
		int transfer = colorTransfer((int)info[INFO_COLOR_TRANSFER]);
		if (transfer != 0)
			format.setInteger(MediaFormat.KEY_COLOR_TRANSFER, transfer);
	}

	// The numbers are the ones of ISO 23001-8, as in FFmpeg.
	private static int colorStandard(int primaries) {
		switch (primaries) {
			case 1:
				return MediaFormat.COLOR_STANDARD_BT709;
			case 5:
				return MediaFormat.COLOR_STANDARD_BT601_PAL;
			case 6:
			case 7:
				return MediaFormat.COLOR_STANDARD_BT601_NTSC;
			case 9:
				return MediaFormat.COLOR_STANDARD_BT2020;
			default:
				return 0;
		}
	}

	private static int colorTransfer(int transfer) {
		switch (transfer) {
			case 1:
			case 6:
			case 14:
			case 15:
				return MediaFormat.COLOR_TRANSFER_SDR_VIDEO;
			case 8:
				return MediaFormat.COLOR_TRANSFER_LINEAR;
			case 16:
				return MediaFormat.COLOR_TRANSFER_ST2084;
			case 18:
				return MediaFormat.COLOR_TRANSFER_HLG;
			default:
				return 0;
		}
	}

	private static void addAudio(MediaFormat format, long[] info) {
		format.setInteger(MediaFormat.KEY_SAMPLE_RATE, (int)info[INFO_SAMPLE_RATE]);
		format.setInteger(MediaFormat.KEY_CHANNEL_COUNT, (int)info[INFO_CHANNELS]);
		format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024);
		if (info[INFO_PCM_ENCODING] != 0)
			format.setInteger(MediaFormat.KEY_PCM_ENCODING, (int)info[INFO_PCM_ENCODING]);
		if (info[INFO_BIG_ENDIAN] != 0)
			format.setInteger("pcm-big-endian", 1);
		if (MediaFormat.MIMETYPE_AUDIO_AAC.equals(format.getString(MediaFormat.KEY_MIME)) && info[INFO_PROFILE] >= 0)
			format.setInteger(MediaFormat.KEY_AAC_PROFILE, (int)info[INFO_PROFILE] + 1);
	}

	void select(int index, boolean selected) {
		native_select(handle, index, selected);
	}

	void seek(long timeUs, int mode) {
		native_seek(handle, timeUs, mode);
	}

	boolean advance() {
		return native_advance(handle);
	}

	int track() {
		return native_sample(handle, sample);
	}

	long time() {
		return track() < 0 ? -1 : sample[0];
	}

	long size() {
		return track() < 0 ? -1 : sample[1];
	}

	boolean sync() {
		return track() >= 0 && sample[2] != 0;
	}

	int read(ByteBuffer buffer, int offset) {
		int size = (int)size();
		if (size < 0)
			return -1;
		if (offset < 0 || size > buffer.capacity() - offset)
			throw new IllegalArgumentException("a sample of " + size + " bytes does not fit in the buffer");
		if (buffer.isDirect()) {
			native_copy(handle, buffer, null, offset);
		} else {
			native_copy(handle, null, buffer.array(), buffer.arrayOffset() + offset);
		}
		buffer.limit(offset + size);
		buffer.position(offset);
		return size;
	}

	void close() {
		if (handle != 0)
			native_close(handle);
		handle = 0;
	}

	private static native long native_open(Source source, long length);
	private static native int native_count(long handle);
	private static native String native_mime(long handle, int index);
	private static native String native_language(long handle, int index);
	private static native byte[] native_csd(long handle, int index, int number);
	private static native byte[] native_hdr_static_info(long handle, int index);
	private static native long[] native_info(long handle, int index);
	private static native void native_select(long handle, int index, boolean selected);
	private static native void native_seek(long handle, long timeUs, int mode);
	private static native boolean native_advance(long handle);
	private static native int native_sample(long handle, long[] sample);
	private static native void native_copy(long handle, ByteBuffer direct, byte[] array, int offset);
	private static native void native_close(long handle);
}
