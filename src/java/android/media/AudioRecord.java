package android.media;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.os.SystemClock;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

// The microphone of the TV through Tizen audio_in. Without an input for the format, the state is STATE_UNINITIALIZED, as on
// an Android device without a microphone. A read blocks until it fills the request, also with READ_NON_BLOCKING.
public class AudioRecord implements AudioRouting, AudioRecordingMonitor {

	public static final int STATE_UNINITIALIZED = 0;
	public static final int STATE_INITIALIZED = 1;

	public static final int RECORDSTATE_STOPPED = 1;
	public static final int RECORDSTATE_RECORDING = 3;

	public static final int SUCCESS = 0;
	public static final int ERROR = -1;
	public static final int ERROR_BAD_VALUE = -2;
	public static final int ERROR_INVALID_OPERATION = -3;
	public static final int ERROR_DEAD_OBJECT = -6;

	public static final int READ_BLOCKING = 0;
	public static final int READ_NON_BLOCKING = 1;

	private static final int DEFAULT_SAMPLE_RATE = 48000;

	private long handle;
	private final int audioSource;
	private final int sampleRateInHz;
	private final int channelConfig;
	private final int channels;
	private final int encoding;
	private final int bufferSizeInBytes;
	private final int sessionId;
	private final boolean privacySensitive;
	private int state = STATE_UNINITIALIZED;
	private int recordingState = RECORDSTATE_STOPPED;

	private static native int native_min_buffer_size(int rate, int channels);
	private static native long native_open(int rate, int channels);
	private static native int native_record(long handle, boolean record);
	private static native void native_release(long handle);
	private static native int native_read_shorts(long handle, short[] data, int offset, int samples);
	private static native int native_read_bytes(long handle, byte[] data, int offset, int bytes, int encoding);
	private static native int native_read_floats(long handle, float[] data, int offset, int samples);

	public AudioRecord(int audioSource, int sampleRateInHz, int channelConfig, int audioFormat, int bufferSizeInBytes) {
		this(audioSource, sampleRateInHz, channelConfig, audioFormat, bufferSizeInBytes, AudioManager.AUDIO_SESSION_ID_GENERATE, isPrivateSource(audioSource));
	}

	private AudioRecord(int audioSource, int sampleRateInHz, int channelConfig, int audioFormat, int bufferSizeInBytes, int sessionId, boolean privacySensitive) {
		int channels = channelCount(channelConfig);
		if (channels == 0)
			throw new IllegalArgumentException("Unsupported channel configuration.");
		int encoding = pcmEncoding(audioFormat);
		if (encoding == AudioFormat.ENCODING_INVALID)
			throw new IllegalArgumentException("Unsupported sample encoding " + audioFormat + ". Should be ENCODING_PCM_8BIT, ENCODING_PCM_16BIT or ENCODING_PCM_FLOAT.");
		if (sampleRateInHz < 4000 || sampleRateInHz > 192000)
			throw new IllegalArgumentException(sampleRateInHz + "Hz is not a supported sample rate.");
		int frameBytes = channels * AudioFormat.getBytesPerSample(encoding);
		if (bufferSizeInBytes <= 0 || bufferSizeInBytes % frameBytes != 0)
			throw new IllegalArgumentException("Invalid audio buffer size " + bufferSizeInBytes + " (frame size " + frameBytes + ")");
		this.sessionId = sessionId == AudioManager.AUDIO_SESSION_ID_GENERATE ? AudioManager.newAudioSessionId() : sessionId;
		this.privacySensitive = privacySensitive;
		Looper looper = Looper.myLooper();
		initializationLooper = looper != null ? looper : Looper.getMainLooper();
		this.audioSource = audioSource;
		this.sampleRateInHz = sampleRateInHz;
		this.channelConfig = channelConfig;
		this.channels = channels;
		this.encoding = encoding;
		this.bufferSizeInBytes = bufferSizeInBytes;
		handle = native_open(sampleRateInHz, channels);
		if (handle != 0)
			state = STATE_INITIALIZED;
	}

	private static int channelCount(int channelConfig) {
		switch (channelConfig) {
			case AudioFormat.CHANNEL_IN_DEFAULT:
			case AudioFormat.CHANNEL_CONFIGURATION_MONO:
			case AudioFormat.CHANNEL_IN_MONO:
			case AudioFormat.CHANNEL_IN_BACK:
				return 1;
			case AudioFormat.CHANNEL_CONFIGURATION_STEREO:
			case AudioFormat.CHANNEL_IN_STEREO:
			case AudioFormat.CHANNEL_IN_FRONT | AudioFormat.CHANNEL_IN_BACK:
				return 2;
			default:
				return 0;
		}
	}

	private static int pcmEncoding(int audioFormat) {
		switch (audioFormat) {
			case AudioFormat.ENCODING_DEFAULT:
			case AudioFormat.ENCODING_PCM_16BIT:
				return AudioFormat.ENCODING_PCM_16BIT;
			case AudioFormat.ENCODING_PCM_8BIT:
			case AudioFormat.ENCODING_PCM_FLOAT:
				return audioFormat;
			default:
				return AudioFormat.ENCODING_INVALID;
		}
	}

	public static int getMinBufferSize(int sampleRateInHz, int channelConfig, int audioFormat) {
		int channels = channelCount(channelConfig);
		int encoding = pcmEncoding(audioFormat);
		if (channels == 0 || encoding == AudioFormat.ENCODING_INVALID || sampleRateInHz < 4000 || sampleRateInHz > 192000)
			return ERROR_BAD_VALUE;
		int bytes = native_min_buffer_size(sampleRateInHz, channels);
		if (bytes <= 0)
			return ERROR;
		return bytes / 2 * AudioFormat.getBytesPerSample(encoding);
	}

	public int getSampleRate() {
		return sampleRateInHz;
	}

	public int getAudioSource() {
		return audioSource;
	}

	public int getAudioFormat() {
		return encoding;
	}

	public int getChannelConfiguration() {
		return channelConfig;
	}

	public int getChannelCount() {
		return channels;
	}

	public AudioFormat getFormat() {
		return new AudioFormat.Builder().setSampleRate(sampleRateInHz).setChannelMask(channels == 1 ? AudioFormat.CHANNEL_IN_MONO : AudioFormat.CHANNEL_IN_STEREO).setEncoding(encoding).build();
	}

	public int getBufferSizeInFrames() {
		return bufferSizeInBytes / (channels * AudioFormat.getBytesPerSample(encoding));
	}

	public int getAudioSessionId() {
		return sessionId;
	}

	public int getState() {
		return state;
	}

	public int getRecordingState() {
		return recordingState;
	}

	// The input that Tizen records from is not known, so this gives the first input of AudioManager.
	public AudioDeviceInfo getRoutedDevice() {
		if (recordingState != RECORDSTATE_RECORDING)
			return null;
		AudioDeviceInfo[] inputs = AudioManager.getDevicesStatic(AudioManager.GET_DEVICES_INPUTS);
		return inputs.length > 0 ? inputs[0] : null;
	}

	public boolean setPreferredDevice(AudioDeviceInfo deviceInfo) {
		return false;
	}

	public AudioDeviceInfo getPreferredDevice() {
		return null;
	}

	// Tizen does not report a change of the input, so the listeners get no call.
	public void addOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener listener, Handler handler) {}

	public void removeOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener listener) {}

	@Deprecated
	public interface OnRoutingChangedListener extends AudioRouting.OnRoutingChangedListener {
		void onRoutingChanged(AudioRecord audioRecord);

		@Override
		default void onRoutingChanged(AudioRouting router) {
			if (router instanceof AudioRecord)
				onRoutingChanged((AudioRecord)router);
		}
	}

	@Deprecated
	public void addOnRoutingChangedListener(OnRoutingChangedListener listener, Handler handler) {}

	@Deprecated
	public void removeOnRoutingChangedListener(OnRoutingChangedListener listener) {}

	public List<MicrophoneInfo> getActiveMicrophones() throws java.io.IOException {
		AudioDeviceInfo device = getRoutedDevice();
		ArrayList<MicrophoneInfo> microphones = new ArrayList<MicrophoneInfo>();
		if (device != null)
			microphones.add(AudioManager.microphoneInfoFromAudioDeviceInfo(device));
		return microphones;
	}

	AudioRecordingConfiguration configuration() {
		AudioFormat format = getFormat();
		android.app.Application app = android.app.ActivityThread.currentApplication();
		return new AudioRecordingConfiguration(android.os.Process.myUid(), getAudioSessionId(), audioSource, format, format,
		                                       app == null ? "" : app.getPackageName(), getRoutedDevice(), AudioManager.microphoneMuted());
	}

	@Override
	public AudioRecordingConfiguration getActiveRecordingConfiguration() {
		return recordingState == RECORDSTATE_RECORDING ? configuration() : null;
	}

	private final Map<AudioManager.AudioRecordingCallback, AudioManager.AudioRecordingCallback> recordingCallbacks =
	    new java.util.HashMap<AudioManager.AudioRecordingCallback, AudioManager.AudioRecordingCallback>();

	// As in Android 12, the callback of one recorder gets only the configuration of this recorder.
	@Override
	public void registerAudioRecordingCallback(final Executor executor, final AudioManager.AudioRecordingCallback cb) {
		if (cb == null)
			throw new IllegalArgumentException("Illegal null AudioRecordingCallback");
		if (executor == null)
			throw new IllegalArgumentException("Illegal null Executor");
		AudioManager.AudioRecordingCallback filter = new AudioManager.AudioRecordingCallback() {
			@Override
			public void onRecordingConfigChanged(List<AudioRecordingConfiguration> configs) {
				final List<AudioRecordingConfiguration> own = new ArrayList<AudioRecordingConfiguration>();
				for (AudioRecordingConfiguration config : configs) {
					if (config.getClientAudioSessionId() == getAudioSessionId())
						own.add(config);
				}
				executor.execute(() -> cb.onRecordingConfigChanged(own));
			}
		};
		synchronized (recordingCallbacks) {
			if (recordingCallbacks.containsKey(cb))
				throw new IllegalArgumentException("AudioRecordingCallback already registered");
			recordingCallbacks.put(cb, filter);
		}
		new AudioManager().registerAudioRecordingCallback(filter, new Handler(Looper.getMainLooper()));
	}

	@Override
	public void unregisterAudioRecordingCallback(AudioManager.AudioRecordingCallback cb) {
		if (cb == null)
			throw new IllegalArgumentException("Illegal null AudioRecordingCallback argument");
		AudioManager.AudioRecordingCallback filter;
		synchronized (recordingCallbacks) {
			filter = recordingCallbacks.remove(cb);
		}
		if (filter == null)
			throw new IllegalArgumentException("AudioRecordingCallback was not registered");
		new AudioManager().unregisterAudioRecordingCallback(filter);
	}

	private static boolean isPrivateSource(int audioSource) {
		return audioSource == MediaRecorder.AudioSource.VOICE_COMMUNICATION || audioSource == MediaRecorder.AudioSource.CAMCORDER;
	}

	public boolean isPrivacySensitive() {
		return privacySensitive;
	}

	public PersistableBundle getMetrics() {
		PersistableBundle metrics = new PersistableBundle();
		metrics.putString(MetricsConstants.ENCODING, encoding == AudioFormat.ENCODING_PCM_8BIT ? "AUDIO_FORMAT_PCM_8_BIT" : encoding == AudioFormat.ENCODING_PCM_FLOAT ? "AUDIO_FORMAT_PCM_FLOAT" : "AUDIO_FORMAT_PCM_16_BIT");
		metrics.putString(MetricsConstants.SOURCE, "AUDIO_SOURCE_" + MediaRecorder.toLogFriendlyAudioSource(audioSource));
		metrics.putInt(MetricsConstants.LATENCY, 0);
		metrics.putInt(MetricsConstants.SAMPLERATE, sampleRateInHz);
		metrics.putInt(MetricsConstants.CHANNELS, channels);
		metrics.putLong(MetricsConstants.CHANNEL_MASK, channels == 1 ? AudioFormat.CHANNEL_IN_MONO : AudioFormat.CHANNEL_IN_STEREO);
		metrics.putInt(MetricsConstants.PORT_ID, sessionId);
		metrics.putInt(MetricsConstants.FRAME_COUNT, getBufferSizeInFrames());
		metrics.putString(MetricsConstants.ATTRIBUTES, "");
		synchronized (positionLock) {
			long nanos = recordedNanos + (startNanos != 0 ? SystemClock.elapsedRealtimeNanos() - startNanos : 0);
			metrics.putDouble(MetricsConstants.DURATION_MS, nanos * 1e-6);
			metrics.putLong(MetricsConstants.START_COUNT, startCount);
		}
		return metrics;
	}

	public static final class MetricsConstants {
		private static final String PREFIX = "android.media.audiorecord.";
		public static final String ENCODING = PREFIX + "encoding";
		public static final String SOURCE = PREFIX + "source";
		@Deprecated
		public static final String LATENCY = PREFIX + "latency";
		public static final String SAMPLERATE = PREFIX + "samplerate";
		public static final String CHANNELS = PREFIX + "channels";
		public static final String CHANNEL_MASK = PREFIX + "channelMask";
		public static final String PORT_ID = PREFIX + "portId";
		public static final String FRAME_COUNT = PREFIX + "frameCount";
		public static final String ATTRIBUTES = PREFIX + "attributes";
		public static final String DURATION_MS = PREFIX + "durationMs";
		public static final String START_COUNT = PREFIX + "startCount";

		private MetricsConstants() {}
	}

	// Tizen gives no capture time.
	public int getTimestamp(AudioTimestamp outTimestamp, int timebase) {
		if (outTimestamp == null || (timebase != AudioTimestamp.TIMEBASE_BOOTTIME && timebase != AudioTimestamp.TIMEBASE_MONOTONIC))
			throw new IllegalArgumentException();
		return ERROR_INVALID_OPERATION;
	}

	private android.media.metrics.LogSessionId logSessionId = android.media.metrics.LogSessionId.LOG_SESSION_ID_NONE;

	public void setLogSessionId(android.media.metrics.LogSessionId id) {
		logSessionId = java.util.Objects.requireNonNull(id);
	}

	public android.media.metrics.LogSessionId getLogSessionId() {
		return logSessionId;
	}

	public boolean setPreferredMicrophoneDirection(int direction) {
		return false;
	}

	public boolean setPreferredMicrophoneFieldDimension(float zoom) {
		return false;
	}

	public void startRecording() {
		long handle = handle();
		if (state != STATE_INITIALIZED)
			throw new IllegalStateException("startRecording() called on an uninitialized AudioRecord.");
		if (native_record(handle, true) == 0) {
			if (recordingState != RECORDSTATE_RECORDING)
				positionStarted();
			recordingState = RECORDSTATE_RECORDING;
			AudioManager.recorderActive(this, true);
		}
	}

	// The recording starts at once, without a wait for the playback that the event names.
	public void startRecording(MediaSyncEvent syncEvent) {
		if (state != STATE_INITIALIZED)
			throw new IllegalStateException("startRecording() called on an uninitialized AudioRecord.");
		java.util.Objects.requireNonNull(syncEvent);
		startRecording();
	}

	public void stop() {
		long handle = handle();
		if (state != STATE_INITIALIZED)
			throw new IllegalStateException("stop() called on an uninitialized AudioRecord.");
		native_record(handle, false);
		recordingState = RECORDSTATE_STOPPED;
		positionStopped();
		AudioManager.recorderActive(this, false);
	}

	public void release() {
		long handle;
		synchronized (this) {
			handle = this.handle;
			this.handle = 0;
		}
		if (handle != 0)
			native_release(handle);
		state = STATE_UNINITIALIZED;
		recordingState = RECORDSTATE_STOPPED;
		positionStopped();
		AudioManager.recorderActive(this, false);
	}

	private synchronized long handle() {
		return handle;
	}

	private static boolean badRange(int length, int offset, int size) {
		return offset < 0 || size < 0 || offset + size < 0 || offset + size > length;
	}

	private long readHandle() {
		long handle = handle();
		return state == STATE_INITIALIZED && recordingState == RECORDSTATE_RECORDING ? handle : 0;
	}

	public int read(byte[] audioData, int offsetInBytes, int sizeInBytes) {
		return read(audioData, offsetInBytes, sizeInBytes, READ_BLOCKING);
	}

	public int read(byte[] audioData, int offsetInBytes, int sizeInBytes, int readMode) {
		if (state != STATE_INITIALIZED || encoding == AudioFormat.ENCODING_PCM_FLOAT)
			return ERROR_INVALID_OPERATION;
		if (audioData == null || badRange(audioData.length, offsetInBytes, sizeInBytes) || (readMode != READ_BLOCKING && readMode != READ_NON_BLOCKING))
			return ERROR_BAD_VALUE;
		long handle = readHandle();
		if (handle == 0)
			return ERROR_INVALID_OPERATION;
		int read = native_read_bytes(handle, audioData, offsetInBytes, sizeInBytes, encoding);
		if (read > 0 && AudioManager.microphoneMuted())
			Arrays.fill(audioData, offsetInBytes, offsetInBytes + read, (byte)(encoding == AudioFormat.ENCODING_PCM_8BIT ? 0x80 : 0));
		return read;
	}

	public int read(short[] audioData, int offsetInShorts, int sizeInShorts) {
		return read(audioData, offsetInShorts, sizeInShorts, READ_BLOCKING);
	}

	public int read(short[] audioData, int offsetInShorts, int sizeInShorts, int readMode) {
		if (state != STATE_INITIALIZED || encoding == AudioFormat.ENCODING_PCM_FLOAT)
			return ERROR_INVALID_OPERATION;
		if (audioData == null || badRange(audioData.length, offsetInShorts, sizeInShorts) || (readMode != READ_BLOCKING && readMode != READ_NON_BLOCKING))
			return ERROR_BAD_VALUE;
		long handle = readHandle();
		if (handle == 0)
			return ERROR_INVALID_OPERATION;
		int read = native_read_shorts(handle, audioData, offsetInShorts, sizeInShorts);
		if (read > 0 && AudioManager.microphoneMuted())
			Arrays.fill(audioData, offsetInShorts, offsetInShorts + read, (short)0);
		return read;
	}

	public int read(float[] audioData, int offsetInFloats, int sizeInFloats, int readMode) {
		if (state != STATE_INITIALIZED || encoding != AudioFormat.ENCODING_PCM_FLOAT)
			return ERROR_INVALID_OPERATION;
		if (audioData == null || badRange(audioData.length, offsetInFloats, sizeInFloats) || (readMode != READ_BLOCKING && readMode != READ_NON_BLOCKING))
			return ERROR_BAD_VALUE;
		long handle = readHandle();
		if (handle == 0)
			return ERROR_INVALID_OPERATION;
		int read = native_read_floats(handle, audioData, offsetInFloats, sizeInFloats);
		if (read > 0 && AudioManager.microphoneMuted())
			Arrays.fill(audioData, offsetInFloats, offsetInFloats + read, 0f);
		return read;
	}

	public int read(ByteBuffer audioBuffer, int sizeInBytes) {
		return read(audioBuffer, sizeInBytes, READ_BLOCKING);
	}

	// Like AOSP, the data goes to the start of the buffer in native byte order, and the position does not change.
	public int read(ByteBuffer audioBuffer, int sizeInBytes, int readMode) {
		if (state != STATE_INITIALIZED)
			return ERROR_INVALID_OPERATION;
		if (audioBuffer == null || sizeInBytes < 0 || sizeInBytes > audioBuffer.capacity())
			return ERROR_BAD_VALUE;
		int read;
		byte[] data = new byte[sizeInBytes];
		if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
			float[] samples = new float[sizeInBytes / 4];
			read = read(samples, 0, samples.length, readMode);
			if (read > 0) {
				ByteBuffer.wrap(data).order(ByteOrder.nativeOrder()).asFloatBuffer().put(samples, 0, read);
				read *= 4;
			}
		} else {
			read = read(data, 0, sizeInBytes, readMode);
		}
		if (read > 0) {
			ByteBuffer target = audioBuffer.duplicate();
			target.clear();
			target.put(data, 0, read);
		}
		return read;
	}

	private final Object positionLock = new Object();
	private final Looper initializationLooper;
	private OnRecordPositionUpdateListener positionListener;
	private Handler positionHandler;
	private int marker;
	private int period;
	private boolean markerReached;
	private long periodStartFrames;
	private long periodCount;
	private long startNanos;
	private long recordedNanos;
	private long startCount;

	public void setRecordPositionUpdateListener(OnRecordPositionUpdateListener listener) {
		setRecordPositionUpdateListener(listener, null);
	}

	public void setRecordPositionUpdateListener(OnRecordPositionUpdateListener listener, Handler handler) {
		synchronized (positionLock) {
			if (positionHandler != null)
				positionHandler.removeCallbacksAndMessages(null);
			positionListener = listener;
			positionHandler = listener == null ? null : new Handler(handler != null ? handler.getLooper() : initializationLooper);
			schedulePosition();
		}
	}

	// Apps read in the callback, so the position comes from the time of capture and not from the frames that the app read.
	private long capturedFrames() {
		return startNanos == 0 ? 0 : (SystemClock.elapsedRealtimeNanos() - startNanos) / 1000 * sampleRateInHz / 1000000;
	}

	private void positionStarted() {
		synchronized (positionLock) {
			startNanos = SystemClock.elapsedRealtimeNanos();
			startCount++;
			markerReached = false;
			periodStartFrames = 0;
			periodCount = 0;
			schedulePosition();
		}
	}

	private void positionStopped() {
		synchronized (positionLock) {
			if (startNanos != 0)
				recordedNanos += SystemClock.elapsedRealtimeNanos() - startNanos;
			startNanos = 0;
			if (positionHandler != null)
				positionHandler.removeCallbacksAndMessages(null);
		}
	}

	private void schedulePosition() {
		if (positionHandler == null)
			return;
		positionHandler.removeCallbacksAndMessages(null);
		if (startNanos == 0)
			return;
		long next = Long.MAX_VALUE;
		if (marker > 0 && !markerReached)
			next = marker;
		if (period > 0)
			next = Math.min(next, periodStartFrames + (periodCount + 1) * period);
		if (next != Long.MAX_VALUE)
			positionHandler.postDelayed(this::dispatchPosition, Math.max(0, ((next - capturedFrames()) * 1000 + sampleRateInHz - 1) / sampleRateInHz));
	}

	private void dispatchPosition() {
		OnRecordPositionUpdateListener listener;
		boolean atMarker = false, atPeriod = false;
		synchronized (positionLock) {
			listener = positionListener;
			if (listener == null || startNanos == 0)
				return;
			long frames = capturedFrames();
			if (marker > 0 && !markerReached && frames >= marker)
				atMarker = markerReached = true;
			if (period > 0 && frames >= periodStartFrames + (periodCount + 1) * period) {
				atPeriod = true;
				periodCount++;
			}
			schedulePosition();
		}
		if (atMarker)
			listener.onMarkerReached(this);
		if (atPeriod)
			listener.onPeriodicNotification(this);
	}

	public int setNotificationMarkerPosition(int markerInFrames) {
		if (state != STATE_INITIALIZED)
			return ERROR_INVALID_OPERATION;
		synchronized (positionLock) {
			marker = markerInFrames;
			markerReached = false;
			schedulePosition();
		}
		return SUCCESS;
	}

	public int getNotificationMarkerPosition() {
		return marker;
	}

	public int setPositionNotificationPeriod(int periodInFrames) {
		if (state != STATE_INITIALIZED)
			return ERROR_INVALID_OPERATION;
		synchronized (positionLock) {
			period = periodInFrames;
			periodStartFrames = capturedFrames();
			periodCount = 0;
			schedulePosition();
		}
		return SUCCESS;
	}

	public int getPositionNotificationPeriod() {
		return period;
	}

	public interface OnRecordPositionUpdateListener {
		void onMarkerReached(AudioRecord recorder);
		void onPeriodicNotification(AudioRecord recorder);
	}

	public static class Builder {

		private int audioSource = MediaRecorder.AudioSource.DEFAULT;
		private AudioFormat audioFormat;
		private int bufferSizeInBytes;
		private int sessionId = AudioManager.AUDIO_SESSION_ID_GENERATE;
		private Boolean privacySensitive;

		public Builder setAudioSource(int audioSource) {
			if (audioSource < MediaRecorder.AudioSource.DEFAULT || audioSource > MediaRecorder.getAudioSourceMax())
				throw new IllegalArgumentException("Invalid audio source " + audioSource);
			this.audioSource = audioSource;
			return this;
		}

		/** @hide */
		public Builder setAudioAttributes(AudioAttributes attributes) {
			if (attributes == null)
				throw new IllegalArgumentException("Illegal null AudioAttributes argument");
			if (attributes.getCapturePreset() == MediaRecorder.AudioSource.AUDIO_SOURCE_INVALID)
				throw new IllegalArgumentException("No valid capture preset in AudioAttributes argument");
			audioSource = attributes.getCapturePreset();
			return this;
		}

		public Builder setContext(Context context) {
			java.util.Objects.requireNonNull(context);
			return this;
		}

		public Builder setPrivacySensitive(boolean privacySensitive) {
			this.privacySensitive = privacySensitive;
			return this;
		}

		/** @hide */
		public Builder setSessionId(int sessionId) {
			if (sessionId < 0)
				throw new IllegalArgumentException("Invalid session ID " + sessionId);
			this.sessionId = sessionId;
			return this;
		}

		public Builder setAudioFormat(AudioFormat audioFormat) {
			if (audioFormat == null)
				throw new IllegalArgumentException("Illegal null AudioFormat argument");
			this.audioFormat = audioFormat;
			return this;
		}

		public Builder setBufferSizeInBytes(int bufferSizeInBytes) {
			if (bufferSizeInBytes <= 0)
				throw new IllegalArgumentException("Invalid buffer size " + bufferSizeInBytes);
			this.bufferSizeInBytes = bufferSizeInBytes;
			return this;
		}

		public AudioRecord build() {
			AudioFormat format = audioFormat != null ? audioFormat : new AudioFormat.Builder().setSampleRate(DEFAULT_SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build();
			int rate = format.getSampleRate() != AudioFormat.SAMPLE_RATE_UNSPECIFIED ? format.getSampleRate() : DEFAULT_SAMPLE_RATE;
			int mask = format.getChannelMask() != AudioFormat.CHANNEL_INVALID ? format.getChannelMask() : AudioFormat.CHANNEL_IN_MONO;
			int encoding = format.getEncoding() != AudioFormat.ENCODING_INVALID ? format.getEncoding() : AudioFormat.ENCODING_PCM_16BIT;
			int size = bufferSizeInBytes;
			if (size == 0) {
				int min = getMinBufferSize(rate, mask, encoding);
				size = min > 0 ? min : rate / 10 * channelCount(mask) * AudioFormat.getBytesPerSample(pcmEncoding(encoding));
			}
			if (privacySensitive != null && (audioSource == MediaRecorder.AudioSource.REMOTE_SUBMIX || audioSource == MediaRecorder.AudioSource.RADIO_TUNER || audioSource == MediaRecorder.AudioSource.VOICE_DOWNLINK || audioSource == MediaRecorder.AudioSource.VOICE_UPLINK || audioSource == MediaRecorder.AudioSource.VOICE_CALL || audioSource == MediaRecorder.AudioSource.ECHO_REFERENCE))
				throw new UnsupportedOperationException("Cannot request private capture with source: " + audioSource);
			AudioRecord record;
			try {
				record = new AudioRecord(audioSource, rate, mask, encoding, size, sessionId, privacySensitive != null ? privacySensitive : isPrivateSource(audioSource));
			} catch (IllegalArgumentException e) {
				throw new UnsupportedOperationException(e.getMessage());
			}
			if (record.getState() == STATE_UNINITIALIZED)
				throw new UnsupportedOperationException("Cannot create AudioRecord");
			return record;
		}
	}
}
