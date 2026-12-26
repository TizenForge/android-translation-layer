package android.media;

import android.media.MediaCodec.BufferInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.PersistableBundle;
import android.view.Surface;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;

public class MediaCodec {
	public static final int BUFFER_FLAG_SYNC_FRAME = 1;
	public static final int BUFFER_FLAG_CODEC_CONFIG = 2;
	public static final int BUFFER_FLAG_KEY_FRAME = 1;
	public static final int BUFFER_FLAG_PARTIAL_FRAME = 8;
	public static final int BUFFER_FLAG_MUXER_DATA = 16;
	public static final int CONFIGURE_FLAG_ENCODE = 1;
	public static final int CONFIGURE_FLAG_USE_BLOCK_MODEL = 2;
	public static final String PARAMETER_KEY_VIDEO_BITRATE = "video-bitrate";
	public static final String PARAMETER_KEY_SUSPEND = "drop-input-frames";
	public static final String PARAMETER_KEY_SUSPEND_TIME = "drop-start-time-us";
	public static final String PARAMETER_KEY_OFFSET_TIME = "time-offset-us";
	public static final String PARAMETER_KEY_REQUEST_SYNC_FRAME = "request-sync";
	public static final String PARAMETER_KEY_HDR10_PLUS_INFO = MediaFormat.KEY_HDR10_PLUS_INFO;
	public static final String PARAMETER_KEY_LOW_LATENCY = MediaFormat.KEY_LOW_LATENCY;
	public static final String PARAMETER_KEY_TUNNEL_PEEK = "tunnel-peek";
	public static final int CRYPTO_MODE_UNENCRYPTED = 0;
	public static final int CRYPTO_MODE_AES_CTR = 1;
	public static final int CRYPTO_MODE_AES_CBC = 2;
	public static final int INFO_TRY_AGAIN_LATER = -1;
	public static final int INFO_OUTPUT_FORMAT_CHANGED = -2;
	public static final int INFO_OUTPUT_BUFFERS_CHANGED = -3;
	public static final int VIDEO_SCALING_MODE_SCALE_TO_FIT = 1;
	public static final int VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING = 2;

	public static final int BUFFER_FLAG_END_OF_STREAM = 0x4;
	public static final int BUFFER_FLAG_DECODE_ONLY = 0x20;

	// The backend reports 16-bit stereo PCM for a full packet: at most 6144 samples (E-AC-3), Opus has 5760.
	private static final int MAX_OUTPUT_BYTES = 6144 * 2 * 2;

	private String codecName;
	private ByteBuffer[] inputBuffers;
	private ByteBuffer[] outputBuffers;
	private long[] inputBufferTimestamps;
	// The data of queueSecureInputBuffer for the packet in an input buffer.
	private CryptoInfo[] inputCrypto;
	private MediaCrypto crypto;
	private long native_codec;
	private boolean outputFormatSent = false;
	private MediaFormat mediaFormat;
	private String outputMime;
	// The results of native_dequeueOutputBuffer. It sets outputWidth and outputHeight for a new size.
	private static final int NO_OUTPUT = 1;
	private static final int OUTPUT_WITH_NEW_SIZE = 2;
	private int outputWidth;
	private int outputHeight;
	private int outputSampleRate;
	private int outputChannels;
	private int pendingOutput = -1;
	private final BufferInfo pendingInfo = new BufferInfo();

	private Queue<Integer> freeOutputBuffers;
	private Queue<Integer> queuedInputBuffers;
	private Queue<Integer> freeInputBuffers;
	private boolean endQueued;
	// The HDR10+ data of the next input buffer.
	private ByteBuffer hdr10Plus;

	private static final int EVENT_CALLBACK = 1;
	private static final int EVENT_SET_CALLBACK = 2;

	private static final int CB_INPUT_AVAILABLE = 1;
	private static final int CB_OUTPUT_AVAILABLE = 2;
	private static final int CB_ERROR = 3;
	private static final int CB_OUTPUT_FORMAT_CHANGE = 4;

	// The states of the native AOSP codec that the asynchronous mode needs.
	private static final int UNINITIALIZED = 0;
	private static final int INITIALIZED = 1;
	private static final int CONFIGURED = 2;
	private static final int STARTED = 3;
	private static final int FLUSHED = 4;

	private static final int EACCES = 13;

	private EventHandler mEventHandler;
	private EventHandler mCallbackHandler;
	private Callback mCallback;
	private final Object mListenerLock = new Object();
	private final Object mBufferLock = new Object();
	private int state = INITIALIZED;
	private boolean async;
	private boolean errorPosted;
	private CodecLooper codecLooper;
	private boolean[] inputOwned;
	private boolean[] outputOwned;
	private boolean mHasSurface = false;
	private OnFrameRenderedListener renderedListener;
	private Handler renderedHandler;
	private long[] outputTimestamps;

	private class EventHandler extends Handler {
		private MediaCodec mCodec;

		public EventHandler(MediaCodec codec, Looper looper) {
			super(looper);
			mCodec = codec;
		}

		@Override
		public void handleMessage(Message msg) {
			switch (msg.what) {
				case EVENT_CALLBACK: {
					handleCallback(msg);
					break;
				}
				case EVENT_SET_CALLBACK: {
					mCallback = (MediaCodec.Callback)msg.obj;
					break;
				}
				default: {
					break;
				}
			}
		}

		@SuppressWarnings("unchecked")
		private void handleCallback(Message msg) {
			if (mCallback == null) {
				return;
			}

			switch (msg.arg1) {
				case CB_INPUT_AVAILABLE: {
					mCallback.onInputBufferAvailable(mCodec, msg.arg2);
					break;
				}

				case CB_OUTPUT_AVAILABLE: {
					mCallback.onOutputBufferAvailable(mCodec, msg.arg2, (MediaCodec.BufferInfo)msg.obj);
					break;
				}

				case CB_ERROR: {
					mCallback.onError(mCodec, (MediaCodec.CodecException)msg.obj);
					break;
				}

				case CB_OUTPUT_FORMAT_CHANGE: {
					mCallback.onOutputFormatChanged(mCodec, new MediaFormat((Map<String, Object>)msg.obj));
					break;
				}

				default: {
					break;
				}
			}
		}
	}

	// Stands in for the looper of the native AOSP codec: it feeds the backend and posts the buffer events of the asynchronous mode.
	private class CodecLooper extends Thread {
		CodecLooper() {
			super("CodecLooper");
		}

		@Override
		public void run() {
			synchronized (mBufferLock) {
				while (codecLooper == this) {
					if (pumpLocked())
						continue;
					try {
						// The backend has no event for free player space, so the looper polls like dequeueInputBuffer.
						mBufferLock.wait(5);
					} catch (InterruptedException e) {
						return;
					}
				}
			}
		}
	}

	// A codec joins the player of the codec `join`, a new player if `own`, or else the player that ExoPlayer codecs share.
	private MediaCodec(String codecName, long join, boolean own) throws IOException {
		Looper looper;
		if ((looper = Looper.myLooper()) != null) {
			mEventHandler = new EventHandler(this, looper);
		} else if ((looper = Looper.getMainLooper()) != null) {
			mEventHandler = new EventHandler(this, looper);
		} else {
			mEventHandler = null;
		}
		mCallbackHandler = mEventHandler;

		// The normal decoder also takes the protected packets.
		boolean secure = codecName.equals("h264.secure") || codecName.equals("hevc.secure");
		this.codecName = secure ? MediaCodecInfo.withoutSecure(codecName) : codecName;
		native_codec = native_constructor(this.codecName, join, own);
		if (native_codec == 0) {
			throw new IOException("Unable to create MediaCodec: " + codecName);
		}
	}

	public static MediaCodec createByCodecName(String codecName) throws IOException {
		return new MediaCodec(codecName, 0, false);
	}

	public static MediaCodec createDecoderByType(String type) throws IOException {
		return new MediaCodec(decoderName(type), 0, false);
	}

	static MediaCodec atlCreateDecoderByType(String type, MediaCodec group) throws IOException {
		if (group != null && group.native_codec == 0)
			throw new IllegalStateException("the group codec is released");
		return new MediaCodec(decoderName(type), group != null ? group.native_codec : 0, group == null);
	}

	private static String decoderName(String type) throws IOException {
		switch (type) {
			case MediaFormat.MIMETYPE_VIDEO_AVC:
				return "h264";
			case MediaFormat.MIMETYPE_AUDIO_AAC:
				return "aac";
			case "video/hevc":
				return "hevc";
			case "audio/ac3":
				return "ac3";
			case "audio/eac3":
			case "audio/eac3-joc":
				return "eac3";
			case "video/x-vnd.on2.vp8":
				return "vp8";
			case "video/x-vnd.on2.vp9":
				return "vp9";
			case "video/av01":
				return "av1";
			case "audio/opus":
				return "opus";
			case "audio/mpeg":
				return "mp3";
			default:
				String software = MediaCodecList.softwareName(type);
				if (software != null)
					return software;
				throw new IOException("no decoder for " + type);
		}
	}

	private static final int ERROR_BAD_FORMAT = 0x80001001;

	private static int requiredInt(Map<String, Object> format, String key) {
		Object value = format.get(key);
		if (value instanceof Integer)
			return (Integer)value;
		throw new CodecException(ERROR_BAD_FORMAT, 0, "Error 0x" + Integer.toHexString(ERROR_BAD_FORMAT));
	}

	// Android 12 ignores an optional value that has the wrong type.
	private static int optionalInt(Map<String, Object> format, String key) {
		Object value = format.get(key);
		return value instanceof Integer ? (Integer)value : 0;
	}

	private static float frameRate(Map<String, Object> format) {
		Object value = format.get(MediaFormat.KEY_FRAME_RATE);
		return value instanceof Number ? ((Number)value).floatValue() : 0;
	}

	public void configure(MediaFormat format, Surface surface, MediaCrypto crypto, int flags) {
		synchronized (mBufferLock) {
			checkNotReleased();
			configureLocked(format, surface, crypto, flags);
		}
	}

	private void configureLocked(MediaFormat format, Surface surface, MediaCrypto crypto, int flags) {
		System.out.println("MediaCodec.configure(" + format + ", " + surface + ", " + crypto + ", " + flags + "): codecName=" + codecName);
		Map<String, Object> values = format.getMap();
		boolean audio = "aac".equals(codecName) || "ac3".equals(codecName) || "eac3".equals(codecName) || "mp3".equals(codecName) || "opus".equals(codecName) || MediaCodecList.isSoftware(codecName);
		int widthOrRate = requiredInt(values, audio ? MediaFormat.KEY_SAMPLE_RATE : MediaFormat.KEY_WIDTH);
		int heightOrChannels = requiredInt(values, audio ? MediaFormat.KEY_CHANNEL_COUNT : MediaFormat.KEY_HEIGHT);
		this.mediaFormat = format;
		this.crypto = crypto;
		mHasSurface = surface != null;
		pendingOutput = -1;
		outputFormatSent = false;
		endQueued = false;

		int maxInputSize = optionalInt(values, MediaFormat.KEY_MAX_INPUT_SIZE);
		if (maxInputSize <= 0)
			maxInputSize = 262144;
		// Android decoders allocate more than max-input-size, and ExoPlayer writes larger VP9 and AV1 key frames.
		if (format.containsKey(MediaFormat.KEY_MIME) && format.getString(MediaFormat.KEY_MIME).startsWith("video/"))
			maxInputSize = Math.max(maxInputSize, 4 * 1024 * 1024);
		inputBuffers = new ByteBuffer[1];
		inputBufferTimestamps = new long[inputBuffers.length];
		inputCrypto = new CryptoInfo[inputBuffers.length];
		freeInputBuffers = new ArrayDeque<>(inputBuffers.length);
		queuedInputBuffers = new ArrayDeque<>(inputBuffers.length);
		for (int i = 0; i < inputBuffers.length; i++) {
			inputBuffers[i] = ByteBuffer.allocateDirect(maxInputSize).order(ByteOrder.LITTLE_ENDIAN);
			freeInputBuffers.add(i);
		}
		// A block of FLAC has up to 65535 frames.
		int maxOutputSize = MediaCodecList.isSoftware(codecName) ? 65535 * 2 * 2 : MAX_OUTPUT_BYTES;
		outputBuffers = new ByteBuffer[4];
		outputTimestamps = new long[outputBuffers.length];
		freeOutputBuffers = new ArrayDeque<>(outputBuffers.length);
		for (int i = 0; i < outputBuffers.length; i++) {
			outputBuffers[i] = ByteBuffer.allocateDirect(maxOutputSize).order(ByteOrder.LITTLE_ENDIAN);
			freeOutputBuffers.add(i);
		}

		if (crypto != null)
			native_set_secure(native_codec);
		if (audio) {
			ByteBuffer config = format.getByteBuffer("csd-0");
			if (config != null && MediaCodecList.isSoftware(codecName)) {
				byte[] extradata = SoftAudioPlayer.extradata(format);
				config = extradata != null ? ByteBuffer.wrap(extradata) : null;
			}
			native_configure_audio(native_codec, config, widthOrRate, heightOrChannels);
			outputMime = "audio/raw";
			outputSampleRate = widthOrRate;
			outputChannels = Math.min(heightOrChannels, 2);
		} else if ("h264".equals(codecName) || "hevc".equals(codecName) || "vp8".equals(codecName) || "vp9".equals(codecName) || "av1".equals(codecName)) {
			native_set_video_format(native_codec, widthOrRate, heightOrChannels, frameRate(values));
			native_set_video_color(native_codec, optionalInt(values, MediaFormat.KEY_COLOR_STANDARD), optionalInt(values, MediaFormat.KEY_COLOR_TRANSFER),
			                       optionalInt(values, MediaFormat.KEY_COLOR_RANGE), format.getByteBuffer(MediaFormat.KEY_HDR_STATIC_INFO));
			hdr10Plus = format.getByteBuffer(MediaFormat.KEY_HDR10_PLUS_INFO);
			native_configure_video(native_codec, format.getByteBuffer("csd-0"), format.getByteBuffer("csd-1"));
			if (surface != null)
				native_setSurface(native_codec, surface);
			outputMime = MediaFormat.MIMETYPE_VIDEO_RAW;
			outputWidth = widthOrRate;
			outputHeight = heightOrChannels;
		} else {
			System.out.println("configure: format " + format + " not implemented");
			Thread.dumpStack();
			System.exit(1);
		}
		inputOwned = new boolean[inputBuffers.length];
		outputOwned = new boolean[outputBuffers.length];
		state = CONFIGURED;
	}

	public void start() {
		System.out.println("MediaCodec.start(): codecName=" + codecName);
		synchronized (mBufferLock) {
			checkNotReleased();
			state = STARTED;
			mBufferLock.notifyAll();
			if (async && codecLooper == null) {
				codecLooper = new CodecLooper();
				codecLooper.start();
			}
		}
	}

	public ByteBuffer[] getInputBuffers() {
		synchronized (mBufferLock) {
			if (async)
				throw new IllegalStateException();
		}
		return inputBuffers;
	}

	public ByteBuffer getInputBuffer(int index) {
		return (ByteBuffer)inputBuffers[index].clear();
	}

	public ByteBuffer[] getOutputBuffers() {
		synchronized (mBufferLock) {
			if (async)
				throw new IllegalStateException();
		}
		return outputBuffers;
	}

	public ByteBuffer getOutputBuffer(int index) {
		return outputBuffers[index];
	}

	public int dequeueOutputBuffer(BufferInfo info, long timeoutUs) {
		long deadline = System.nanoTime() + timeoutUs * 1000;
		synchronized (mBufferLock) {
			if (async)
				throw new IllegalStateException();
			while (true) {
				int index = dequeueOutputLocked(info);
				if (index != INFO_TRY_AGAIN_LATER || timeoutUs == 0)
					return index;
				if (!waitLocked(timeoutUs, deadline))
					return INFO_TRY_AGAIN_LATER;
				tryProcessInputBuffer();
			}
		}
	}

	private void checkErrorLocked() {
		checkNotReleased();
		int error = native_error(native_codec);
		if (error != 0)
			throw new CodecException(error, 0, "Error 0x" + Integer.toHexString(error));
	}

	private int dequeueOutputLocked(BufferInfo info) {
		checkErrorLocked();
		if (pendingOutput >= 0) {
			int index = pendingOutput;
			pendingOutput = -1;
			info.set(pendingInfo.offset, pendingInfo.size, pendingInfo.presentationTimeUs, pendingInfo.flags);
			return index;
		}
		// An app that ended the stream does not ask for input buffers again, so the end goes to the player here.
		if (endQueued)
			tryProcessInputBuffer();
		Integer index = freeOutputBuffers.poll();
		if (index == null)
			return INFO_TRY_AGAIN_LATER;
		outputBuffers[index].clear();
		int result = native_dequeueOutputBuffer(native_codec, info);
		if (result == NO_OUTPUT) {
			freeOutputBuffers.add(index);
			return INFO_TRY_AGAIN_LATER;
		}
		if (result == OUTPUT_WITH_NEW_SIZE)
			outputFormatSent = false;
		outputTimestamps[index] = info.presentationTimeUs;
		outputBuffers[index].limit(Math.min(info.offset + info.size, outputBuffers[index].capacity())).position(info.offset);
		if (!outputFormatSent) {
			outputFormatSent = true;
			pendingOutput = index;
			pendingInfo.set(info.offset, info.size, info.presentationTimeUs, info.flags);
			return INFO_OUTPUT_FORMAT_CHANGED;
		}
		return index;
	}

	// The backend has no event for a new buffer, so a caller that waits looks again after at most 5 ms.
	private boolean waitLocked(long timeoutUs, long deadline) {
		long left = deadline - System.nanoTime();
		if (timeoutUs >= 0 && left <= 0)
			return false;
		try {
			mBufferLock.wait(timeoutUs < 0 ? 5 : Math.max(Math.min(left / 1000000, 5), 1));
			return true;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

	public void releaseOutputBuffer(int index, boolean render) {
		releaseOutputBufferInternal(index, render, 0);
	}

	// AOSP calls the parameter `presentationTimeUs`, but actually it is nanoseconds
	public void releaseOutputBuffer(int index, long releaseTimeNs) {
		releaseOutputBufferInternal(index, true, releaseTimeNs);
	}

	private void releaseOutputBufferInternal(int index, boolean render, long releaseTimeNs) {
		synchronized (mBufferLock) {
			checkNotReleased();
			if (async) {
				if (index < 0 || index >= outputOwned.length || !outputOwned[index])
					throw new CodecException(-EACCES, 0, "Error 0x" + Integer.toHexString(-EACCES));
				outputOwned[index] = false;
			}
			native_releaseOutputBuffer(native_codec, render, outputTimestamps[index], releaseTimeNs);
			if (render && renderedListener != null && mHasSurface)
				postRendered(index, releaseTimeNs);
			freeOutputBuffers.add(index);
			mBufferLock.notifyAll();
		}
	}

	public void reset() {
		synchronized (mBufferLock) {
			checkNotReleased();
			stop();
			release();
			native_codec = native_constructor(codecName, 0, false);
			if (native_codec == 0)
				throw new IllegalStateException("no new decoder " + codecName);
			state = INITIALIZED;
		}
	}

	public MediaFormat getOutputFormat() {
		MediaFormat format = new MediaFormat();
		format.setString(MediaFormat.KEY_MIME, outputMime);
		if (MediaFormat.MIMETYPE_VIDEO_RAW.equals(outputMime)) {
			format.setInteger(MediaFormat.KEY_WIDTH, outputWidth);
			format.setInteger(MediaFormat.KEY_HEIGHT, outputHeight);
			// The app never gets the pixels, as for a decoder that outputs to a surface.
			format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
		} else {
			format.setInteger(MediaFormat.KEY_SAMPLE_RATE, outputSampleRate);
			format.setInteger(MediaFormat.KEY_CHANNEL_COUNT, outputChannels);
			format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
		}
		return format;
	}

	public void flush() {
		synchronized (mBufferLock) {
			checkNotReleased();
			native_flush(native_codec);
			freeInputBuffers.clear();
			for (int i = 0; i < inputBuffers.length; i++)
				freeInputBuffers.add(i);
			queuedInputBuffers.clear();
			endQueued = false;
			freeOutputBuffers.clear();
			for (int i = 0; i < outputBuffers.length; i++)
				freeOutputBuffers.add(i);
			pendingOutput = -1;
			if (async) {
				java.util.Arrays.fill(inputOwned, false);
				java.util.Arrays.fill(outputOwned, false);
				state = FLUSHED;
			}
		}
	}

	private boolean pumpLocked() {
		if (state != STARTED || errorPosted)
			return false;
		int error = native_error(native_codec);
		if (error != 0) {
			errorPosted = true;
			postEventFromNative(EVENT_CALLBACK, CB_ERROR, 0, new CodecException(error, 0, "Error 0x" + Integer.toHexString(error)));
			return true;
		}
		boolean progress = false;
		try {
			tryProcessInputBuffer();
		} catch (CryptoException e) {
			errorPosted = true;
			postEventFromNative(EVENT_CALLBACK, CB_ERROR, 0, new CodecException(e.getErrorCode(), 0, e.getMessage()));
			return true;
		}
		Integer index;
		while ((index = freeInputBuffers.poll()) != null) {
			inputOwned[index] = true;
			postEventFromNative(EVENT_CALLBACK, CB_INPUT_AVAILABLE, index, null);
			progress = true;
		}
		while ((index = freeOutputBuffers.peek()) != null) {
			BufferInfo info = new BufferInfo();
			ByteBuffer buffer = outputBuffers[index];
			buffer.clear();
			int result = native_dequeueOutputBuffer(native_codec, info);
			if (result == NO_OUTPUT)
				break;
			if (result == OUTPUT_WITH_NEW_SIZE)
				outputFormatSent = false;
			freeOutputBuffers.remove();
			outputTimestamps[index] = info.presentationTimeUs;
			if (!outputFormatSent) {
				outputFormatSent = true;
				postEventFromNative(EVENT_CALLBACK, CB_OUTPUT_FORMAT_CHANGE, 0, getOutputFormat().getMap());
			}
			buffer.limit(Math.min(info.offset + info.size, buffer.capacity())).position(info.offset);
			outputOwned[index] = true;
			postEventFromNative(EVENT_CALLBACK, CB_OUTPUT_AVAILABLE, index, info);
			progress = true;
		}
		return progress;
	}

	// It throws a CryptoException when the packet cannot be decrypted. The packet is then no longer in the queue.
	private void tryProcessInputBuffer() {
		Integer index = queuedInputBuffers.peek();
		if (index != null) {
			int ret;
			if (index == -1) { // end of stream
				ret = native_queueInputBuffer(native_codec, null, 0);
			} else if (inputCrypto[index] != null) {
				CryptoInfo info = inputCrypto[index];
				ret = native_queueSecureInputBuffer(native_codec, inputBuffers[index], crypto, info.numSubSamples, info.key, info.iv, info.numBytesOfClearData, info.numBytesOfEncryptedData, inputBufferTimestamps[index]);
				if (ret < 0) {
					queuedInputBuffers.remove(index);
					freeInputBuffers.add(index);
					throw AtlCrypto.exception(ret);
				}
			} else {
				if (hdr10Plus != null) {
					native_set_hdr10_plus(native_codec, hdr10Plus);
					hdr10Plus = null;
				}
				ret = native_queueInputBuffer(native_codec, inputBuffers[index], inputBufferTimestamps[index]);
			}
			if (ret == 0) {
				queuedInputBuffers.remove(index);
				if (index == -1)
					endQueued = false;
				else
					freeInputBuffers.add(index);
			}
		}
	}

	public int dequeueInputBuffer(long timeoutUs) {
		long deadline = System.nanoTime() + timeoutUs * 1000;
		synchronized (mBufferLock) {
			if (async)
				throw new IllegalStateException();
			while (true) {
				checkErrorLocked();
				tryProcessInputBuffer();
				Integer index = freeInputBuffers.poll();
				if (index != null)
					return index;
				if (timeoutUs == 0 || !waitLocked(timeoutUs, deadline))
					return INFO_TRY_AGAIN_LATER;
			}
		}
	}

	public void queueInputBuffer(int index, int offset, int size, long presentationTimeUs, int flags) {
		synchronized (mBufferLock) {
			checkNotReleased();
			if (async) {
				if (index < 0 || index >= inputOwned.length || !inputOwned[index])
					throw new CodecException(-EACCES, 0, "Error 0x" + Integer.toHexString(-EACCES));
				inputOwned[index] = false;
			}
			boolean end = (flags & BUFFER_FLAG_END_OF_STREAM) != 0;
			if (!end || size > 0) {
				inputBuffers[index].limit(offset + size).position(offset);
				if ((flags & BUFFER_FLAG_CODEC_CONFIG) != 0) {
					native_queue_config(native_codec, inputBuffers[index]);
					freeInputBuffers.add(index);
				} else {
					inputBufferTimestamps[index] = presentationTimeUs;
					inputCrypto[index] = null;
					queuedInputBuffers.add(index);
					tryProcessInputBuffer();
				}
			}
			if (end)
				queueEndLocked();
			mBufferLock.notifyAll();
		}
	}

	private void queueEndLocked() {
		queuedInputBuffers.add(-1);
		endQueued = true;
		tryProcessInputBuffer();
	}

	public void queueSecureInputBuffer(int index, int offset, CryptoInfo info, long presentationTimeUs, int flags) {
		synchronized (mBufferLock) {
			checkNotReleased();
			if (async && (index < 0 || index >= inputOwned.length || !inputOwned[index]))
				throw new CodecException(-EACCES, 0, "Error 0x" + Integer.toHexString(-EACCES));
			if (crypto == null)
				throw new IllegalStateException("codec was not configured with a MediaCrypto");
			boolean end = (flags & BUFFER_FLAG_END_OF_STREAM) != 0;
			if (end && (info == null || AtlCrypto.size(info) == 0)) {
				queueInputBuffer(index, offset, 0, presentationTimeUs, flags);
				return;
			}
			CryptoInfo copy = AtlCrypto.copy(info);
			inputBuffers[index].limit(offset + AtlCrypto.size(copy)).position(offset);
			inputBufferTimestamps[index] = presentationTimeUs;
			inputCrypto[index] = copy;
			queuedInputBuffers.add(index);
			try {
				tryProcessInputBuffer();
			} catch (CryptoException e) {
				// The app still owns the buffer.
				freeInputBuffers.remove(index);
				throw e;
			}
			if (async)
				inputOwned[index] = false;
			if (end)
				queueEndLocked();
			mBufferLock.notifyAll();
		}
	}

	public void setVideoScalingMode(int mode) {
		System.out.println("MediaCodec.setVideoScalingMode(" + mode + "): codecName=" + codecName);
	}

	public void stop() {
		synchronized (mBufferLock) {
			stopAsyncLocked(INITIALIZED);
		}
		synchronized (mListenerLock) {
			if (mCallbackHandler != null) {
				mCallbackHandler.removeMessages(EVENT_SET_CALLBACK);
				mCallbackHandler.removeMessages(EVENT_CALLBACK);
			}
		}
	}

	// Like setState of the native AOSP codec: INITIALIZED and UNINITIALIZED clear the callback and the asynchronous mode.
	private void stopAsyncLocked(int newState) {
		codecLooper = null;
		async = false;
		errorPosted = false;
		state = newState;
		mBufferLock.notifyAll();
	}

	public void release() {
		System.out.println("MediaCodec.release(): codecName=" + codecName);
		synchronized (mBufferLock) {
			stopAsyncLocked(UNINITIALIZED);
			if (native_codec != 0) {
				if (outputBuffers != null) {
					for (int i = 0; i < outputBuffers.length; i++) {
						if (!freeOutputBuffers.contains(i))
							releaseOutputBuffer(i, false);
					}
				}
				native_release(native_codec);
			}
			native_codec = 0;
			mBufferLock.notifyAll();
		}
	}

	public void setOutputSurface(Surface surface) {
		if (!mHasSurface) {
			throw new IllegalStateException("codec was not configured for an output surface");
		}
		if (surface != null && !surface.isValid())
			throw new IllegalArgumentException("The surface has been released");
		synchronized (mBufferLock) {
			if (state != CONFIGURED && state != STARTED && state != FLUSHED)
				throw new IllegalStateException();
			if (surface == null)
				throw new IllegalArgumentException();
			if (MediaFormat.MIMETYPE_VIDEO_RAW.equals(outputMime))
				native_setSurface(native_codec, surface);
		}
	}

	public void setParameters(Bundle parameters) {
		byte[] info = parameters != null ? parameters.getByteArray(PARAMETER_KEY_HDR10_PLUS_INFO) : null;
		if (info == null)
			return;
		synchronized (mBufferLock) {
			hdr10Plus = ByteBuffer.wrap(info.clone());
		}
	}

	public void setCallback(Callback cb, Handler handler) {
		if (cb != null) {
			synchronized (mListenerLock) {
				EventHandler newHandler = getEventHandlerOn(handler, mCallbackHandler);
				if (newHandler != mCallbackHandler) {
					mCallbackHandler.removeMessages(EVENT_SET_CALLBACK);
					mCallbackHandler.removeMessages(EVENT_CALLBACK);
					mCallbackHandler = newHandler;
				}
			}
		} else if (mCallbackHandler != null) {
			mCallbackHandler.removeMessages(EVENT_SET_CALLBACK);
			mCallbackHandler.removeMessages(EVENT_CALLBACK);
		}

		if (mCallbackHandler != null) {
			Message msg = mCallbackHandler.obtainMessage(EVENT_SET_CALLBACK, 0, 0, cb);
			mCallbackHandler.sendMessage(msg);

			native_setCallback(cb);
		}
	}

	public void setCallback(Callback cb) {
		setCallback(cb, null);
	}

	// The checks of kWhatSetCallback in the native AOSP codec.
	private void native_setCallback(Callback cb) {
		synchronized (mBufferLock) {
			if (state == UNINITIALIZED || state == STARTED || state == FLUSHED)
				throw new IllegalStateException();
			async = cb != null;
		}
	}

	private EventHandler getEventHandlerOn(Handler handler, EventHandler lastHandler) {
		if (handler == null) {
			return mEventHandler;
		} else {
			Looper looper = handler.getLooper();
			if (lastHandler.getLooper() == looper) {
				return lastHandler;
			} else {
				return new EventHandler(this, looper);
			}
		}
	}

	private void postEventFromNative(int what, int arg1, int arg2, Object obj) {
		synchronized (mListenerLock) {
			EventHandler handler = mEventHandler;
			if (what == EVENT_CALLBACK) {
				handler = mCallbackHandler;
			}
			if (handler != null) {
				Message msg = handler.obtainMessage(what, arg1, arg2, obj);
				handler.sendMessage(msg);
			}
		}
	}

	public static abstract class Callback {
		public abstract void onInputBufferAvailable(MediaCodec codec, int index);

		public abstract void onOutputBufferAvailable(MediaCodec codec, int index, BufferInfo info);

		public abstract void onError(MediaCodec codec, CodecException e);

		public abstract void onOutputFormatChanged(MediaCodec codec, MediaFormat format);
	}

	public static MediaCodec createEncoderByType(String type) throws IOException {
		System.out.println("MediaCodec.createEncoderByType(" + type + ")");
		throw new IOException("encoder not yet implemented");
	}

	@Override
	@SuppressWarnings("deprecation")
	protected void finalize() throws Throwable {
		try {
			super.finalize();
		} finally {
			release();
		}
	}

	// MediaPlayer calls these from the app threads, also while another thread releases the codec.
	int atlPlayerState() {
		synchronized (mBufferLock) {
			return native_codec != 0 ? native_player_state(native_codec) : 0;
		}
	}

	void atlPlayerPlay(boolean play) {
		synchronized (mBufferLock) {
			if (native_codec != 0)
				native_player_play(native_codec, play);
		}
	}

	void atlPlayerSeek(long ms) {
		synchronized (mBufferLock) {
			if (native_codec != 0)
				native_player_seek(native_codec, ms);
		}
	}

	void atlPlayerVolume(float volume) {
		synchronized (mBufferLock) {
			if (native_codec != 0)
				native_player_volume(native_codec, volume);
		}
	}

	void atlPlayerSpeed(float speed) {
		synchronized (mBufferLock) {
			if (native_codec != 0)
				native_player_speed(native_codec, speed);
		}
	}

	long atlPlayerTakeSeek() {
		synchronized (mBufferLock) {
			return native_codec != 0 ? native_player_take_seek(native_codec) : -1;
		}
	}

	long atlPlayerPosition() {
		synchronized (mBufferLock) {
			return native_codec != 0 ? native_player_position(native_codec) : 0;
		}
	}

	private native int native_player_state(long codec);
	private native void native_player_play(long codec, boolean play);
	private native void native_player_seek(long codec, long ms);
	private native void native_player_volume(long codec, float volume);
	private native void native_player_speed(long codec, float speed);
	private native long native_player_take_seek(long codec);
	private native long native_player_position(long codec);
	private native void native_set_video_format(long codec, int width, int height, float frameRate);
	private native void native_set_video_color(long codec, int standard, int transfer, int range, ByteBuffer staticInfo);
	private native void native_set_hdr10_plus(long codec, ByteBuffer info);
	private native long native_constructor(String codecName, long join, boolean own);
	private native void native_configure_audio(long codec, ByteBuffer extradata, int sampleRate, int channelCount);
	private native void native_configure_video(long codec, ByteBuffer csd0, ByteBuffer csd1);
	private native int native_queueInputBuffer(long codec, ByteBuffer buffer, long presentationTimeUs);
	private native void native_queue_config(long codec, ByteBuffer config);
	private native void native_set_secure(long codec);
	private native int native_queueSecureInputBuffer(long codec, ByteBuffer buffer, MediaCrypto crypto, int count, byte[] key, byte[] iv, int[] clear, int[] encrypted, long presentationTimeUs);
	private native int native_dequeueOutputBuffer(long codec, BufferInfo info);
	private native void native_releaseOutputBuffer(long codec, boolean render, long presentationTimeUs, long releaseTimeNs);
	private native void native_flush(long codec);
	private native void native_release(long codec);
	private native int native_error(long codec);
	private native void native_setSurface(long codec, Surface surface);

	public static final class CryptoInfo {
		public int numSubSamples;
		public int[] numBytesOfClearData;
		public int[] numBytesOfEncryptedData;
		public byte[] key;
		public byte[] iv;
		public int mode;
		private Pattern pattern = new Pattern(0, 0);

		public void set(int newNumSubSamples, int[] newNumBytesOfClearData, int[] newNumBytesOfEncryptedData, byte[] newKey, byte[] newIV, int newMode) {
			numSubSamples = newNumSubSamples;
			numBytesOfClearData = newNumBytesOfClearData;
			numBytesOfEncryptedData = newNumBytesOfEncryptedData;
			key = newKey;
			iv = newIV;
			mode = newMode;
			pattern = new Pattern(0, 0);
		}

		public void setPattern(Pattern newPattern) {
			if (newPattern == null)
				newPattern = new Pattern(0, 0);
			pattern = newPattern;
		}

		public Pattern getPattern() {
			return new Pattern(pattern.getEncryptBlocks(), pattern.getSkipBlocks());
		}

		public static final class Pattern {
			private int blocksToEncrypt;
			private int blocksToSkip;

			public Pattern(int blocksToEncrypt, int blocksToSkip) {
				this.blocksToEncrypt = blocksToEncrypt;
				this.blocksToSkip = blocksToSkip;
			}

			public void set(int blocksToEncrypt, int blocksToSkip) {
				this.blocksToEncrypt = blocksToEncrypt;
				this.blocksToSkip = blocksToSkip;
			}

			public int getEncryptBlocks() {
				return blocksToEncrypt;
			}

			public int getSkipBlocks() {
				return blocksToSkip;
			}
		}
	}

	public static final class BufferInfo {
		public int size;
		public int flags;
		public int offset;
		public long presentationTimeUs;

		public void set(int offset, int size, long presentationTimeUs, int flags) {
			this.offset = offset;
			this.size = size;
			this.presentationTimeUs = presentationTimeUs;
			this.flags = flags;
		}

		public BufferInfo dup() {
			BufferInfo copy = new BufferInfo();
			copy.set(offset, size, presentationTimeUs, flags);
			return copy;
		}
	}

	public static final class CryptoException extends RuntimeException {
		public static final int ERROR_NO_KEY = MediaDrm.ErrorCodes.ERROR_NO_KEY;
		public static final int ERROR_KEY_EXPIRED = MediaDrm.ErrorCodes.ERROR_KEY_EXPIRED;
		public static final int ERROR_RESOURCE_BUSY = MediaDrm.ErrorCodes.ERROR_RESOURCE_BUSY;
		public static final int ERROR_INSUFFICIENT_OUTPUT_PROTECTION = MediaDrm.ErrorCodes.ERROR_INSUFFICIENT_OUTPUT_PROTECTION;
		public static final int ERROR_SESSION_NOT_OPENED = MediaDrm.ErrorCodes.ERROR_SESSION_NOT_OPENED;
		public static final int ERROR_UNSUPPORTED_OPERATION = MediaDrm.ErrorCodes.ERROR_UNSUPPORTED_OPERATION;
		public static final int ERROR_INSUFFICIENT_SECURITY = MediaDrm.ErrorCodes.ERROR_INSUFFICIENT_SECURITY;
		public static final int ERROR_FRAME_TOO_LARGE = MediaDrm.ErrorCodes.ERROR_FRAME_TOO_LARGE;
		public static final int ERROR_LOST_STATE = MediaDrm.ErrorCodes.ERROR_LOST_STATE;

		private final int errorCode;

		public CryptoException(int errorCode, String detailMessage) {
			super(detailMessage);
			this.errorCode = errorCode;
		}

		public int getErrorCode() {
			return errorCode;
		}
	}

	public static final class CodecException extends IllegalStateException {
		public static final int ERROR_INSUFFICIENT_RESOURCE = 1100;
		public static final int ERROR_RECLAIMED = 1101;

		private static final int ACTION_TRANSIENT = 1;
		private static final int ACTION_RECOVERABLE = 2;

		private final int errorCode;
		private final int actionCode;
		private final String diagnosticInfo;

		public CodecException(int errorCode, int actionCode, String detailMessage) {
			super(detailMessage);
			this.errorCode = errorCode;
			this.actionCode = actionCode;
			diagnosticInfo = "android.media.MediaCodec.error_" + (errorCode < 0 ? "neg_" : "") + Math.abs(errorCode);
		}

		public boolean isTransient() {
			return actionCode == ACTION_TRANSIENT;
		}

		public boolean isRecoverable() {
			return actionCode == ACTION_RECOVERABLE;
		}

		public int getErrorCode() {
			return errorCode;
		}

		public String getDiagnosticInfo() {
			return diagnosticInfo;
		}
	}

	public interface OnFrameRenderedListener {
		void onFrameRendered(MediaCodec codec, long presentationTimeUs, long nanoTime);
	}

	public interface OnFirstTunnelFrameReadyListener {
		void onFirstTunnelFrameReady(MediaCodec codec);
	}

	public static final class MetricsConstants {
		public static final String CODEC = "android.media.mediacodec.codec";
		public static final String MIME_TYPE = "android.media.mediacodec.mime";
		public static final String MODE = "android.media.mediacodec.mode";
		public static final String MODE_AUDIO = "audio";
		public static final String MODE_VIDEO = "video";
		public static final String ENCODER = "android.media.mediacodec.encoder";
		public static final String SECURE = "android.media.mediacodec.secure";
		public static final String WIDTH = "android.media.mediacodec.width";
		public static final String HEIGHT = "android.media.mediacodec.height";
		public static final String ROTATION = "android.media.mediacodec.rotation";

		private MetricsConstants() {}
	}

	public String getName() {
		return getCanonicalName();
	}

	public String getCanonicalName() {
		checkNotReleased();
		return codecName;
	}

	public MediaCodecInfo getCodecInfo() {
		checkNotReleased();
		for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.ALL_CODECS).getCodecInfos()) {
			if (info.getName().equals(codecName))
				return info;
		}
		return new MediaCodecInfo(codecName, "vp8".equals(codecName) ? MediaFormat.MIMETYPE_VIDEO_VP8 : "");
	}

	private void checkNotReleased() {
		if (native_codec == 0)
			throw new IllegalStateException("codec is released already");
	}

	private void checkConfigured() {
		synchronized (mBufferLock) {
			if (state != CONFIGURED && state != STARTED && state != FLUSHED)
				throw new IllegalStateException();
		}
	}

	public MediaFormat getInputFormat() {
		checkConfigured();
		return new MediaFormat(mediaFormat);
	}

	public MediaFormat getOutputFormat(int index) {
		return getOutputFormat();
	}

	// The backend gives no access to the pixels of a decoded picture.
	public Image getInputImage(int index) {
		return null;
	}

	public Image getOutputImage(int index) {
		return null;
	}

	public PersistableBundle getMetrics() {
		checkNotReleased();
		PersistableBundle metrics = new PersistableBundle();
		metrics.putString(MetricsConstants.CODEC, codecName);
		metrics.putInt(MetricsConstants.ENCODER, 0);
		metrics.putInt(MetricsConstants.SECURE, crypto != null ? 1 : 0);
		MediaFormat format = mediaFormat;
		String mime = format != null ? format.getString(MediaFormat.KEY_MIME) : null;
		if (mime != null) {
			boolean video = mime.startsWith("video/");
			metrics.putString(MetricsConstants.MIME_TYPE, mime);
			metrics.putString(MetricsConstants.MODE, video ? MetricsConstants.MODE_VIDEO : MetricsConstants.MODE_AUDIO);
			if (video) {
				metrics.putInt(MetricsConstants.WIDTH, format.getInteger(MediaFormat.KEY_WIDTH, 0));
				metrics.putInt(MetricsConstants.HEIGHT, format.getInteger(MediaFormat.KEY_HEIGHT, 0));
				metrics.putInt(MetricsConstants.ROTATION, format.getInteger(MediaFormat.KEY_ROTATION, 0));
			}
		}
		return metrics;
	}

	// The input surface belongs to encoders, and no codec of the backend encodes.
	public Surface createInputSurface() {
		throw new IllegalStateException("the codec is not an encoder");
	}

	public static Surface createPersistentInputSurface() {
		throw new IllegalStateException("there is no encoder");
	}

	public void setInputSurface(Surface surface) {
		throw new IllegalStateException("the codec is not an encoder");
	}

	public void signalEndOfInputStream() {
		throw new IllegalStateException("the codec is not an encoder");
	}

	public void setAudioPresentation(AudioPresentation presentation) {
		if (presentation == null)
			throw new NullPointerException("audio presentation is null");
	}

	public List<String> getSupportedVendorParameters() {
		checkNotReleased();
		return new ArrayList<>();
	}

	public void subscribeToVendorParameters(List<String> names) {
		checkNotReleased();
	}

	public void unsubscribeFromVendorParameters(List<String> names) {
		checkNotReleased();
	}

	public void setOnFrameRenderedListener(OnFrameRenderedListener listener, Handler handler) {
		Handler target = null;
		if (listener != null) {
			Looper looper = handler != null ? handler.getLooper() : Looper.myLooper();
			if (looper == null)
				looper = Looper.getMainLooper();
			target = handler != null ? handler : new Handler(looper);
		}
		synchronized (mBufferLock) {
			renderedListener = listener;
			renderedHandler = target;
		}
	}

	// The backend has no tunneled playback, so the event never occurs.
	public void setOnFirstTunnelFrameReadyListener(Handler handler, OnFirstTunnelFrameReadyListener listener) {}

	private void postRendered(int index, long releaseTimeNs) {
		OnFrameRenderedListener listener = renderedListener;
		long presentationTimeUs = outputTimestamps[index];
		long nanoTime = Math.max(releaseTimeNs, System.nanoTime());
		renderedHandler.post(() -> listener.onFrameRendered(this, presentationTimeUs, nanoTime));
	}

	// generated stubs
	public void detachOutputSurface() {}
}
