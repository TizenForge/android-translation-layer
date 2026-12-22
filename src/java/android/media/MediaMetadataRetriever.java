package android.media;

import java.io.RandomAccessFile;
import java.io.File;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.net.Uri;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MediaMetadataRetriever implements AutoCloseable {
	public static final int OPTION_PREVIOUS_SYNC = 0x00;
	public static final int OPTION_NEXT_SYNC = 0x01;
	public static final int OPTION_CLOSEST_SYNC = 0x02;
	public static final int OPTION_CLOSEST = 0x03;

	public static final int METADATA_KEY_CD_TRACK_NUMBER = 0;
	public static final int METADATA_KEY_ALBUM = 1;
	public static final int METADATA_KEY_ARTIST = 2;
	public static final int METADATA_KEY_AUTHOR = 3;
	public static final int METADATA_KEY_COMPOSER = 4;
	public static final int METADATA_KEY_DATE = 5;
	public static final int METADATA_KEY_GENRE = 6;
	public static final int METADATA_KEY_TITLE = 7;
	public static final int METADATA_KEY_YEAR = 8;
	public static final int METADATA_KEY_DURATION = 9;
	public static final int METADATA_KEY_NUM_TRACKS = 10;
	public static final int METADATA_KEY_WRITER = 11;
	public static final int METADATA_KEY_MIMETYPE = 12;
	public static final int METADATA_KEY_ALBUMARTIST = 13;
	public static final int METADATA_KEY_DISC_NUMBER = 14;
	public static final int METADATA_KEY_COMPILATION = 15;
	public static final int METADATA_KEY_HAS_AUDIO = 16;
	public static final int METADATA_KEY_HAS_VIDEO = 17;
	public static final int METADATA_KEY_VIDEO_WIDTH = 18;
	public static final int METADATA_KEY_VIDEO_HEIGHT = 19;
	public static final int METADATA_KEY_BITRATE = 20;
	public static final int METADATA_KEY_TIMED_TEXT_LANGUAGES = 21;
	public static final int METADATA_KEY_IS_DRM = 22;
	public static final int METADATA_KEY_LOCATION = 23;
	public static final int METADATA_KEY_VIDEO_ROTATION = 24;
	public static final int METADATA_KEY_CAPTURE_FRAMERATE = 25;
	public static final int METADATA_KEY_HAS_IMAGE = 26;
	public static final int METADATA_KEY_IMAGE_COUNT = 27;
	public static final int METADATA_KEY_IMAGE_PRIMARY = 28;
	public static final int METADATA_KEY_IMAGE_WIDTH = 29;
	public static final int METADATA_KEY_IMAGE_HEIGHT = 30;
	public static final int METADATA_KEY_IMAGE_ROTATION = 31;
	public static final int METADATA_KEY_VIDEO_FRAME_COUNT = 32;
	public static final int METADATA_KEY_EXIF_OFFSET = 33;
	public static final int METADATA_KEY_EXIF_LENGTH = 34;
	public static final int METADATA_KEY_COLOR_STANDARD = 35;
	public static final int METADATA_KEY_COLOR_TRANSFER = 36;
	public static final int METADATA_KEY_COLOR_RANGE = 37;
	public static final int METADATA_KEY_SAMPLERATE = 38;
	public static final int METADATA_KEY_BITS_PER_SAMPLE = 39;
	public static final int METADATA_KEY_VIDEO_CODEC_MIME_TYPE = 40;
	public static final int METADATA_KEY_XMP_OFFSET = 41;
	public static final int METADATA_KEY_XMP_LENGTH = 42;

	private static final int INFO_DURATION = 0;
	private static final int INFO_WIDTH = 1;
	private static final int INFO_HEIGHT = 2;
	private static final int INFO_ROTATION = 3;
	private static final int INFO_HAS_VIDEO = 4;
	private static final int INFO_HAS_AUDIO = 5;
	private static final int INFO_FRAME_COUNT = 6;

	private long nativeHandle;
	private long[] info;
	private MediaExtractor extractor;
	private boolean released;

	public static final class BitmapParams {
		private Bitmap.Config inPreferredConfig = Bitmap.Config.ARGB_8888;
		private Bitmap.Config outActualConfig = Bitmap.Config.ARGB_8888;

		public BitmapParams() {}

		public void setPreferredConfig(Bitmap.Config config) {
			if (config == null) {
				throw new IllegalArgumentException("preferred config can't be null");
			}
			inPreferredConfig = config;
		}

		public Bitmap.Config getPreferredConfig() {
			return inPreferredConfig;
		}

		public Bitmap.Config getActualConfig() {
			return outActualConfig;
		}
	}

	public MediaMetadataRetriever() {}

	private static native long native_open(String uri, int fd, long offset, long length);
	private static native long[] native_info(long handle);
	private static native int[] native_frame(long handle, long timeUs, int option, int index, int[] size);
	private static native byte[] native_picture(long handle);
	private static native void native_close(long handle);

	private void checkRetriever() {
		if (released)
			throw new IllegalStateException("No retriever available");
	}

	private void closeSource() {
		if (nativeHandle != 0)
			native_close(nativeHandle);
		nativeHandle = 0;
		info = null;
		if (extractor != null)
			extractor.release();
		extractor = null;
	}

	private boolean openExtractor(String uri, Map<String, String> headers, FileDescriptor fd, long offset, long length) {
		extractor = new MediaExtractor();
		try {
			if (uri != null)
				extractor.setDataSource(uri, headers);
			else
				extractor.setDataSource(fd, offset, length);
			return true;
		} catch (Exception e) {
			extractor = null;
			return false;
		}
	}

	public void setDataSource(String path) throws IllegalArgumentException {
		if (path == null) {
			throw new IllegalArgumentException("null path");
		}
		final Uri uri = Uri.parse(path);
		final String scheme = uri.getScheme();
		if ("file".equals(scheme)) {
			path = uri.getPath();
		} else if (scheme != null) {
			setDataSource(path, new HashMap<String, String>());
			return;
		}
		try (FileInputStream is = new FileInputStream(path)) {
			FileDescriptor fd = is.getFD();
			setDataSource(fd, 0, 0x7ffffffffffffffL);
		} catch (FileNotFoundException fileEx) {
			throw new IllegalArgumentException(path + " does not exist");
		} catch (IOException ioEx) {
			throw new IllegalArgumentException("couldn't open " + path);
		}
	}

	public void setDataSource(String uri, Map<String, String> headers) throws IllegalArgumentException {
		checkRetriever();
		closeSource();
		nativeHandle = native_open(uri, -1, 0, 0);
		if (nativeHandle == 0 && !openExtractor(uri, headers, null, 0, 0))
			throw new IllegalArgumentException("setDataSource failed: status = 0x80000000");
	}

	public void setDataSource(FileDescriptor fd, long offset, long length) throws IllegalArgumentException {
		checkRetriever();
		if (fd == null || offset < 0 || length < 0 || !fd.valid()) {
			throw new IllegalArgumentException();
		}
		closeSource();
		nativeHandle = native_open(null, fd.getInt$(), offset, length);
		if (nativeHandle == 0 && !openExtractor(null, null, fd, offset, length))
			throw new RuntimeException("setDataSource failed: status = 0x80000000");
	}

	public void setDataSource(FileDescriptor fd) throws IllegalArgumentException {
		setDataSource(fd, 0, 0x7ffffffffffffffL);
	}

	public void setDataSource(Context context, Uri uri) throws IllegalArgumentException, SecurityException {
		if (uri == null) {
			throw new IllegalArgumentException("null uri");
		}
		String scheme = uri.getScheme();
		if (scheme == null || scheme.equals("file")) {
			setDataSource(uri.getPath());
			return;
		}
		AssetFileDescriptor fd = null;
		try {
			try {
				fd = context.getContentResolver().openAssetFileDescriptor(uri, "r");
			} catch (FileNotFoundException e) {
				throw new IllegalArgumentException("could not access " + uri);
			}
			if (fd == null) {
				throw new IllegalArgumentException("got null FileDescriptor for " + uri);
			}
			FileDescriptor descriptor = fd.getFileDescriptor();
			if (!descriptor.valid()) {
				throw new IllegalArgumentException("got invalid FileDescriptor for " + uri);
			}
			if (fd.getDeclaredLength() < 0) {
				setDataSource(descriptor);
			} else {
				setDataSource(descriptor, fd.getStartOffset(), fd.getDeclaredLength());
			}
			return;
		} catch (SecurityException ex) {
		} finally {
			try {
				if (fd != null) {
					fd.close();
				}
			} catch (IOException ioEx) {
			}
		}
		setDataSource(uri.toString());
	}

	public void setDataSource(MediaDataSource dataSource) throws IllegalArgumentException {
		try {
			File copy = File.createTempFile("media", null);
			try (RandomAccessFile file = new RandomAccessFile(copy, "rw")) {
				byte[] buffer = new byte[65536];
				int count;
				while ((count = dataSource.readAt(file.length(), buffer, 0, buffer.length)) > 0)
					file.write(buffer, 0, count);
				setDataSource(file.getFD());
			} finally {
				copy.delete();
			}
		} catch (IOException e) {
			throw new IllegalArgumentException(e);
		}
	}

	private long[] info() {
		if (info == null)
			info = native_info(nativeHandle);
		return info;
	}

	private MediaFormat track(String prefix) {
		for (int i = 0; i < extractor.getTrackCount(); i++) {
			MediaFormat format = extractor.getTrackFormat(i);
			String mime = format.getString(MediaFormat.KEY_MIME);
			if (mime != null && mime.startsWith(prefix))
				return format;
		}
		return null;
	}

	private String extractorMetadata(int keyCode) {
		MediaFormat video = track("video/");
		MediaFormat audio = track("audio/");
		switch (keyCode) {
			case METADATA_KEY_DURATION:
				long duration = 0;
				if (video != null)
					duration = Math.max(duration, video.getLong(MediaFormat.KEY_DURATION, 0));
				if (audio != null)
					duration = Math.max(duration, audio.getLong(MediaFormat.KEY_DURATION, 0));
				return String.valueOf((duration + 500) / 1000);
			case METADATA_KEY_HAS_VIDEO:
				return video != null ? "yes" : null;
			case METADATA_KEY_HAS_AUDIO:
				return audio != null ? "yes" : null;
			case METADATA_KEY_VIDEO_WIDTH:
				return video != null ? String.valueOf(video.getInteger(MediaFormat.KEY_WIDTH, 0)) : null;
			case METADATA_KEY_VIDEO_HEIGHT:
				return video != null ? String.valueOf(video.getInteger(MediaFormat.KEY_HEIGHT, 0)) : null;
			case METADATA_KEY_MIMETYPE:
				return video != null || extractor.atlHasVideoTrack ? "video/mp4" : "audio/mp4";
			default:
				return null;
		}
	}

	public String extractMetadata(int keyCode) {
		checkRetriever();
		if (extractor != null)
			return extractorMetadata(keyCode);
		if (nativeHandle == 0)
			return null;
		long[] v = info();
		if (v == null)
			return null;
		boolean video = v[INFO_HAS_VIDEO] != 0;
		boolean audio = v[INFO_HAS_AUDIO] != 0;
		switch (keyCode) {
			case METADATA_KEY_DURATION:
				return v[INFO_DURATION] >= 0 ? String.valueOf(v[INFO_DURATION]) : null;
			case METADATA_KEY_HAS_VIDEO:
				return video ? "yes" : null;
			case METADATA_KEY_HAS_AUDIO:
				return audio ? "yes" : null;
			case METADATA_KEY_VIDEO_WIDTH:
				return video ? String.valueOf(v[INFO_WIDTH]) : null;
			case METADATA_KEY_VIDEO_HEIGHT:
				return video ? String.valueOf(v[INFO_HEIGHT]) : null;
			case METADATA_KEY_VIDEO_ROTATION:
				return video ? String.valueOf(v[INFO_ROTATION]) : null;
			case METADATA_KEY_VIDEO_FRAME_COUNT:
				return video && v[INFO_FRAME_COUNT] > 0 ? String.valueOf(v[INFO_FRAME_COUNT]) : null;
			case METADATA_KEY_MIMETYPE:
				return video ? "video/mp4" : audio ? "audio/mp4" : null;
			default:
				return null;
		}
	}

	public Bitmap getFrameAtTime(long timeUs, int option) {
		if (option < OPTION_PREVIOUS_SYNC || option > OPTION_CLOSEST) {
			throw new IllegalArgumentException("Unsupported option: " + option);
		}
		return _getFrameAtTime(timeUs, option, -1, -1, null);
	}

	public Bitmap getFrameAtTime(long timeUs, int option, BitmapParams params) {
		if (option < OPTION_PREVIOUS_SYNC || option > OPTION_CLOSEST) {
			throw new IllegalArgumentException("Unsupported option: " + option);
		}
		return _getFrameAtTime(timeUs, option, -1, -1, params);
	}

	public Bitmap getScaledFrameAtTime(long timeUs, int option, int dstWidth, int dstHeight) {
		validate(option, dstWidth, dstHeight);
		return _getFrameAtTime(timeUs, option, dstWidth, dstHeight, null);
	}

	public Bitmap getScaledFrameAtTime(long timeUs, int option, int dstWidth, int dstHeight, BitmapParams params) {
		validate(option, dstWidth, dstHeight);
		return _getFrameAtTime(timeUs, option, dstWidth, dstHeight, params);
	}

	private void validate(int option, int dstWidth, int dstHeight) {
		if (option < OPTION_PREVIOUS_SYNC || option > OPTION_CLOSEST) {
			throw new IllegalArgumentException("Unsupported option: " + option);
		}
		if (dstWidth <= 0) {
			throw new IllegalArgumentException("Invalid width: " + dstWidth);
		}
		if (dstHeight <= 0) {
			throw new IllegalArgumentException("Invalid height: " + dstHeight);
		}
	}

	public Bitmap getFrameAtTime(long timeUs) {
		return getFrameAtTime(timeUs, OPTION_CLOSEST_SYNC);
	}

	public Bitmap getFrameAtTime() {
		return _getFrameAtTime(-1, OPTION_CLOSEST_SYNC, -1, -1, null);
	}

	private static Bitmap.Config colorFormat(BitmapParams params, Bitmap.Config preferred) {
		if (params == null)
			return preferred;
		return params.inPreferredConfig == Bitmap.Config.RGB_565 ? Bitmap.Config.RGB_565 : Bitmap.Config.ARGB_8888;
	}

	private Bitmap frame(long timeUs, int option, int index, int dstWidth, int dstHeight, Bitmap.Config config) {
		if (nativeHandle == 0)
			return null;
		int[] size = new int[2];
		int[] pixels = native_frame(nativeHandle, timeUs, option, index, size);
		if (pixels == null)
			return null;
		int width = size[0];
		int height = size[1];
		Bitmap bitmap = Bitmap.createBitmap(width, height, config);
		bitmap.setPixels(pixels, 0, width, 0, 0, width, height);
		if (dstWidth <= 0 || dstHeight <= 0) {
			dstWidth = width;
			dstHeight = height;
		} else {
			float factor = Math.min((float)dstWidth / (float)width, (float)dstHeight / (float)height);
			dstWidth = Math.round(width * factor);
			dstHeight = Math.round(height * factor);
		}
		if (dstWidth != width || dstHeight != height)
			return Bitmap.createScaledBitmap(bitmap, dstWidth, dstHeight, true);
		return bitmap;
	}

	private Bitmap _getFrameAtTime(long timeUs, int option, int width, int height, BitmapParams params) {
		checkRetriever();
		Bitmap.Config config = colorFormat(params, Bitmap.Config.RGB_565);
		Bitmap bitmap = frame(timeUs, option, -1, width, height, config);
		if (bitmap != null && params != null)
			params.outActualConfig = config;
		return bitmap;
	}

	public Bitmap getFrameAtIndex(int frameIndex, BitmapParams params) {
		List<Bitmap> bitmaps = getFramesAtIndex(frameIndex, 1, params);
		return bitmaps.get(0);
	}

	public Bitmap getFrameAtIndex(int frameIndex) {
		List<Bitmap> bitmaps = getFramesAtIndex(frameIndex, 1);
		return bitmaps.get(0);
	}

	public List<Bitmap> getFramesAtIndex(int frameIndex, int numFrames, BitmapParams params) {
		return getFramesAtIndexInternal(frameIndex, numFrames, params);
	}

	public List<Bitmap> getFramesAtIndex(int frameIndex, int numFrames) {
		return getFramesAtIndexInternal(frameIndex, numFrames, null);
	}

	private List<Bitmap> getFramesAtIndexInternal(int frameIndex, int numFrames, BitmapParams params) {
		if (!"yes".equals(extractMetadata(METADATA_KEY_HAS_VIDEO))) {
			throw new IllegalStateException("Does not contain video or image sequences");
		}
		int frameCount = Integer.parseInt(extractMetadata(METADATA_KEY_VIDEO_FRAME_COUNT));
		if (frameIndex < 0 || numFrames < 1 || frameIndex >= frameCount || frameIndex > frameCount - numFrames) {
			throw new IllegalArgumentException("Invalid frameIndex or numFrames: " + frameIndex + ", " + numFrames);
		}
		Bitmap.Config config = colorFormat(params, Bitmap.Config.ARGB_8888);
		if (params != null)
			params.outActualConfig = config;
		List<Bitmap> bitmaps = new ArrayList<Bitmap>();
		for (int i = 0; i < numFrames; i++) {
			Bitmap bitmap = frame(-1, OPTION_CLOSEST, frameIndex + i, -1, -1, config);
			if (bitmap == null)
				break;
			bitmaps.add(bitmap);
		}
		if (bitmaps.isEmpty())
			throw new IllegalStateException("No frames from retriever");
		return bitmaps;
	}

	public Bitmap getImageAtIndex(int imageIndex, BitmapParams params) {
		return getImage();
	}

	public Bitmap getImageAtIndex(int imageIndex) {
		return getImage();
	}

	public Bitmap getPrimaryImage(BitmapParams params) {
		return getImage();
	}

	public Bitmap getPrimaryImage() {
		return getImage();
	}

	// The retriever reads no HEIF files.
	private Bitmap getImage() {
		checkRetriever();
		throw new IllegalStateException("Does not contain still images");
	}

	public Bitmap getThumbnailImageAtIndex(int imageIndex, BitmapParams params, int targetSize, int maxPixels) {
		return null;
	}

	public byte[] getEmbeddedPicture() {
		checkRetriever();
		return nativeHandle != 0 ? native_picture(nativeHandle) : null;
	}

	@Override
	public void close() throws IOException {
		release();
	}

	public void release() throws IOException {
		closeSource();
		released = true;
	}

	@Override
	protected void finalize() throws Throwable {
		try {
			closeSource();
		} finally {
			super.finalize();
		}
	}
}
