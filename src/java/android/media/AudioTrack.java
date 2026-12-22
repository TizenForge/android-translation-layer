package android.media;

import android.media.metrics.LogSessionId;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PersistableBundle;
import android.util.ArrayMap;
import android.util.Log;
import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Objects;
import java.util.concurrent.Executor;

public class AudioTrack extends PlayerBase implements AudioRouting, VolumeAutomation {
	public interface OnPlaybackPositionUpdateListener {
		void onMarkerReached(AudioTrack track);
		void onPeriodicNotification(AudioTrack track);
	}

	public interface OnCodecFormatChangedListener {
		void onCodecFormatChanged(AudioTrack audioTrack, AudioMetadataReadMap info);
	}

	public static final int SUCCESS = 0;
	public static final int ERROR = -1;
	public static final int ERROR_BAD_VALUE = -2; // basically EINVAL
	public static final int ERROR_INVALID_OPERATION = -3;
	public static final int ERROR_DEAD_OBJECT = -6;
	public static final int ERROR_WOULD_BLOCK = -7;
	public static final int STATE_UNINITIALIZED = 0;
	public static final int STATE_INITIALIZED = 1;
	public static final int STATE_NO_STATIC_DATA = 2;
	public static final int MODE_STATIC = 0;
	public static final int MODE_STREAM = 1;

	public static final int WRITE_BLOCKING = 0;
	public static final int WRITE_NON_BLOCKING = 1;
	public static final int PLAYSTATE_STOPPED = 1;
	public static final int PLAYSTATE_PAUSED = 2;
	public static final int PLAYSTATE_PLAYING = 3;

	public static final int ENCAPSULATION_MODE_NONE = 0;
	public static final int ENCAPSULATION_MODE_ELEMENTARY_STREAM = 1;
	public static final int ENCAPSULATION_MODE_HANDLE = 2;
	public static final int ENCAPSULATION_METADATA_TYPE_NONE = 0;
	public static final int ENCAPSULATION_METADATA_TYPE_FRAMEWORK_TUNER = 1;
	public static final int ENCAPSULATION_METADATA_TYPE_DVB_AD_DESCRIPTOR = 2;
	public static final int DUAL_MONO_MODE_OFF = 0;
	public static final int DUAL_MONO_MODE_LR = 1;
	public static final int DUAL_MONO_MODE_LL = 2;
	public static final int DUAL_MONO_MODE_RR = 3;
	public static final int PERFORMANCE_MODE_NONE = 0;
	public static final int PERFORMANCE_MODE_LOW_LATENCY = 1;
	public static final int PERFORMANCE_MODE_POWER_SAVING = 2;

	private static final String TAG = "android.media.AudioTrack";
	private static final int CHANNEL_COUNT_MAX = 24;
	private static final float MAX_AUDIO_DESCRIPTION_MIX_LEVEL = 48.f;
	private static final int MIN_LOOP_FRAMES = 16;
	private static final int CONVERT_FRAMES = 2048;

	private static final int FRONT_PAIR = AudioFormat.CHANNEL_OUT_FRONT_LEFT | AudioFormat.CHANNEL_OUT_FRONT_RIGHT;
	private static final int[] CHANNEL_PAIRS = {
		FRONT_PAIR,
		AudioFormat.CHANNEL_OUT_BACK_LEFT | AudioFormat.CHANNEL_OUT_BACK_RIGHT,
		AudioFormat.CHANNEL_OUT_FRONT_LEFT_OF_CENTER | AudioFormat.CHANNEL_OUT_FRONT_RIGHT_OF_CENTER,
		AudioFormat.CHANNEL_OUT_SIDE_LEFT | AudioFormat.CHANNEL_OUT_SIDE_RIGHT,
		AudioFormat.CHANNEL_OUT_TOP_FRONT_LEFT | AudioFormat.CHANNEL_OUT_TOP_FRONT_RIGHT,
		AudioFormat.CHANNEL_OUT_TOP_BACK_LEFT | AudioFormat.CHANNEL_OUT_TOP_BACK_RIGHT,
		AudioFormat.CHANNEL_OUT_TOP_SIDE_LEFT | AudioFormat.CHANNEL_OUT_TOP_SIDE_RIGHT,
		AudioFormat.CHANNEL_OUT_BOTTOM_FRONT_LEFT | AudioFormat.CHANNEL_OUT_BOTTOM_FRONT_RIGHT,
	};
	private static final int SUPPORTED_OUT_CHANNELS;

	static {
		int channels = AudioFormat.CHANNEL_OUT_FRONT_CENTER | AudioFormat.CHANNEL_OUT_LOW_FREQUENCY | AudioFormat.CHANNEL_OUT_BACK_CENTER
		    | AudioFormat.CHANNEL_OUT_TOP_CENTER | AudioFormat.CHANNEL_OUT_TOP_FRONT_CENTER | AudioFormat.CHANNEL_OUT_TOP_BACK_CENTER
		    | AudioFormat.CHANNEL_OUT_BOTTOM_FRONT_CENTER | AudioFormat.CHANNEL_OUT_LOW_FREQUENCY_2;
		for (int pair : CHANNEL_PAIRS)
			channels |= pair;
		SUPPORTED_OUT_CHANNELS = channels;
	}

	private final AudioAttributes attributes;
	/** Another player uses this track and reports the playback itself. */
	boolean inner;
	private int streamType;
	private int sampleRateInHz;
	private int channelConfig;
	private int channelMask;
	private int channelIndexMask;
	private int audioFormat;
	private int mode;
	private int capacityInFrames;
	private int bufferSizeInFrames;
	private int startThresholdInFrames;
	private int sessionId;
	private volatile int state = STATE_UNINITIALIZED;
	private volatile int playbackState = PLAYSTATE_STOPPED;
	private boolean stopped;
	private boolean flushed;
	private long pausedNanoTime;
	private int playbackHeadPosition = 0;
	// The JNI gives this status, and VolumeShaper makes an IllegalStateException of it.
	private static final int ERROR_NATIVE_INVALID_OPERATION = -38;
	private float leftVolume = 1.f, rightVolume = 1.f;
	private volatile float volume = 1.f;
	private volatile float shaperVolume = 1.f;
	private byte[] directCopy;
	private short[] converted;
	private LogSessionId mLogSessionId = LogSessionId.LOG_SESSION_ID_NONE;
	private final Looper mInitializationLooper;
	// Stands for the AudioFlinger device callback of the native track: it reports the routing each time the track starts.
	private boolean deviceCallbackEnabled;

	// for native code's use
	private long pcm_handle;
	private int channels;
	// The buffer as 16-bit PCM, because the backend plays only 16-bit PCM.
	private int bufferSizeInBytes;

	private native void native_constructor(int streamType, int sampleRateInHz, int channelMask, int audioFormat, int bufferSizeInBytes, int mode);

	public AudioTrack(int streamType, int sampleRateInHz, int channelConfig, int audioFormat, int bufferSizeInBytes, int mode) {
		this(streamType, sampleRateInHz, channelConfig, audioFormat, bufferSizeInBytes, mode, AudioManager.AUDIO_SESSION_ID_GENERATE);
	}

	public AudioTrack(int streamType, int sampleRateInHz, int channelConfig, int audioFormat, int bufferSizeInBytes, int mode, int sessionId) {
		this(new AudioAttributes.Builder().setLegacyStreamType(streamType).build(),
		     new AudioFormat.Builder().setChannelMask(channelConfig).setEncoding(audioFormat).setSampleRate(sampleRateInHz).build(),
		     bufferSizeInBytes, mode, sessionId);
	}

	public AudioTrack(AudioAttributes attributes, AudioFormat format, int bufferSizeInBytes, int mode, int sessionId) {
		if (attributes == null)
			throw new IllegalArgumentException("Illegal null AudioAttributes");
		if (format == null)
			throw new IllegalArgumentException("Illegal null AudioFormat");
		this.attributes = attributes;
		Looper looper;
		if ((looper = Looper.myLooper()) == null)
			looper = Looper.getMainLooper();
		mInitializationLooper = looper;

		int properties = format.getPropertySetMask();
		int indexMask = (properties & AudioFormat.AUDIO_FORMAT_HAS_PROPERTY_CHANNEL_INDEX_MASK) != 0 ? format.getChannelIndexMask() : 0;
		int mask = 0;
		if ((properties & AudioFormat.AUDIO_FORMAT_HAS_PROPERTY_CHANNEL_MASK) != 0)
			mask = format.getChannelMask();
		else if (indexMask == 0)
			mask = AudioFormat.CHANNEL_OUT_STEREO;
		int encoding = (properties & AudioFormat.AUDIO_FORMAT_HAS_PROPERTY_ENCODING) != 0 ? format.getEncoding() : AudioFormat.ENCODING_DEFAULT;
		checkParameters(format.getSampleRate(), mask, indexMask, encoding, mode);
		boolean pcm = AudioFormat.isEncodingLinearPcm(this.audioFormat);
		int frameSize = AudioFormat.isEncodingLinearFrames(this.audioFormat) ? frameSizeInBytes() : 1;
		if (bufferSizeInBytes % frameSize != 0 || bufferSizeInBytes < 1)
			throw new IllegalArgumentException("Invalid audio buffer size.");
		if (sessionId < 0)
			throw new IllegalArgumentException("Invalid audio session ID: " + sessionId);
		streamType = AudioAttributes.toLegacyStreamType(attributes);
		if (sampleRateInHz == AudioFormat.SAMPLE_RATE_UNSPECIFIED)
			sampleRateInHz = getNativeOutputSampleRate(streamType);
		this.sessionId = sessionId == AudioManager.AUDIO_SESSION_ID_GENERATE ? AudioManager.newAudioSessionId() : sessionId;
		// The TV plays compressed audio only through the decoders of MediaCodecList, so this track stays uninitialized.
		if (!pcm) {
			Log.e(TAG, "no output for encoding " + this.audioFormat);
			return;
		}
		int frames = bufferSizeInBytes / frameSize;
		capacityInFrames = bufferSizeInFrames = mode == MODE_STREAM ? Math.max(frames, minFrameCount(sampleRateInHz)) : frames;
		this.bufferSizeInBytes = (int)Math.min((long)capacityInFrames * channels * 2, Integer.MAX_VALUE);
		native_constructor(streamType, sampleRateInHz, channelMask != 0 ? channelMask : channelIndexMask, AudioFormat.ENCODING_PCM_16BIT, this.bufferSizeInBytes, mode);
		if (mode == MODE_STATIC) {
			// A static track has no video to follow, so it never uses the clock of the player.
			native_atlIndependent();
			staticData = new short[capacityInFrames * channels];
			state = STATE_NO_STATIC_DATA;
		} else {
			state = STATE_INITIALIZED;
		}
	}

	private int frameSizeInBytes() {
		return channels * AudioFormat.getBytesPerSample(audioFormat);
	}

	private void checkParameters(int rate, int channelConfig, int indexMask, int encoding, int mode) {
		if ((rate < AudioFormat.SAMPLE_RATE_HZ_MIN || rate > AudioFormat.SAMPLE_RATE_HZ_MAX) && rate != AudioFormat.SAMPLE_RATE_UNSPECIFIED)
			throw new IllegalArgumentException(rate + "Hz is not a supported sample rate.");
		sampleRateInHz = rate;
		this.channelConfig = channelConfig;
		switch (channelConfig) {
			case AudioFormat.CHANNEL_OUT_DEFAULT:
			case AudioFormat.CHANNEL_OUT_MONO:
			case AudioFormat.CHANNEL_CONFIGURATION_MONO:
				channels = 1;
				channelMask = AudioFormat.CHANNEL_OUT_MONO;
				break;
			case AudioFormat.CHANNEL_OUT_STEREO:
			case AudioFormat.CHANNEL_CONFIGURATION_STEREO:
				channels = 2;
				channelMask = AudioFormat.CHANNEL_OUT_STEREO;
				break;
			default:
				if (channelConfig == AudioFormat.CHANNEL_INVALID && indexMask != 0)
					break;
				if (!isMultichannelConfigSupported(channelConfig))
					throw new IllegalArgumentException("Unsupported channel mask configuration " + channelConfig + " for encoding " + encoding);
				channelMask = channelConfig;
				channels = AudioFormat.channelCountFromOutChannelMask(channelConfig);
		}
		channelIndexMask = indexMask;
		if (indexMask != 0) {
			int count = Integer.bitCount(indexMask);
			if ((indexMask & ~((1 << CHANNEL_COUNT_MAX) - 1)) != 0)
				throw new IllegalArgumentException("Unsupported channel index mask configuration " + indexMask + " for encoding " + encoding);
			if (channels == 0)
				channels = count;
			else if (channels != count)
				throw new IllegalArgumentException("Channel count must match");
		}
		if (encoding == AudioFormat.ENCODING_DEFAULT)
			encoding = AudioFormat.ENCODING_PCM_16BIT;
		if (!AudioFormat.isPublicEncoding(encoding))
			throw new IllegalArgumentException("Unsupported audio encoding.");
		audioFormat = encoding;
		if (mode != MODE_STREAM && (mode != MODE_STATIC || !AudioFormat.isEncodingLinearPcm(encoding)))
			throw new IllegalArgumentException("Invalid mode.");
		this.mode = mode;
	}

	private static boolean isMultichannelConfigSupported(int channelConfig) {
		if ((channelConfig & SUPPORTED_OUT_CHANNELS) != channelConfig || AudioFormat.channelCountFromOutChannelMask(channelConfig) > CHANNEL_COUNT_MAX)
			return false;
		if ((channelConfig & FRONT_PAIR) != FRONT_PAIR)
			return false;
		for (int pair : CHANNEL_PAIRS) {
			if ((channelConfig & pair) != 0 && (channelConfig & pair) != pair)
				return false;
		}
		return true;
	}

	private static int minFrameCount(long rate) {
		return (int)Math.min(Math.max(rate, 8000) / 10, Integer.MAX_VALUE);
	}

	public static int getMinBufferSize(int sampleRateInHz, int channelConfig, int audioFormat) {
		int channels;
		switch (channelConfig) {
			case AudioFormat.CHANNEL_OUT_MONO:
			case AudioFormat.CHANNEL_CONFIGURATION_MONO:
				channels = 1;
				break;
			case AudioFormat.CHANNEL_OUT_STEREO:
			case AudioFormat.CHANNEL_CONFIGURATION_STEREO:
				channels = 2;
				break;
			default:
				if (!isMultichannelConfigSupported(channelConfig))
					return ERROR_BAD_VALUE;
				channels = AudioFormat.channelCountFromOutChannelMask(channelConfig);
		}
		if (!AudioFormat.isPublicEncoding(audioFormat))
			return ERROR_BAD_VALUE;
		if (sampleRateInHz < AudioFormat.SAMPLE_RATE_HZ_MIN || sampleRateInHz > AudioFormat.SAMPLE_RATE_HZ_MAX)
			return ERROR_BAD_VALUE;
		return minFrameCount(sampleRateInHz) * (AudioFormat.isEncodingLinearFrames(audioFormat) ? channels * AudioFormat.getBytesPerSample(audioFormat) : 1);
	}

	private native void native_atlIndependent();

	void atlIndependent() {
		if (state != STATE_UNINITIALIZED)
			native_atlIndependent();
	}

	// The position events. Android sends them from a native thread of each track; here one thread serves all tracks.
	private static Handler eventThread;
	private final Object eventLock = new Object();
	private final Runnable eventTick = new EventTick(this);
	private OnPlaybackPositionUpdateListener positionListener;
	private Handler positionHandler;
	private int markerPosition;
	private boolean markerReached;
	private int updatePeriod;
	private int nextPosition;

	// It holds the track weakly, so an app that drops a playing track still releases it.
	private static class EventTick implements Runnable {
		private final WeakReference<AudioTrack> track;

		EventTick(AudioTrack track) {
			this.track = new WeakReference<AudioTrack>(track);
		}

		@Override
		public void run() {
			AudioTrack track = this.track.get();
			if (track != null)
				track.onEventTick();
		}
	}

	private static synchronized Handler eventThread() {
		if (eventThread == null) {
			HandlerThread thread = new HandlerThread("AudioTrackThread");
			thread.start();
			eventThread = new Handler(thread.getLooper());
		}
		return eventThread;
	}

	private boolean needsEvents() {
		synchronized (eventLock) {
			return positionListener != null && (updatePeriod > 0 || markerPosition > 0 && !markerReached);
		}
	}

	private void startEvents() {
		if (playbackState == PLAYSTATE_PLAYING && (needsEvents() || staticFeeds())) {
			Handler handler = eventThread();
			handler.removeCallbacks(eventTick);
			handler.post(eventTick);
		}
	}

	private void onEventTick() {
		if (playbackState != PLAYSTATE_PLAYING)
			return;
		long delay = Long.MAX_VALUE;
		if (staticFeeds()) {
			feedStatic();
			delay = 50;
		}
		if (needsEvents())
			delay = Math.min(delay, sendEvents());
		if (delay != Long.MAX_VALUE)
			eventThread().postDelayed(eventTick, delay);
	}

	private long sendEvents() {
		int position = getPlaybackHeadPosition();
		int remaining = Integer.MAX_VALUE;
		boolean marker = false;
		int periods = 0;
		final OnPlaybackPositionUpdateListener listener;
		Handler handler;
		synchronized (eventLock) {
			listener = positionListener;
			handler = positionHandler;
			if (markerPosition > 0 && !markerReached) {
				marker = markerReached = position - markerPosition >= 0;
				if (!marker)
					remaining = markerPosition - position;
			}
			if (updatePeriod > 0) {
				if (position - nextPosition >= 0) {
					periods = (position - nextPosition) / updatePeriod + 1;
					nextPosition += updatePeriod * periods;
				}
				remaining = Math.min(remaining, nextPosition - position);
			}
		}
		if (handler != null) {
			if (marker) {
				handler.post(new Runnable() {
					@Override
					public void run() {
						listener.onMarkerReached(AudioTrack.this);
					}
				});
			}
			for (int i = 0; i < periods; i++) {
				handler.post(new Runnable() {
					@Override
					public void run() {
						listener.onPeriodicNotification(AudioTrack.this);
					}
				});
			}
		}
		return Math.max((long)(remaining * 1000.0 / (getPlaybackRate() * rateSpeed)) + 1, 5);
	}

	public void setPlaybackPositionUpdateListener(OnPlaybackPositionUpdateListener listener) {
		setPlaybackPositionUpdateListener(listener, null);
	}

	public void setPlaybackPositionUpdateListener(OnPlaybackPositionUpdateListener listener, Handler handler) {
		synchronized (eventLock) {
			positionListener = listener;
			Looper looper = handler != null ? handler.getLooper() : mInitializationLooper;
			positionHandler = listener != null && looper != null ? new Handler(looper) : null;
		}
		startEvents();
	}

	public int setNotificationMarkerPosition(int markerInFrames) {
		if (state == STATE_UNINITIALIZED)
			return ERROR_INVALID_OPERATION;
		synchronized (eventLock) {
			markerPosition = markerInFrames;
			markerReached = false;
		}
		startEvents();
		return SUCCESS;
	}

	public int getNotificationMarkerPosition() {
		synchronized (eventLock) {
			return markerPosition;
		}
	}

	public int setPositionNotificationPeriod(int periodInFrames) {
		if (state == STATE_UNINITIALIZED)
			return ERROR_INVALID_OPERATION;
		int position = getPlaybackHeadPosition();
		synchronized (eventLock) {
			updatePeriod = periodInFrames;
			nextPosition = position + periodInFrames;
		}
		startEvents();
		return SUCCESS;
	}

	public int getPositionNotificationPeriod() {
		synchronized (eventLock) {
			return updatePeriod;
		}
	}

	private void restartPeriod(int position) {
		synchronized (eventLock) {
			nextPosition = position + updatePeriod;
		}
	}

	// A static track keeps its buffer here, and the backend gets the frames in play order.
	private final Object staticLock = new Object();
	private short[] staticData;
	private int staticHead; // the frames that the track played before the last start
	private int staticStart; // the buffer position of the last start
	private int staticStartLoops; // the loops that were left at the last start
	private int staticFeed;
	private int staticFeedLoops;
	private int loopStart;
	private int loopEnd;

	private boolean staticFeeds() {
		if (mode != MODE_STATIC)
			return false;
		synchronized (staticLock) {
			return staticFeedLoops != 0 || staticFeed < capacityInFrames;
		}
	}

	private void feedStatic() {
		synchronized (staticLock) {
			while (state == STATE_INITIALIZED && playbackState == PLAYSTATE_PLAYING) {
				if (staticFeedLoops != 0 && staticFeed >= loopEnd) {
					staticFeed = loopStart;
					if (staticFeedLoops > 0)
						staticFeedLoops--;
				}
				int frames = (staticFeedLoops != 0 ? loopEnd : capacityInFrames) - staticFeed;
				if (frames <= 0)
					return;
				int written = writeFrames(staticData, staticFeed * channels, frames, false);
				if (written <= 0)
					return;
				staticFeed += written;
			}
		}
	}

	private void startStatic() {
		synchronized (staticLock) {
			if (staticStartLoops != 0 && staticStart >= loopEnd) {
				staticStart = loopStart;
				if (staticStartLoops > 0)
					staticStartLoops--;
			}
			staticFeed = staticStart;
			staticFeedLoops = staticStartLoops;
			feedStatic();
		}
	}

	// Takes back the frames that the backend did not play, so a new position or new loop points can follow.
	private void holdStatic() {
		synchronized (staticLock) {
			int played = playbackHeadPosition - native_getPlaybackHeadPosition();
			native_flush(true);
			playbackHeadPosition = 0;
			staticHead += played;
			while (staticStartLoops != 0 && played >= loopEnd - staticStart) {
				played -= loopEnd - staticStart;
				staticStart = loopStart;
				if (staticStartLoops < 0)
					played %= loopEnd - loopStart;
				else
					staticStartLoops--;
			}
			staticStart += played;
		}
	}

	private int writeStatic(Object data, int offsetInSamples, int samples) {
		synchronized (staticLock) {
			samples = Math.min(samples, staticData.length);
			convert(data, offsetInSamples, samples, staticData);
			if (samples > 0)
				state = STATE_INITIALIZED;
			return samples / channels;
		}
	}

	public int setPlaybackHeadPosition(int positionInFrames) {
		if (mode == MODE_STREAM || state == STATE_UNINITIALIZED || playbackState == PLAYSTATE_PLAYING)
			return ERROR_INVALID_OPERATION;
		if (positionInFrames < 0 || positionInFrames > capacityInFrames)
			return ERROR_BAD_VALUE;
		restartPeriod(getPlaybackHeadPosition());
		synchronized (staticLock) {
			staticStart = positionInFrames;
		}
		return SUCCESS;
	}

	public int setLoopPoints(int startInFrames, int endInFrames, int loopCount) {
		if (mode == MODE_STREAM || state == STATE_UNINITIALIZED || playbackState == PLAYSTATE_PLAYING)
			return ERROR_INVALID_OPERATION;
		if (loopCount != 0 && (loopCount < -1 || startInFrames < 0 || endInFrames > capacityInFrames || endInFrames - startInFrames < MIN_LOOP_FRAMES))
			return ERROR_BAD_VALUE;
		synchronized (staticLock) {
			loopStart = startInFrames;
			loopEnd = endInFrames;
			staticStartLoops = loopCount;
		}
		return SUCCESS;
	}

	public int reloadStaticData() {
		if (mode == MODE_STREAM || state != STATE_INITIALIZED || playbackState == PLAYSTATE_PLAYING)
			return ERROR_INVALID_OPERATION;
		synchronized (staticLock) {
			staticHead = 0;
			staticStart = 0;
		}
		restartPeriod(0);
		return SUCCESS;
	}

	public void play() {
		if (state != STATE_INITIALIZED)
			throw new IllegalStateException("play() called on uninitialized AudioTrack.");
		if (pcm_handle == 0)
			throw new IllegalStateException("Unable to retrieve AudioTrack pointer for start()");
		synchronized (mRoutingChangeListeners) {
			if (!mEnableSelfRoutingMonitor)
				mEnableSelfRoutingMonitor = testEnableNativeRoutingCallbacksLocked();
		}
		boolean starts = playbackState != PLAYSTATE_PLAYING;
		boolean fromZero = stopped || flushed;
		if (stopped && !flushed && mode == MODE_STREAM) {
			playbackHeadPosition = native_getPlaybackHeadPosition();
			native_flush(false);
		}
		stopped = false;
		flushed = false;
		playbackState = PLAYSTATE_PLAYING;
		if (fromZero)
			restartPeriod(0);
		if (!inner)
			AudioManager.playerStarted(this, attributes);
		if (starts && mode == MODE_STATIC)
			startStatic();
		startShapers();
		native_play();
		if (starts)
			onClientStarted();
		startEvents();
	}

	public void stop() {
		if (state != STATE_INITIALIZED)
			throw new IllegalStateException("stop() called on uninitialized AudioTrack.");
		if (mode == MODE_STATIC) {
			native_pause();
			synchronized (staticLock) {
				playbackState = PLAYSTATE_STOPPED;
				native_flush(true);
				playbackHeadPosition = 0;
				staticHead = staticStart = staticStartLoops = 0;
			}
		}
		stopped = true;
		playbackState = PLAYSTATE_STOPPED;
		synchronized (eventLock) {
			markerReached = false;
		}
		AudioManager.playerStopped(this);
		tryToDisableNativeRoutingCallback();
	}

	public void flush() {
		if (state != STATE_INITIALIZED || mode == MODE_STATIC || playbackState == PLAYSTATE_PLAYING)
			return;
		native_flush(true);
		playbackHeadPosition = 0;
		flushed = true;
		synchronized (eventLock) {
			markerPosition = 0;
			markerReached = false;
			updatePeriod = 0;
		}
	}

	public void release() {
		tryToDisableNativeRoutingCallback();
		AudioManager.playerStopped(this);
		if (state != STATE_UNINITIALIZED) {
			playbackState = PLAYSTATE_STOPPED;
			native_release();
		}
		state = STATE_UNINITIALIZED;
	}

	@Override
	protected void finalize() {
		if (state == STATE_UNINITIALIZED && pcm_handle == 0)
			return;
		tryToDisableNativeRoutingCallback();
		native_release();
	}

	public int getState() {
		return state;
	}

	@Deprecated
	protected void setState(int state) {
		this.state = state;
	}

	private static boolean isValidWriteMode(int writeMode) {
		return writeMode == WRITE_BLOCKING || writeMode == WRITE_NON_BLOCKING;
	}

	private boolean waitForSpace(boolean blocking, int done, int frames) {
		if (!blocking || done >= frames || playbackState != PLAYSTATE_PLAYING)
			return false;
		try {
			Thread.sleep(5);
		} catch (InterruptedException e) {
			return false;
		}
		return true;
	}

	private int writeFrames(byte[] audioData, int offsetInBytes, int frames, boolean blocking) {
		int frameSize = channels * 2;
		int done = 0;
		do {
			int ret = native_write(audioData, offsetInBytes + done * frameSize, frames - done, volume);
			if (ret < 0)
				return done > 0 ? done : ret;
			if (ret > 0) {
				done += ret;
				playbackHeadPosition += ret;
			}
		} while (waitForSpace(blocking, done, frames));
		return done;
	}

	private int writeFrames(short[] audioData, int offsetInShorts, int frames, boolean blocking) {
		int done = 0;
		do {
			int ret = native_write(audioData, offsetInShorts + done * channels, frames - done, volume);
			if (ret < 0)
				return done > 0 ? done : ret;
			if (ret > 0) {
				done += ret;
				playbackHeadPosition += ret;
			}
		} while (waitForSpace(blocking, done, frames));
		return done;
	}

	private static short shortFromFloat(float sample) {
		float scaled = sample * 32768.f;
		return (short)Math.max(-32768, Math.min((int)(scaled + (scaled < 0 ? -0.5f : 0.5f)), 32767));
	}

	// The data is an array of the app, or a ByteBuffer in native order. The offset counts the samples of the track format.
	private void convert(Object data, int offset, int samples, short[] out) {
		if (data instanceof float[]) {
			float[] in = (float[])data;
			for (int i = 0; i < samples; i++)
				out[i] = shortFromFloat(in[offset + i]);
			return;
		}
		ByteBuffer in = (ByteBuffer)data;
		int start = in.position();
		switch (audioFormat) {
			case AudioFormat.ENCODING_PCM_8BIT:
				for (int i = 0; i < samples; i++)
					out[i] = (short)((in.get(start + offset + i) & 0xff) - 128 << 8);
				break;
			case AudioFormat.ENCODING_PCM_16BIT:
				for (int i = 0; i < samples; i++)
					out[i] = in.getShort(start + (offset + i) * 2);
				break;
			case AudioFormat.ENCODING_PCM_24BIT_PACKED:
				for (int i = 0; i < samples; i++)
					out[i] = in.getShort(start + (offset + i) * 3 + 1);
				break;
			case AudioFormat.ENCODING_PCM_32BIT:
				for (int i = 0; i < samples; i++)
					out[i] = in.getShort(start + (offset + i) * 4 + 2);
				break;
			case AudioFormat.ENCODING_PCM_FLOAT:
				for (int i = 0; i < samples; i++)
					out[i] = shortFromFloat(in.getFloat(start + (offset + i) * 4));
				break;
		}
	}

	private int writeConverted(Object data, int offsetInSamples, int frames, boolean blocking) {
		if (mode == MODE_STATIC)
			return writeStatic(data, offsetInSamples, frames * channels);
		short[] chunk = converted;
		converted = null;
		if (chunk == null)
			chunk = new short[CONVERT_FRAMES * channels];
		int done = 0;
		while (done < frames) {
			int count = Math.min(frames - done, CONVERT_FRAMES);
			convert(data, offsetInSamples + done * channels, count * channels, chunk);
			int ret = writeFrames(chunk, 0, count, blocking);
			if (ret < 0) {
				done = done > 0 ? done : ret;
				break;
			}
			done += ret;
			if (ret < count)
				break;
		}
		converted = chunk;
		return done;
	}

	private int writeBytes(ByteBuffer audioData, int sizeInBytes, boolean blocking) {
		int frameSize = frameSizeInBytes();
		int ret = writeConverted(audioData.order(ByteOrder.LITTLE_ENDIAN), 0, sizeInBytes / frameSize, blocking);
		return ret < 0 ? ret : ret * frameSize;
	}

	private boolean isPlainStream() {
		return mode == MODE_STREAM && audioFormat == AudioFormat.ENCODING_PCM_16BIT;
	}

	public int write(byte[] audioData, int offsetInBytes, int sizeInBytes) {
		return write(audioData, offsetInBytes, sizeInBytes, WRITE_BLOCKING);
	}

	public int write(byte[] audioData, int offsetInBytes, int sizeInBytes, int writeMode) {
		if (state == STATE_UNINITIALIZED || audioFormat == AudioFormat.ENCODING_PCM_FLOAT)
			return ERROR_INVALID_OPERATION;
		if (!isValidWriteMode(writeMode))
			return ERROR_BAD_VALUE;
		if ((audioData == null)
		    || (offsetInBytes < 0) || (sizeInBytes < 0)
		    || (offsetInBytes + sizeInBytes < 0)
		    || (offsetInBytes + sizeInBytes > audioData.length)) {
			return ERROR_BAD_VALUE;
		}
		if (!isPlainStream())
			return writeBytes(ByteBuffer.wrap(audioData, offsetInBytes, sizeInBytes), sizeInBytes, writeMode == WRITE_BLOCKING);
		int ret = writeFrames(audioData, offsetInBytes, sizeInBytes / (channels * 2), writeMode == WRITE_BLOCKING);
		return ret < 0 ? ret : ret * channels * 2;
	}

	public int write(short[] audioData, int offsetInShorts, int sizeInShorts) {
		return write(audioData, offsetInShorts, sizeInShorts, WRITE_BLOCKING);
	}

	public int write(short[] audioData, int offsetInShorts, int sizeInShorts, int writeMode) {
		if (state == STATE_UNINITIALIZED || audioFormat != AudioFormat.ENCODING_PCM_16BIT && audioFormat != AudioFormat.ENCODING_PCM_8BIT)
			return ERROR_INVALID_OPERATION;
		if (!isValidWriteMode(writeMode))
			return ERROR_BAD_VALUE;
		if ((audioData == null)
		    || (offsetInShorts < 0) || (sizeInShorts < 0)
		    || (offsetInShorts + sizeInShorts < 0)
		    || (offsetInShorts + sizeInShorts > audioData.length)) {
			return ERROR_BAD_VALUE;
		}
		if (!isPlainStream()) {
			// As on Android, a track takes the bytes of the array in its own format.
			ByteBuffer bytes = ByteBuffer.allocate(sizeInShorts * 2).order(ByteOrder.LITTLE_ENDIAN);
			bytes.asShortBuffer().put(audioData, offsetInShorts, sizeInShorts);
			int ret = writeBytes(bytes, sizeInShorts * 2, writeMode == WRITE_BLOCKING);
			return ret < 0 ? ret : ret / 2;
		}
		int ret = writeFrames(audioData, offsetInShorts, sizeInShorts / channels, writeMode == WRITE_BLOCKING);
		return ret < 0 ? ret : ret * channels;
	}

	public int write(float[] audioData, int offsetInFloats, int sizeInFloats, int writeMode) {
		if (state == STATE_UNINITIALIZED || audioFormat != AudioFormat.ENCODING_PCM_FLOAT)
			return ERROR_INVALID_OPERATION;
		if (!isValidWriteMode(writeMode))
			return ERROR_BAD_VALUE;
		if ((audioData == null)
		    || (offsetInFloats < 0) || (sizeInFloats < 0)
		    || (offsetInFloats + sizeInFloats < 0)
		    || (offsetInFloats + sizeInFloats > audioData.length)) {
			return ERROR_BAD_VALUE;
		}
		int ret = writeConverted(audioData, offsetInFloats, sizeInFloats / channels, writeMode == WRITE_BLOCKING);
		return ret < 0 ? ret : ret * channels;
	}

	public int write(ByteBuffer audioData, int sizeInBytes, int writeMode) {
		if (state == STATE_UNINITIALIZED)
			return ERROR_INVALID_OPERATION;
		if (!isValidWriteMode(writeMode))
			return ERROR_BAD_VALUE;
		if ((audioData == null) || (sizeInBytes < 0) || (sizeInBytes > audioData.remaining()))
			return ERROR_BAD_VALUE;
		int ret;
		if (!isPlainStream()) {
			ret = writeBytes(audioData.duplicate(), sizeInBytes, writeMode == WRITE_BLOCKING);
			if (ret > 0)
				audioData.position(audioData.position() + ret);
			return ret;
		}
		int frames = sizeInBytes / (channels * 2);
		if (audioData.hasArray()) {
			ret = writeFrames(audioData.array(), audioData.arrayOffset() + audioData.position(), frames, writeMode == WRITE_BLOCKING);
		} else {
			if (directCopy == null || directCopy.length < sizeInBytes)
				directCopy = new byte[sizeInBytes];
			audioData.duplicate().get(directCopy, 0, sizeInBytes);
			ret = writeFrames(directCopy, 0, frames, writeMode == WRITE_BLOCKING);
		}
		if (ret < 0)
			return ret;
		ret *= channels * 2;
		audioData.position(audioData.position() + ret);
		return ret;
	}

	public int write(ByteBuffer audioData, int sizeInBytes, int writeMode, long timestamp) {
		if (state == STATE_UNINITIALIZED)
			return ERROR_INVALID_OPERATION;
		if (!isValidWriteMode(writeMode))
			return ERROR_BAD_VALUE;
		if (mode != MODE_STREAM)
			return ERROR_INVALID_OPERATION;
		// The backend has no A/V sync header, so a HW_AV_SYNC track gets the plain PCM too.
		return write(audioData, sizeInBytes, writeMode);
	}

	public int getAudioSessionId() {
		return sessionId;
	}

	public int getSampleRate() {
		return sampleRateInHz;
	}

	public AudioAttributes getAudioAttributes() {
		if (state == STATE_UNINITIALIZED)
			throw new IllegalStateException("track not initialized");
		return attributes;
	}

	public int getAudioFormat() {
		return audioFormat;
	}

	public int getStreamType() {
		return streamType;
	}

	public int getChannelConfiguration() {
		return channelConfig;
	}

	public int getChannelCount() {
		return channels;
	}

	public AudioFormat getFormat() {
		AudioFormat.Builder builder = new AudioFormat.Builder().setSampleRate(sampleRateInHz).setEncoding(audioFormat);
		if (channelConfig != AudioFormat.CHANNEL_INVALID)
			builder.setChannelMask(channelConfig);
		if (channelIndexMask != AudioFormat.CHANNEL_INVALID)
			builder.setChannelIndexMask(channelIndexMask);
		return builder.build();
	}

	public int getBufferSizeInFrames() {
		return bufferSizeInFrames;
	}

	public int setBufferSizeInFrames(int bufferSizeInFrames) {
		if (mode == MODE_STATIC || state == STATE_UNINITIALIZED)
			return ERROR_INVALID_OPERATION;
		if (bufferSizeInFrames < 0)
			return ERROR_BAD_VALUE;
		this.bufferSizeInFrames = Math.max(Math.min(bufferSizeInFrames, capacityInFrames), Math.min(16, capacityInFrames));
		return this.bufferSizeInFrames;
	}

	public int getBufferCapacityInFrames() {
		return capacityInFrames;
	}

	@Deprecated
	protected int getNativeFrameCount() {
		return capacityInFrames;
	}

	private void checkStream() {
		if (state != STATE_INITIALIZED)
			throw new IllegalStateException("AudioTrack is not initialized");
		if (mode != MODE_STREAM)
			throw new IllegalStateException("AudioTrack must be a streaming track");
	}

	// The backend starts with the first frame, so the threshold is only a value.
	public int setStartThresholdInFrames(int startThresholdInFrames) {
		checkStream();
		if (startThresholdInFrames < 1)
			throw new IllegalArgumentException("startThresholdInFrames " + startThresholdInFrames + " must be positive");
		this.startThresholdInFrames = Math.min(startThresholdInFrames, capacityInFrames);
		return this.startThresholdInFrames;
	}

	public int getStartThresholdInFrames() {
		checkStream();
		return Math.min(startThresholdInFrames == 0 ? capacityInFrames : startThresholdInFrames, bufferSizeInFrames);
	}

	public int getPerformanceMode() {
		return (attributes.getAllFlags() & AudioAttributes.FLAG_DEEP_BUFFER) != 0 ? PERFORMANCE_MODE_POWER_SAVING : PERFORMANCE_MODE_NONE;
	}

	public PersistableBundle getMetrics() {
		PersistableBundle metrics = new PersistableBundle();
		metrics.putString(MetricsConstants.STREAMTYPE, "AUDIO_STREAM_" + streamType);
		metrics.putString(MetricsConstants.CONTENTTYPE, "AUDIO_CONTENT_TYPE_" + attributes.getContentType());
		metrics.putString(MetricsConstants.USAGE, "AUDIO_" + AudioAttributes.usageToString(attributes.getUsage()));
		metrics.putInt(MetricsConstants.SAMPLE_RATE, sampleRateInHz);
		metrics.putLong(MetricsConstants.CHANNEL_MASK, channelMask);
		metrics.putInt(MetricsConstants.FRAME_COUNT, capacityInFrames);
		return metrics;
	}

	public static float getMinVolume() {
		return 0.f;
	}

	public static float getMaxVolume() {
		return 1.f;
	}

	private static float clampGain(float gain) {
		if (Float.isNaN(gain))
			throw new IllegalArgumentException();
		return Math.max(0.f, Math.min(gain, 1.f));
	}

	public int setStereoVolume(float leftVolume, float rightVolume) {
		if (state == STATE_UNINITIALIZED)
			return ERROR_INVALID_OPERATION;
		float left = clampGain(leftVolume), right = clampGain(rightVolume);
		synchronized (volumeLock) {
			this.leftVolume = left;
			this.rightVolume = right;
			applyVolume();
		}
		return SUCCESS;
	}

	private final Object volumeLock = new Object();

	private void applyVolume() {
		float left = leftVolume * shaperVolume, right = rightVolume * shaperVolume;
		volume = (left + right) / 2;
		native_set_volume(left, right);
	}

	@Override
	public VolumeShaper createVolumeShaper(VolumeShaper.Configuration configuration) {
		return new VolumeShaper(configuration, this);
	}

	@Override
	int playerApplyVolumeShaper(VolumeShaper.Configuration configuration, VolumeShaper.Operation operation) {
		return state == STATE_UNINITIALIZED ? ERROR_NATIVE_INVALID_OPERATION : super.playerApplyVolumeShaper(configuration, operation);
	}

	@Override
	VolumeShaper.State playerGetVolumeShaperState(int id) {
		return state == STATE_UNINITIALIZED ? null : super.playerGetVolumeShaperState(id);
	}

	@Override
	long shaperFrames() {
		return getPlaybackHeadPosition() & 0xffffffffL;
	}

	@Override
	int shaperRate() {
		return getSampleRate();
	}

	@Override
	boolean shaperPlaying() {
		return playbackState == PLAYSTATE_PLAYING;
	}

	@Override
	void setShaperVolume(float volume) {
		synchronized (volumeLock) {
			if (state == STATE_UNINITIALIZED || volume == shaperVolume)
				return;
			shaperVolume = volume;
			applyVolume();
		}
	}

	public int getPlayState() {
		return playbackState;
	}

	public void pause() {
		if (state != STATE_INITIALIZED)
			throw new IllegalStateException("pause() called on uninitialized AudioTrack.");
		boolean playing = playbackState == PLAYSTATE_PLAYING;
		if (playing)
			pausedNanoTime = System.nanoTime();
		playbackState = PLAYSTATE_PAUSED;
		AudioManager.playerStopped(this);
		native_pause();
		if (playing && mode == MODE_STATIC)
			holdStatic();
	}

	public int getPlaybackHeadPosition() {
		if (state == STATE_UNINITIALIZED || stopped || flushed)
			return 0;
		if (mode == MODE_STREAM)
			return playbackHeadPosition - native_getPlaybackHeadPosition();
		synchronized (staticLock) {
			return staticHead + playbackHeadPosition - native_getPlaybackHeadPosition();
		}
	}

	public int setVolume(float volume) {
		return setStereoVolume(volume, volume);
	}

	public boolean getTimestamp(AudioTimestamp timestamp) {
		if (timestamp == null)
			throw new IllegalArgumentException();
		int position = getPlaybackHeadPosition();
		if (position == 0)
			return false;
		timestamp.framePosition = position & 0xFFFFFFFFL;
		timestamp.nanoTime = playbackState == PLAYSTATE_PLAYING ? System.nanoTime() : pausedNanoTime;
		return true;
	}

	private native int native_getPlaybackHeadPosition();
	private native int native_getUnderrunCount();
	private native void native_play();
	private native void native_pause();
	private native int native_write(byte[] audioData, int offsetInBytes, int framesToWrite, float volume);
	private native int native_write(short[] audioData, int offsetInShorts, int framesToWrite, float volume);
	private native void native_set_volume(float left, float right);
	public native void native_release();
	private native void native_flush(boolean discard);
	private native int native_apply_effects(short[] audioData, int frames);
	private static native short[] native_stretch(short[] audioData, int rate, int channels, float speed, float pitch);

	public static int getNativeOutputSampleRate(int streamType) {
		return native_get_output_sample_rate(streamType);
	}

	private static native final int native_get_output_sample_rate(int streamType);

	// nested classes
	public static final class MetricsConstants {
		private static final String PREFIX = "android.media.audiotrack.";
		public static final String STREAMTYPE = PREFIX + "streamtype";
		public static final String CONTENTTYPE = PREFIX + "type";
		public static final String USAGE = PREFIX + "usage";
		@Deprecated
		public static final String SAMPLERATE = "android.media.audiorecord.samplerate";
		@Deprecated
		public static final String CHANNELMASK = "android.media.audiorecord.channelmask";
		public static final String SAMPLE_RATE = PREFIX + "sampleRate";
		public static final String CHANNEL_MASK = PREFIX + "channelMask";
		public static final String ENCODING = PREFIX + "encoding";
		public static final String PORT_ID = PREFIX + "portId";
		public static final String FRAME_COUNT = PREFIX + "frameCount";
		public static final String ATTRIBUTES = PREFIX + "attributes";

		private MetricsConstants() {}
	}

	public static class Builder {
		private AudioAttributes mAttributes;
		private AudioFormat mFormat;
		private int mBufferSizeInBytes;
		private int mMode = MODE_STREAM;
		private int mSessionId = AudioManager.AUDIO_SESSION_ID_GENERATE;
		private int mPerformanceMode = PERFORMANCE_MODE_NONE;
		private boolean mOffload;

		public Builder() {}

		private void setFlag(int set, int clear) {
			mAttributes = new AudioAttributes.Builder(mAttributes).replaceFlags((mAttributes.getAllFlags() | set) & ~clear).build();
		}

		public AudioTrack build() {
			if (mAttributes == null)
				mAttributes = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build();
			if (mPerformanceMode == PERFORMANCE_MODE_LOW_LATENCY)
				setFlag(AudioAttributes.FLAG_LOW_LATENCY, AudioAttributes.FLAG_DEEP_BUFFER);
			else if (mPerformanceMode == PERFORMANCE_MODE_POWER_SAVING)
				setFlag(AudioAttributes.FLAG_DEEP_BUFFER, AudioAttributes.FLAG_LOW_LATENCY);
			if (mFormat == null)
				mFormat = new AudioFormat.Builder().setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_DEFAULT).build();
			if (mOffload)
				throw new UnsupportedOperationException("Cannot create AudioTrack, offload format / attributes not supported");
			if (mMode == MODE_STREAM && mBufferSizeInBytes == 0) {
				int encoding = mFormat.getEncoding();
				mBufferSizeInBytes = mFormat.getChannelCount() * (AudioFormat.isEncodingLinearFrames(encoding) ? AudioFormat.getBytesPerSample(encoding) : 1);
			}
			try {
				AudioTrack track = new AudioTrack(mAttributes, mFormat, mBufferSizeInBytes, mMode, mSessionId);
				if (track.getState() == STATE_UNINITIALIZED)
					throw new UnsupportedOperationException("Cannot create AudioTrack");
				return track;
			} catch (IllegalArgumentException e) {
				throw new UnsupportedOperationException(e.getMessage());
			}
		}

		public Builder setAudioAttributes(AudioAttributes attributes) {
			if (attributes == null)
				throw new IllegalArgumentException("Illegal null AudioAttributes argument");
			mAttributes = attributes;
			return this;
		}

		public Builder setAudioFormat(AudioFormat format) {
			if (format == null)
				throw new IllegalArgumentException("Illegal null AudioFormat argument");
			mFormat = format;
			return this;
		}

		public Builder setBufferSizeInBytes(int bufferSizeInBytes) {
			if (bufferSizeInBytes <= 0)
				throw new IllegalArgumentException("Invalid buffer size " + bufferSizeInBytes);
			mBufferSizeInBytes = bufferSizeInBytes;
			return this;
		}

		public Builder setEncapsulationMode(int encapsulationMode) {
			if (encapsulationMode < ENCAPSULATION_MODE_NONE || encapsulationMode > ENCAPSULATION_MODE_HANDLE)
				throw new IllegalArgumentException("Invalid encapsulation mode " + encapsulationMode);
			return this;
		}

		public Builder setTransferMode(int mode) {
			if (mode != MODE_STREAM && mode != MODE_STATIC)
				throw new IllegalArgumentException("Invalid transfer mode " + mode);
			mMode = mode;
			return this;
		}

		public Builder setPerformanceMode(int performanceMode) {
			if (performanceMode < PERFORMANCE_MODE_NONE || performanceMode > PERFORMANCE_MODE_POWER_SAVING)
				throw new IllegalArgumentException("Invalid performance mode " + performanceMode);
			mPerformanceMode = performanceMode;
			return this;
		}

		public Builder setSessionId(int sessionId) {
			if (sessionId != AudioManager.AUDIO_SESSION_ID_GENERATE && sessionId < 1)
				throw new IllegalArgumentException("Invalid audio session ID " + sessionId);
			mSessionId = sessionId;
			return this;
		}

		public Builder setOffloadedPlayback(boolean offload) {
			mOffload = offload;
			return this;
		}
	}

	private static final float TIMESTRETCH_SPEED_MIN = 0.01f;
	private static final float TIMESTRETCH_SPEED_MAX = 20.0f;
	private static final float TIMESTRETCH_SONIC_SPEED_MIN = 0.1f;
	private static final float TIMESTRETCH_SONIC_SPEED_MAX = 6.0f;
	private static final float TIMESTRETCH_PITCH_MIN = 0.25f;
	private static final float TIMESTRETCH_PITCH_MAX = 4.0f;
	private static final float TIMESTRETCH_MIN_DELTA = 0.0001f;
	private static final long RESAMPLER_DOWN_RATIO_MAX = 256;
	private static final long RESAMPLER_UP_RATIO_MAX = 65536;

	private float rateSpeed = 1.0f;
	private float ratePitch = 1.0f;
	private int playbackRate = 0;
	private int rateFallbackMode = PlaybackParams.AUDIO_FALLBACK_MODE_FAIL;
	private int rateStretchMode = PlaybackParams.AUDIO_STRETCH_MODE_DEFAULT;

	private native boolean native_set_playback_params(float speed, float pitch);

	private static boolean isPlaybackRateValid(float speed, float pitch, int fallbackMode, int stretchMode) {
		if (fallbackMode == PlaybackParams.AUDIO_FALLBACK_MODE_FAIL
		    && (stretchMode == PlaybackParams.AUDIO_STRETCH_MODE_VOICE || stretchMode == PlaybackParams.AUDIO_STRETCH_MODE_DEFAULT))
			return speed >= TIMESTRETCH_SONIC_SPEED_MIN && speed <= TIMESTRETCH_SONIC_SPEED_MAX
			    && pitch >= TIMESTRETCH_PITCH_MIN && pitch <= TIMESTRETCH_PITCH_MAX;
		return speed >= TIMESTRETCH_SPEED_MIN && speed <= TIMESTRETCH_SPEED_MAX
		    && pitch >= TIMESTRETCH_PITCH_MIN && pitch <= TIMESTRETCH_PITCH_MAX;
	}

	// As AudioTrack::setPlaybackRate: the pitch changes the sample rate, and the time stretcher does the rest of the speed.
	private boolean setPlaybackRate(float speed, float pitch, int fallbackMode, int stretchMode) {
		if (Math.abs(speed - rateSpeed) < TIMESTRETCH_MIN_DELTA && Math.abs(pitch - ratePitch) < TIMESTRETCH_MIN_DELTA
		    && fallbackMode == rateFallbackMode && stretchMode == rateStretchMode)
			return true;
		long effectiveRate = (long)(sampleRateInHz * pitch + 0.5);
		float effectiveSpeed = speed / pitch;
		if (!isPlaybackRateValid(effectiveSpeed, 1.0f, fallbackMode, stretchMode))
			return false;
		if (mode == MODE_STREAM) {
			if (capacityInFrames < minFrameCount(effectiveRate) * effectiveSpeed)
				return false;
		}
		if (effectiveRate > sampleRateInHz * RESAMPLER_DOWN_RATIO_MAX || effectiveRate * RESAMPLER_UP_RATIO_MAX < sampleRateInHz)
			return false;
		if (!setNativeRate(playbackRate, speed, pitch))
			return false;
		rateSpeed = speed;
		ratePitch = pitch;
		rateFallbackMode = fallbackMode;
		rateStretchMode = stretchMode;
		return true;
	}

	// The sample rate changes the speed and the pitch, and the parameters of setPlaybackParams stay as they are.
	private boolean setNativeRate(int rate, float speed, float pitch) {
		float ratio = rate == 0 ? 1.0f : (float)rate / sampleRateInHz;
		return native_set_playback_params(speed * ratio, pitch * ratio);
	}

	public int setPlaybackRate(int sampleRateInHz) {
		if (state == STATE_UNINITIALIZED)
			return ERROR_INVALID_OPERATION;
		if (sampleRateInHz <= 0 || sampleRateInHz > this.sampleRateInHz * RESAMPLER_DOWN_RATIO_MAX)
			return ERROR_BAD_VALUE;
		if (!setNativeRate(sampleRateInHz, rateSpeed, ratePitch))
			return ERROR_INVALID_OPERATION;
		playbackRate = sampleRateInHz;
		return SUCCESS;
	}

	public int getPlaybackRate() {
		return playbackRate == 0 ? sampleRateInHz : playbackRate;
	}

	public void setPlaybackParams(PlaybackParams params) {
		if (params == null)
			throw new IllegalArgumentException("params is null");
		if (state == STATE_UNINITIALIZED)
			throw new IllegalStateException("AudioTrack not initialized");
		if (params.set == 0)
			return;
		float speed = (params.set & PlaybackParams.SET_SPEED) != 0 ? params.speed : rateSpeed;
		float pitch = (params.set & PlaybackParams.SET_PITCH) != 0 ? params.pitch : ratePitch;
		int fallbackMode = (params.set & PlaybackParams.SET_AUDIO_FALLBACK_MODE) != 0 ? params.audioFallbackMode : rateFallbackMode;
		int stretchMode = (params.set & PlaybackParams.SET_AUDIO_STRETCH_MODE) != 0 ? params.audioStretchMode : rateStretchMode;
		if (!setPlaybackRate(speed, pitch, fallbackMode, stretchMode))
			throw new IllegalArgumentException("arguments out of range");
	}

	public PlaybackParams getPlaybackParams() {
		if (state == STATE_UNINITIALIZED)
			throw new IllegalStateException("AudioTrack not initialized");
		return new PlaybackParams().setSpeed(rateSpeed).setPitch(ratePitch).setAudioFallbackMode(rateFallbackMode).setAudioStretchMode(rateStretchMode);
	}

	public static boolean isDirectPlaybackSupported(AudioFormat format, AudioAttributes attributes) {
		if (format == null) {
			throw new IllegalArgumentException("Illegal null AudioFormat argument");
		}
		if (attributes == null) {
			throw new IllegalArgumentException("Illegal null AudioAttributes argument");
		}
		// an AudioTrack takes only PCM; AC3 and E-AC3 play through the TV decoders of MediaCodecList
		return false;
	}

	private AudioDeviceInfo mPreferredDevice = null;

	@Override
	public boolean setPreferredDevice(AudioDeviceInfo deviceInfo) {
		if (deviceInfo != null && !deviceInfo.isSink())
			return false;
		int preferredDeviceId = deviceInfo != null ? deviceInfo.getId() : 0;
		boolean status = setOutputDevice(preferredDeviceId);
		if (status == true) {
			synchronized (this) {
				mPreferredDevice = deviceInfo;
			}
		}
		return status;
	}

	@Override
	public AudioDeviceInfo getPreferredDevice() {
		synchronized (this) {
			return mPreferredDevice;
		}
	}

	@Override
	public AudioDeviceInfo getRoutedDevice() {
		int deviceId = getRoutedDeviceId();
		if (deviceId == 0)
			return null;
		return AudioManager.getDeviceForPortId(deviceId, AudioManager.GET_DEVICES_OUTPUTS);
	}

	// The backend plays every track on the one output of AudioManager, so a selection does not move the track.
	private boolean setOutputDevice(int deviceId) {
		return pcm_handle != 0;
	}

	private int getRoutedDeviceId() {
		if (pcm_handle == 0)
			return 0;
		AudioDeviceInfo[] outputs = AudioManager.getDevicesStatic(AudioManager.GET_DEVICES_OUTPUTS);
		return outputs.length > 0 ? outputs[0].getId() : 0;
	}

	private void enableDeviceCallback() {
		deviceCallbackEnabled = pcm_handle != 0;
	}

	private void disableDeviceCallback() {
		deviceCallbackEnabled = false;
	}

	private void onClientStarted() {
		boolean enabled;
		synchronized (mRoutingChangeListeners) {
			enabled = deviceCallbackEnabled;
		}
		if (enabled)
			broadcastRoutingChange();
	}

	private void tryToDisableNativeRoutingCallback() {
		synchronized (mRoutingChangeListeners) {
			if (mEnableSelfRoutingMonitor) {
				mEnableSelfRoutingMonitor = false;
				testDisableNativeRoutingCallbacksLocked();
			}
		}
	}

	private boolean testEnableNativeRoutingCallbacksLocked() {
		if (mRoutingChangeListeners.size() == 0 && !mEnableSelfRoutingMonitor) {
			enableDeviceCallback();
			return true;
		}
		return false;
	}

	private void testDisableNativeRoutingCallbacksLocked() {
		if (mRoutingChangeListeners.size() == 0 && !mEnableSelfRoutingMonitor)
			disableDeviceCallback();
	}

	private ArrayMap<AudioRouting.OnRoutingChangedListener, NativeRoutingEventHandlerDelegate> mRoutingChangeListeners = new ArrayMap<>();

	private boolean mEnableSelfRoutingMonitor;

	@Override
	public void addOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener listener, Handler handler) {
		synchronized (mRoutingChangeListeners) {
			if (listener != null && !mRoutingChangeListeners.containsKey(listener)) {
				mEnableSelfRoutingMonitor = testEnableNativeRoutingCallbacksLocked();
				mRoutingChangeListeners.put(listener, new NativeRoutingEventHandlerDelegate(this, listener, handler != null ? handler : new Handler(mInitializationLooper)));
				watchRouting(this, true);
			}
		}
	}

	@Override
	public void removeOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener listener) {
		synchronized (mRoutingChangeListeners) {
			if (mRoutingChangeListeners.containsKey(listener)) {
				mRoutingChangeListeners.remove(listener);
				if (mRoutingChangeListeners.isEmpty())
					watchRouting(this, false);
			}
			testDisableNativeRoutingCallbacksLocked();
		}
	}

	@Deprecated
	public interface OnRoutingChangedListener extends AudioRouting.OnRoutingChangedListener {
		public void onRoutingChanged(AudioTrack audioTrack);

		@Override
		default public void onRoutingChanged(AudioRouting router) {
			if (router instanceof AudioTrack) {
				onRoutingChanged((AudioTrack)router);
			}
		}
	}

	@Deprecated
	public void addOnRoutingChangedListener(OnRoutingChangedListener listener, android.os.Handler handler) {
		addOnRoutingChangedListener((AudioRouting.OnRoutingChangedListener)listener, handler);
	}

	@Deprecated
	public void removeOnRoutingChangedListener(OnRoutingChangedListener listener) {
		removeOnRoutingChangedListener((AudioRouting.OnRoutingChangedListener)listener);
	}

	// The tracks with routing listeners. AudioManager calls outputChanged when its first output changes.
	private static final ArrayList<WeakReference<AudioTrack>> routed = new ArrayList<WeakReference<AudioTrack>>();

	private static void watchRouting(AudioTrack track, boolean on) {
		synchronized (routed) {
			for (int i = routed.size() - 1; i >= 0; i--) {
				AudioTrack other = routed.get(i).get();
				if (other == null || other == track)
					routed.remove(i);
			}
			if (on)
				routed.add(new WeakReference<AudioTrack>(track));
		}
		if (on)
			AudioManager.watchRouting();
	}

	static void outputChanged() {
		AudioTrackRoutingProxy.outputChanged();
		ArrayList<AudioTrack> tracks = new ArrayList<AudioTrack>();
		synchronized (routed) {
			for (WeakReference<AudioTrack> reference : routed) {
				AudioTrack track = reference.get();
				if (track != null)
					tracks.add(track);
			}
		}
		for (AudioTrack track : tracks) {
			if (track.pcm_handle != 0)
				track.broadcastRoutingChange();
		}
	}

	private void broadcastRoutingChange() {
		synchronized (mRoutingChangeListeners) {
			for (NativeRoutingEventHandlerDelegate delegate : mRoutingChangeListeners.values()) {
				delegate.notifyClient();
			}
		}
	}

	public void setLogSessionId(LogSessionId logSessionId) {
		Objects.requireNonNull(logSessionId);
		if (state == STATE_UNINITIALIZED)
			throw new IllegalStateException("track not initialized");
		mLogSessionId = logSessionId;
	}

	public LogSessionId getLogSessionId() {
		return mLogSessionId;
	}

	public void setOffloadDelayPadding(int delayInFrames, int paddingInFrames) {
		if (paddingInFrames < 0)
			throw new IllegalArgumentException("Illegal negative padding");
		if (delayInFrames < 0)
			throw new IllegalArgumentException("Illegal negative delay");
		throw new IllegalStateException("Illegal use of delay/padding on non-offloaded track");
	}

	public int getOffloadDelay() {
		throw new IllegalStateException("Illegal query of delay on non-offloaded track");
	}

	public int getOffloadPadding() {
		throw new IllegalStateException("Illegal query of padding on non-offloaded track");
	}

	public void setOffloadEndOfStream() {
		throw new IllegalStateException("EOS not supported on non-offloaded track");
	}

	public boolean isOffloadedPlayback() {
		return false;
	}

	public int getUnderrunCount() {
		return native_getUnderrunCount();
	}

	public int attachAuxEffect(int effectId) {
		return state == STATE_UNINITIALIZED ? ERROR_INVALID_OPERATION : SUCCESS;
	}

	public int setAuxEffectSendLevel(float level) {
		if (state == STATE_UNINITIALIZED)
			return ERROR_INVALID_OPERATION;
		clampGain(level);
		return SUCCESS;
	}

	public int setPresentation(AudioPresentation presentation) {
		if (presentation == null)
			throw new IllegalArgumentException("audio presentation is null");
		return ERROR_INVALID_OPERATION;
	}

	// The output has no audio description and no dual mono control, so it refuses them as an Android device without them does.
	public boolean setAudioDescriptionMixLeveldB(float level) {
		if (Float.isNaN(level) || level > MAX_AUDIO_DESCRIPTION_MIX_LEVEL)
			throw new IllegalArgumentException("level is out of range" + level);
		return false;
	}

	public float getAudioDescriptionMixLeveldB() {
		return Float.NEGATIVE_INFINITY;
	}

	public boolean setDualMonoMode(int dualMonoMode) {
		if (dualMonoMode < DUAL_MONO_MODE_OFF || dualMonoMode > DUAL_MONO_MODE_RR)
			throw new IllegalArgumentException("Invalid Dual Mono mode " + dualMonoMode);
		return false;
	}

	public int getDualMonoMode() {
		return DUAL_MONO_MODE_OFF;
	}

	// Only a compressed track changes its codec format, so the listeners get no call.
	public void addOnCodecFormatChangedListener(Executor executor, OnCodecFormatChangedListener listener) {
		Objects.requireNonNull(listener);
		Objects.requireNonNull(executor);
	}

	public void removeOnCodecFormatChangedListener(OnCodecFormatChangedListener listener) {
		Objects.requireNonNull(listener);
	}

	public abstract static class StreamEventCallback {
		public void onTearDown(AudioTrack track) {}

		public void onPresentationEnded(AudioTrack track) {}

		public void onDataRequest(AudioTrack track, int sizeInFrames) {}
	}

	public void registerStreamEventCallback(Executor executor, StreamEventCallback eventCallback) {
		if (eventCallback == null)
			throw new IllegalArgumentException("Illegal null StreamEventCallback");
		throw new IllegalStateException("Cannot register StreamEventCallback on non-offloaded AudioTrack");
	}

	public void unregisterStreamEventCallback(StreamEventCallback eventCallback) {
		if (eventCallback == null)
			throw new IllegalArgumentException("Illegal null StreamEventCallback");
		throw new IllegalStateException("No StreamEventCallback on non-offloaded AudioTrack");
	}
}
