package android.media;

import android.content.Context;
import android.hardware.Camera;
import android.media.metrics.LogSessionId;
import android.os.Handler;
import android.os.PersistableBundle;
import android.view.Surface;
import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;

// ATL has no encoder, so start() fails as on an Android device where the encoder or the input does not start.
// An app that needs sound from the microphone uses AudioRecord.
public class MediaRecorder implements AudioRouting, AudioRecordingMonitor {
	public static final int MEDIA_RECORDER_ERROR_UNKNOWN = 1;
	public static final int MEDIA_ERROR_SERVER_DIED = 100;
	public static final int MEDIA_RECORDER_INFO_UNKNOWN = 1;
	public static final int MEDIA_RECORDER_INFO_MAX_DURATION_REACHED = 800;
	public static final int MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED = 801;
	public static final int MEDIA_RECORDER_INFO_MAX_FILESIZE_APPROACHING = 802;
	public static final int MEDIA_RECORDER_INFO_NEXT_OUTPUT_FILE_STARTED = 803;
	public static final int MEDIA_RECORDER_TRACK_INFO_LIST_START = 1000;
	public static final int MEDIA_RECORDER_TRACK_INFO_COMPLETION_STATUS = 1000;
	public static final int MEDIA_RECORDER_TRACK_INFO_PROGRESS_IN_TIME = 1001;
	public static final int MEDIA_RECORDER_TRACK_INFO_TYPE = 1002;
	public static final int MEDIA_RECORDER_TRACK_INFO_DURATION_MS = 1003;
	public static final int MEDIA_RECORDER_TRACK_INFO_MAX_CHUNK_DUR_MS = 1004;
	public static final int MEDIA_RECORDER_TRACK_INFO_ENCODED_FRAMES = 1005;
	public static final int MEDIA_RECORDER_TRACK_INTER_CHUNK_TIME_MS = 1006;
	public static final int MEDIA_RECORDER_TRACK_INFO_INITIAL_DELAY_MS = 1007;
	public static final int MEDIA_RECORDER_TRACK_INFO_START_OFFSET_MS = 1008;
	public static final int MEDIA_RECORDER_TRACK_INFO_DATA_KBYTES = 1009;
	public static final int MEDIA_RECORDER_TRACK_INFO_LIST_END = 2000;

	public final class AudioSource {
		private AudioSource() {}

		public static final int AUDIO_SOURCE_INVALID = -1;
		public static final int DEFAULT = 0;
		public static final int MIC = 1;
		public static final int VOICE_UPLINK = 2;
		public static final int VOICE_DOWNLINK = 3;
		public static final int VOICE_CALL = 4;
		public static final int CAMCORDER = 5;
		public static final int VOICE_RECOGNITION = 6;
		public static final int VOICE_COMMUNICATION = 7;
		public static final int REMOTE_SUBMIX = 8;
		public static final int UNPROCESSED = 9;
		public static final int VOICE_PERFORMANCE = 10;
		public static final int ECHO_REFERENCE = 1997;
		public static final int RADIO_TUNER = 1998;
		public static final int HOTWORD = 1999;
	}

	public final class VideoSource {
		private VideoSource() {}

		public static final int DEFAULT = 0;
		public static final int CAMERA = 1;
		public static final int SURFACE = 2;
	}

	public final class OutputFormat {
		private OutputFormat() {}

		public static final int DEFAULT = 0;
		public static final int THREE_GPP = 1;
		public static final int MPEG_4 = 2;
		public static final int RAW_AMR = 3;
		public static final int AMR_NB = 3;
		public static final int AMR_WB = 4;
		public static final int AAC_ADIF = 5;
		public static final int AAC_ADTS = 6;
		public static final int OUTPUT_FORMAT_RTP_AVP = 7;
		public static final int MPEG_2_TS = 8;
		public static final int WEBM = 9;
		public static final int HEIF = 10;
		public static final int OGG = 11;
	}

	public final class AudioEncoder {
		private AudioEncoder() {}

		public static final int DEFAULT = 0;
		public static final int AMR_NB = 1;
		public static final int AMR_WB = 2;
		public static final int AAC = 3;
		public static final int HE_AAC = 4;
		public static final int AAC_ELD = 5;
		public static final int VORBIS = 6;
		public static final int OPUS = 7;
	}

	public final class VideoEncoder {
		private VideoEncoder() {}

		public static final int DEFAULT = 0;
		public static final int H263 = 1;
		public static final int H264 = 2;
		public static final int MPEG_4_SP = 3;
		public static final int VP8 = 4;
		public static final int HEVC = 5;
	}

	public static final class MetricsConstants {
		private MetricsConstants() {}

		public static final String AUDIO_BITRATE = "android.media.mediarecorder.audio-bitrate";
		public static final String AUDIO_CHANNELS = "android.media.mediarecorder.audio-channels";
		public static final String AUDIO_SAMPLERATE = "android.media.mediarecorder.audio-samplerate";
		public static final String AUDIO_TIMESCALE = "android.media.mediarecorder.audio-timescale";
		public static final String CAPTURE_FPS = "android.media.mediarecorder.capture-fps";
		public static final String CAPTURE_FPS_ENABLE = "android.media.mediarecorder.capture-fpsenable";
		public static final String FRAMERATE = "android.media.mediarecorder.frame-rate";
		public static final String HEIGHT = "android.media.mediarecorder.height";
		public static final String MOVIE_TIMESCALE = "android.media.mediarecorder.movie-timescale";
		public static final String ROTATION = "android.media.mediarecorder.rotation";
		public static final String VIDEO_BITRATE = "android.media.mediarecorder.video-bitrate";
		public static final String VIDEO_IFRAME_INTERVAL = "android.media.mediarecorder.video-iframe-interval";
		public static final String VIDEO_LEVEL = "android.media.mediarecorder.video-encoder-level";
		public static final String VIDEO_PROFILE = "android.media.mediarecorder.video-encoder-profile";
		public static final String VIDEO_TIMESCALE = "android.media.mediarecorder.video-timescale";
		public static final String WIDTH = "android.media.mediarecorder.width";
	}

	public interface OnErrorListener {
		void onError(MediaRecorder mr, int what, int extra);
	}

	public interface OnInfoListener {
		void onInfo(MediaRecorder mr, int what, int extra);
	}

	/** @hide */
	public @interface OutputFormatValues {}

	/** @hide */
	public @interface AudioEncoderValues {}

	/** @hide */
	public @interface VideoEncoderValues {}

	private enum State { INITIAL, CONFIGURED, PREPARED, RELEASED }

	private State state = State.INITIAL;
	private boolean hasSource;
	private boolean hasFormat;
	private boolean hasOutput;
	private LogSessionId logSessionId = LogSessionId.LOG_SESSION_ID_NONE;

	@Deprecated
	public MediaRecorder() {}

	public MediaRecorder(Context context) {
		Objects.requireNonNull(context);
	}

	private void check(boolean valid, String name) {
		if (!valid)
			throw new IllegalStateException(name + " is called in the wrong state");
	}

	private void source(String name) {
		check(state == State.INITIAL && !hasFormat, name);
		hasSource = true;
	}

	private void encoder(String name) {
		check(hasFormat && state == State.CONFIGURED, name);
	}

	private void parameter(String name) {
		check(state == State.INITIAL || state == State.CONFIGURED, name);
	}

	private void output(Object target) {
		Objects.requireNonNull(target);
		parameter("setOutputFile");
		hasOutput = true;
	}

	/** @hide */
	public static boolean isSystemOnlyAudioSource(int source) {
		switch(source) {
		case AudioSource.DEFAULT:
		case AudioSource.MIC:
		case AudioSource.VOICE_UPLINK:
		case AudioSource.VOICE_DOWNLINK:
		case AudioSource.VOICE_CALL:
		case AudioSource.CAMCORDER:
		case AudioSource.VOICE_RECOGNITION:
		case AudioSource.VOICE_COMMUNICATION:
		//case REMOTE_SUBMIX:  considered "system" as it requires system permissions
		case AudioSource.UNPROCESSED:
		case AudioSource.VOICE_PERFORMANCE:
			return false;
		default:
			return true;
		}
	}

	/** @hide */
	public static boolean isValidAudioSource(int source) {
		switch(source) {
			case AudioSource.MIC:
			case AudioSource.VOICE_UPLINK:
			case AudioSource.VOICE_DOWNLINK:
			case AudioSource.VOICE_CALL:
			case AudioSource.CAMCORDER:
			case AudioSource.VOICE_RECOGNITION:
			case AudioSource.VOICE_COMMUNICATION:
			case AudioSource.REMOTE_SUBMIX:
			case AudioSource.UNPROCESSED:
			case AudioSource.VOICE_PERFORMANCE:
			case AudioSource.ECHO_REFERENCE:
			case AudioSource.RADIO_TUNER:
			case AudioSource.HOTWORD:
				return true;
			default:
				return false;
		}
	}

	/** @hide */
	public static final String toLogFriendlyAudioSource(int source) {
		switch(source) {
		case AudioSource.DEFAULT:
			return "DEFAULT";
		case AudioSource.MIC:
			return "MIC";
		case AudioSource.VOICE_UPLINK:
			return "VOICE_UPLINK";
		case AudioSource.VOICE_DOWNLINK:
			return "VOICE_DOWNLINK";
		case AudioSource.VOICE_CALL:
			return "VOICE_CALL";
		case AudioSource.CAMCORDER:
			return "CAMCORDER";
		case AudioSource.VOICE_RECOGNITION:
			return "VOICE_RECOGNITION";
		case AudioSource.VOICE_COMMUNICATION:
			return "VOICE_COMMUNICATION";
		case AudioSource.REMOTE_SUBMIX:
			return "REMOTE_SUBMIX";
		case AudioSource.UNPROCESSED:
			return "UNPROCESSED";
		case AudioSource.ECHO_REFERENCE:
			return "ECHO_REFERENCE";
		case AudioSource.VOICE_PERFORMANCE:
			return "VOICE_PERFORMANCE";
		case AudioSource.RADIO_TUNER:
			return "RADIO_TUNER";
		case AudioSource.HOTWORD:
			return "HOTWORD";
		case AudioSource.AUDIO_SOURCE_INVALID:
			return "AUDIO_SOURCE_INVALID";
		default:
			return "unknown source " + source;
		}
	}

	public static final int getAudioSourceMax() {
		return AudioSource.VOICE_PERFORMANCE;
	}

	public void setAudioSource(int audioSource) {
		source("setAudioSource");
	}

	public void setVideoSource(int videoSource) {
		source("setVideoSource");
	}

	public void setOutputFormat(int outputFormat) {
		check(state == State.INITIAL && hasSource, "setOutputFormat");
		hasFormat = true;
		state = State.CONFIGURED;
	}

	public void setAudioEncoder(int audioEncoder) {
		encoder("setAudioEncoder");
	}

	public void setVideoEncoder(int videoEncoder) {
		encoder("setVideoEncoder");
	}

	public void setVideoSize(int width, int height) {
		encoder("setVideoSize");
	}

	public void setVideoFrameRate(int rate) {
		encoder("setVideoFrameRate");
	}

	public void setCaptureRate(double fps) {}

	public void setOrientationHint(int degrees) {
		if (degrees != 0 && degrees != 90 && degrees != 180 && degrees != 270)
			throw new IllegalArgumentException("Unsupported angle: " + degrees);
	}

	public void setLocation(float latitude, float longitude) {
		if (latitude > 90 || latitude < -90 || longitude > 180 || longitude < -180)
			throw new IllegalArgumentException("Invalid location: " + latitude + ", " + longitude);
	}

	public void setProfile(CamcorderProfile profile) {
		setOutputFormat(profile.fileFormat);
	}

	public void setAudioProfile(EncoderProfiles.AudioProfile profile) {
		setAudioEncoder(profile.getCodec());
	}

	public void setVideoProfile(EncoderProfiles.VideoProfile profile) {
		setVideoEncoder(profile.getCodec());
	}

	@Deprecated
	public void setCamera(Camera camera) {}

	public void setPreviewDisplay(Surface surface) {}

	public void setInputSurface(Surface surface) {
		throw new IllegalArgumentException("not a PersistentSurface");
	}

	public Surface getSurface() {
		throw new IllegalStateException("failed to get surface");
	}

	public void setMaxDuration(int milliseconds) {
		parameter("setMaxDuration");
	}

	public void setMaxFileSize(long bytes) {
		parameter("setMaxFileSize");
	}

	public void setAudioChannels(int channels) {
		if (channels <= 0)
			throw new IllegalArgumentException("Number of channels is not positive");
	}

	public void setAudioEncodingBitRate(int bitRate) {
		if (bitRate <= 0)
			throw new IllegalArgumentException("Audio encoding bit rate is not positive");
	}

	public void setAudioSamplingRate(int samplingRate) {
		if (samplingRate <= 0)
			throw new IllegalArgumentException("Audio sampling rate is not positive");
	}

	public void setVideoEncodingBitRate(int bitRate) {
		if (bitRate <= 0)
			throw new IllegalArgumentException("Video encoding bit rate is not positive");
	}

	public void setVideoEncodingProfileLevel(int profile, int level) {
		if (profile <= 0 || level <= 0)
			throw new IllegalArgumentException("Video encoding profile and level are not positive");
	}

	public void setOutputFile(FileDescriptor fd) {
		output(fd);
	}

	public void setOutputFile(File file) {
		output(file);
	}

	public void setOutputFile(String path) {
		output(path);
	}

	public void setNextOutputFile(FileDescriptor fd) throws IOException {
		throw new IOException("the recorder does not record");
	}

	public void setNextOutputFile(File file) throws IOException {
		throw new IOException("the recorder does not record");
	}

	public void prepare() throws IOException {
		if (!hasOutput)
			throw new IOException("No valid output file");
		check(state == State.CONFIGURED, "prepare");
		state = State.PREPARED;
	}

	public void start() {
		check(state == State.PREPARED, "start");
		throw new RuntimeException("start failed: no encoder");
	}

	public void stop() {
		check(false, "stop");
	}

	public void pause() {
		check(false, "pause");
	}

	public void resume() {
		check(false, "resume");
	}

	public void reset() {
		check(state != State.RELEASED, "reset");
		state = State.INITIAL;
		hasSource = hasFormat = hasOutput = false;
	}

	public void release() {
		state = State.RELEASED;
	}

	public int getMaxAmplitude() {
		check(state != State.RELEASED, "getMaxAmplitude");
		return 0;
	}

	public void setOnErrorListener(OnErrorListener listener) {}

	public void setOnInfoListener(OnInfoListener listener) {}

	public PersistableBundle getMetrics() {
		return new PersistableBundle();
	}

	public void setLogSessionId(LogSessionId id) {
		logSessionId = Objects.requireNonNull(id);
	}

	public LogSessionId getLogSessionId() {
		return logSessionId;
	}

	public void setPrivacySensitive(boolean privacySensitive) {}

	public boolean isPrivacySensitive() {
		return false;
	}

	@Override
	public boolean setPreferredDevice(AudioDeviceInfo device) {
		return false;
	}

	@Override
	public AudioDeviceInfo getPreferredDevice() {
		return null;
	}

	@Override
	public AudioDeviceInfo getRoutedDevice() {
		return null;
	}

	@Override
	public void addOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener listener, Handler handler) {}

	@Override
	public void removeOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener listener) {}

	public List<MicrophoneInfo> getActiveMicrophones() throws IOException {
		return new ArrayList<MicrophoneInfo>();
	}

	public boolean setPreferredMicrophoneDirection(int direction) {
		return false;
	}

	public boolean setPreferredMicrophoneFieldDimension(float zoom) {
		return false;
	}

	@Override
	public void registerAudioRecordingCallback(Executor executor, AudioManager.AudioRecordingCallback cb) {
		if (cb == null || executor == null)
			throw new IllegalArgumentException("Illegal null argument");
	}

	@Override
	public void unregisterAudioRecordingCallback(AudioManager.AudioRecordingCallback cb) {
		if (cb == null)
			throw new IllegalArgumentException("Illegal null AudioRecordingCallback argument");
	}

	@Override
	public AudioRecordingConfiguration getActiveRecordingConfiguration() {
		return null;
	}
}
