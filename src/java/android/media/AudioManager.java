package android.media;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.session.MediaSessionLegacyHelper;
import android.media.session.MediaSessionManager;
import android.net.Uri;
import android.os.Vibrator;
import android.view.KeyEvent;
import android.util.Log;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;

public class AudioManager {
	public static final String ACTION_AUDIO_BECOMING_NOISY = "android.media.AUDIO_BECOMING_NOISY";
	public static final String ACTION_MICROPHONE_MUTE_CHANGED = "android.media.action.MICROPHONE_MUTE_CHANGED";
	public static final String ACTION_SCO_AUDIO_STATE_CHANGED = "android.media.SCO_AUDIO_STATE_CHANGED";
	public static final String ACTION_SCO_AUDIO_STATE_UPDATED = "android.media.ACTION_SCO_AUDIO_STATE_UPDATED";
	public static final String ACTION_SPEAKERPHONE_STATE_CHANGED = "android.media.action.SPEAKERPHONE_STATE_CHANGED";
	public static final int ENCODED_SURROUND_OUTPUT_ALWAYS = 2;
	public static final int ENCODED_SURROUND_OUTPUT_AUTO = 0;
	public static final int ENCODED_SURROUND_OUTPUT_MANUAL = 3;
	public static final int ENCODED_SURROUND_OUTPUT_NEVER = 1;
	public static final int ENCODED_SURROUND_OUTPUT_UNKNOWN = -1;
	public static final String EXTRA_ENCODINGS = "android.media.extra.ENCODINGS";
	public static final String EXTRA_MAX_CHANNEL_COUNT = "android.media.extra.MAX_CHANNEL_COUNT";
	public static final String EXTRA_RINGER_MODE = "android.media.EXTRA_RINGER_MODE";
	public static final String EXTRA_SCO_AUDIO_PREVIOUS_STATE = "android.media.extra.SCO_AUDIO_PREVIOUS_STATE";
	public static final String EXTRA_SCO_AUDIO_STATE = "android.media.extra.SCO_AUDIO_STATE";
	public static final String EXTRA_VIBRATE_SETTING = "android.media.EXTRA_VIBRATE_SETTING";
	public static final String EXTRA_VIBRATE_TYPE = "android.media.EXTRA_VIBRATE_TYPE";
	public static final int FLAG_ALLOW_RINGER_MODES = 1 << 1;
	public static final int FLAG_PLAY_SOUND = 1 << 2;
	public static final int FLAG_REMOVE_SOUND_AND_VIBRATE = 1 << 3;
	public static final int FLAG_SHOW_UI = 1 << 0;
	public static final int FLAG_VIBRATE = 1 << 4;
	public static final int FX_BACK = 10;
	public static final int FX_KEYPRESS_DELETE = 7;
	public static final int FX_KEYPRESS_INVALID = 9;
	public static final int FX_KEYPRESS_RETURN = 8;
	public static final int FX_KEYPRESS_SPACEBAR = 6;
	public static final int FX_KEYPRESS_STANDARD = 5;
	public static final int MODE_CALL_SCREENING = AudioSystem.MODE_CALL_SCREENING;
	public static final int MODE_CURRENT = AudioSystem.MODE_CURRENT;
	public static final int MODE_INVALID = AudioSystem.MODE_INVALID;
	public static final int MODE_IN_CALL = AudioSystem.MODE_IN_CALL;
	public static final int MODE_IN_COMMUNICATION = AudioSystem.MODE_IN_COMMUNICATION;
	public static final int MODE_NORMAL = AudioSystem.MODE_NORMAL;
	public static final int MODE_RINGTONE = AudioSystem.MODE_RINGTONE;
	public static final int NUM_STREAMS = AudioSystem.NUM_STREAMS;
	public static final int PLAYBACK_OFFLOAD_GAPLESS_SUPPORTED = AudioSystem.OFFLOAD_GAPLESS_SUPPORTED;
	public static final int PLAYBACK_OFFLOAD_SUPPORTED = AudioSystem.OFFLOAD_SUPPORTED;
	public static final String PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED = "android.media.property.SUPPORT_AUDIO_SOURCE_UNPROCESSED";
	public static final String PROPERTY_SUPPORT_MIC_NEAR_ULTRASOUND = "android.media.property.SUPPORT_MIC_NEAR_ULTRASOUND";
	public static final String PROPERTY_SUPPORT_SPEAKER_NEAR_ULTRASOUND = "android.media.property.SUPPORT_SPEAKER_NEAR_ULTRASOUND";
	public static final String RINGER_MODE_CHANGED_ACTION = "android.media.RINGER_MODE_CHANGED";
	public static final int ROUTE_ALL = AudioSystem.ROUTE_ALL;
	public static final int ROUTE_BLUETOOTH = AudioSystem.ROUTE_BLUETOOTH_SCO;
	public static final int ROUTE_BLUETOOTH_A2DP = AudioSystem.ROUTE_BLUETOOTH_A2DP;
	public static final int ROUTE_BLUETOOTH_SCO = AudioSystem.ROUTE_BLUETOOTH_SCO;
	public static final int ROUTE_EARPIECE = AudioSystem.ROUTE_EARPIECE;
	public static final int ROUTE_HEADSET = AudioSystem.ROUTE_HEADSET;
	public static final int ROUTE_SPEAKER = AudioSystem.ROUTE_SPEAKER;
	public static final int SCO_AUDIO_STATE_CONNECTED = 1;
	public static final int SCO_AUDIO_STATE_CONNECTING = 2;
	public static final int SCO_AUDIO_STATE_DISCONNECTED = 0;
	public static final int SCO_AUDIO_STATE_ERROR = -1;
	public static final String VIBRATE_SETTING_CHANGED_ACTION = "android.media.VIBRATE_SETTING_CHANGED";
	public static final int VIBRATE_SETTING_OFF = 0;
	public static final int VIBRATE_SETTING_ON = 1;
	public static final int VIBRATE_SETTING_ONLY_SILENT = 2;
	public static final int VIBRATE_TYPE_NOTIFICATION = 1;
	public static final int VIBRATE_TYPE_RINGER = 0;

	private final Context context;

	public AudioManager() {
		this(null);
	}

	public AudioManager(Context context) {
		this.context = context;
	}

	private Context context() {
		return context != null ? context : android.app.ActivityThread.currentApplication();
	}

	public static final int AUDIO_SESSION_ID_GENERATE = 0;
	public static final String ACTION_HDMI_AUDIO_PLUG = "android.media.action.HDMI_AUDIO_PLUG";
	public static final String EXTRA_AUDIO_PLUG_STATE = "android.media.extra.AUDIO_PLUG_STATE";
	public static final String PROPERTY_OUTPUT_FRAMES_PER_BUFFER = "android.media.property.OUTPUT_FRAMES_PER_BUFFER";
	public static final String PROPERTY_OUTPUT_SAMPLE_RATE = "android.media.property.OUTPUT_SAMPLE_RATE";

	public static final String VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION";
	public static final String STREAM_MUTE_CHANGED_ACTION = "android.media.STREAM_MUTE_CHANGED_ACTION";
	public static final String STREAM_DEVICES_CHANGED_ACTION = "android.media.STREAM_DEVICES_CHANGED_ACTION";
	public static final String EXTRA_VOLUME_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE";
	public static final String EXTRA_VOLUME_STREAM_TYPE_ALIAS = "android.media.EXTRA_VOLUME_STREAM_TYPE_ALIAS";
	public static final String EXTRA_VOLUME_STREAM_VALUE = "android.media.EXTRA_VOLUME_STREAM_VALUE";
	public static final String EXTRA_PREV_VOLUME_STREAM_VALUE = "android.media.EXTRA_PREV_VOLUME_STREAM_VALUE";
	public static final String EXTRA_VOLUME_STREAM_DEVICES = "android.media.EXTRA_VOLUME_STREAM_DEVICES";
	public static final String EXTRA_PREV_VOLUME_STREAM_DEVICES = "android.media.EXTRA_PREV_VOLUME_STREAM_DEVICES";
	public static final String EXTRA_STREAM_VOLUME_MUTED = "android.media.EXTRA_STREAM_VOLUME_MUTED";

	public static final int DEVICE_NONE = 0;

	public static final int ERROR = -1;
	public static final int ERROR_DEAD_OBJECT = -6;
	public static final int STREAM_VOICE_CALL = 0;
	public static final int STREAM_SYSTEM = 1;
	public static final int STREAM_RING = 2;
	public static final int STREAM_MUSIC = 3;
	public static final int STREAM_ALARM = 4;
	public static final int STREAM_NOTIFICATION = 5;
	public static final int STREAM_DTMF = 8;
	public static final int STREAM_ACCESSIBILITY = 10;
	private static final int NUM_STREAM_TYPES = 12;
	private static final int MAX_STREAM_VOLUME = 100;

	private static final int[] streamVolumes = new int[NUM_STREAM_TYPES];
	private static final boolean[] streamMuted = new boolean[NUM_STREAM_TYPES];

	public static final int ADJUST_RAISE = 1;
	public static final int ADJUST_LOWER = -1;
	public static final int ADJUST_SAME = 0;
	public static final int ADJUST_MUTE = -100;
	public static final int ADJUST_UNMUTE = 100;
	public static final int ADJUST_TOGGLE_MUTE = 101;
	static {
		for (int i = 0; i < NUM_STREAM_TYPES; i++)
			streamVolumes[i] = MAX_STREAM_VOLUME;
	}

	private native void nativeSetStreamVolume(int volume);

	public boolean isBluetoothA2dpOn() {
		return hasDevice(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP);
	}

	public String getProperty(String key) {
		if (PROPERTY_OUTPUT_SAMPLE_RATE.equals(key)) {
			int outputSampleRate = native_get_primary_output_sampling_rate();
			return outputSampleRate > 0 ? Integer.toString(outputSampleRate) : null;
		} else if (PROPERTY_OUTPUT_FRAMES_PER_BUFFER.equals(key)) {
			int frames = native_get_primary_output_frame_count();
			// Without an audio output (the desktop) the value of an Android emulator.
			return Integer.toString(frames > 0 ? frames : 256);
		} else {
			System.out.println("AudioManager.getProperty: >" + key + "< not handled");
			return null;
		}
	}

	private static native int native_get_primary_output_sampling_rate();
	private static native int native_get_primary_output_frame_count();

	public interface OnAudioFocusChangeListener {
		void onAudioFocusChange(int focusChange);
	}

	public static final int AUDIOFOCUS_NONE = 0;
	public static final int AUDIOFOCUS_GAIN = 1;
	public static final int AUDIOFOCUS_GAIN_TRANSIENT = 2;
	public static final int AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK = 3;
	public static final int AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE = 4;

	public static final int AUDIOFOCUS_LOSS = -1 * AUDIOFOCUS_GAIN;
	public static final int AUDIOFOCUS_LOSS_TRANSIENT = -1 * AUDIOFOCUS_GAIN_TRANSIENT;
	public static final int AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK = -1 * AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK;

	public static final int AUDIOFOCUS_FLAG_DELAY_OK = 1 << 0;
	public static final int AUDIOFOCUS_FLAG_PAUSES_ON_DUCKABLE_LOSS = 1 << 1;
	public static final int AUDIOFOCUS_FLAG_LOCK = 1 << 2;

	public static final int AUDIOFOCUS_REQUEST_FAILED = 0;
	public static final int AUDIOFOCUS_REQUEST_GRANTED = 1;
	public static final int AUDIOFOCUS_REQUEST_DELAYED = 2;

	public static final int RINGER_MODE_SILENT = 0;
	public static final int RINGER_MODE_VIBRATE = 1;
	public static final int RINGER_MODE_NORMAL = 2;

	public static final int GET_DEVICES_INPUTS = 0x0001;
	public static final int GET_DEVICES_OUTPUTS = 0x0002;
	public static final int GET_DEVICES_ALL = GET_DEVICES_OUTPUTS | GET_DEVICES_INPUTS;

	// The state of this process. The TV has no ringer and no calls, so no other app sees these values.
	private static final Object stateLock = new Object();
	private static final int[] vibrateSettings = {VIBRATE_SETTING_ONLY_SILENT, VIBRATE_SETTING_ONLY_SILENT};
	private static int audioMode = MODE_NORMAL;
	private static boolean bluetoothScoOn;
	private static volatile boolean microphoneMute;
	private static int communicationDevice;
	private static int capturePolicy = AudioAttributes.ALLOW_CAPTURE_BY_ALL;
	private static int surroundMode = ENCODED_SURROUND_OUTPUT_AUTO;
	private static final HashSet<Integer> surroundFormats = new HashSet<Integer>();

	/** @hide */
	public @interface Flags {}

	private static final class Listener<T> {
		final T listener;
		final Executor executor;

		Listener(T listener, Executor executor) {
			this.listener = listener;
			this.executor = executor;
		}
	}

	private static <T> void addListener(ArrayList<Listener<T>> list, Executor executor, T listener) {
		Objects.requireNonNull(executor);
		Objects.requireNonNull(listener);
		synchronized (stateLock) {
			for (Listener<T> entry : list) {
				if (entry.listener == listener)
					throw new IllegalArgumentException("the listener is registered already");
			}
			list.add(new Listener<T>(listener, executor));
		}
	}

	private static <T> void removeListener(ArrayList<Listener<T>> list, T listener) {
		Objects.requireNonNull(listener);
		synchronized (stateLock) {
			for (int i = 0; i < list.size(); i++) {
				if (list.get(i).listener == listener) {
					list.remove(i);
					return;
				}
			}
		}
		throw new IllegalArgumentException("the listener is not registered");
	}

	private static <T> ArrayList<Listener<T>> copy(ArrayList<Listener<T>> list) {
		synchronized (stateLock) {
			return new ArrayList<Listener<T>>(list);
		}
	}

	private void broadcast(Intent intent) {
		Context context = context();
		if (context != null)
			context.sendBroadcast(intent.addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY).setPackage(context.getPackageName()));
	}

	private boolean hasVibrator() {
		Context context = context();
		Vibrator vibrator = context == null ? null : (Vibrator)context.getSystemService(Context.VIBRATOR_SERVICE);
		return vibrator != null && vibrator.hasVibrator();
	}

	public int getRingerMode() {
		return RINGER_MODE_NORMAL;
	}

	// As AudioService with one volume for all streams: the ringer mode does not change.
	public void setRingerMode(int mode) {}

	public int getVibrateSetting(int vibrateType) {
		if (vibrateType < 0 || vibrateType >= vibrateSettings.length || !hasVibrator())
			return VIBRATE_SETTING_OFF;
		synchronized (stateLock) {
			return vibrateSettings[vibrateType];
		}
	}

	public void setVibrateSetting(int vibrateType, int vibrateSetting) {
		if (vibrateType < 0 || vibrateType >= vibrateSettings.length || !hasVibrator())
			return;
		synchronized (stateLock) {
			vibrateSettings[vibrateType] = vibrateSetting & 3;
		}
		broadcast(new Intent(VIBRATE_SETTING_CHANGED_ACTION).putExtra(EXTRA_VIBRATE_TYPE, vibrateType).putExtra(EXTRA_VIBRATE_SETTING, vibrateSetting & 3));
	}

	public boolean shouldVibrate(int vibrateType) {
		switch (getVibrateSetting(vibrateType)) {
			case VIBRATE_SETTING_ON:
				return getRingerMode() != RINGER_MODE_SILENT;
			case VIBRATE_SETTING_ONLY_SILENT:
				return getRingerMode() == RINGER_MODE_VIBRATE;
			default:
				return false;
		}
	}

	private static void checkStreamType(int streamType) {
		if (streamType < 0 || streamType >= NUM_STREAM_TYPES)
			throw new IllegalArgumentException("Bad stream type " + streamType);
	}

	// As on a TV (AudioService.STREAM_VOLUME_ALIAS_TELEVISION), each stream is an alias of STREAM_MUSIC.
	private static int streamAlias(int streamType) {
		return STREAM_MUSIC;
	}

	public int getStreamVolume(int streamType) {
		checkStreamType(streamType);
		int alias = streamAlias(streamType);
		synchronized (streamVolumes) {
			// As AudioService: a muted stream reports index 0.
			return streamMuted[alias] ? 0 : streamVolumes[alias];
		}
	}

	public int getStreamMaxVolume(int streamType) {
		checkStreamType(streamType);
		return MAX_STREAM_VOLUME;
	}

	private static final class FocusRequester {
		final String clientId;
		final OnAudioFocusChangeListener listener;
		final Handler handler;
		final int gain;
		final int flags;
		int lossReceived = AUDIOFOCUS_NONE;

		FocusRequester(String clientId, OnAudioFocusChangeListener listener, Handler handler, int gain, int flags) {
			this.clientId = clientId;
			this.listener = listener;
			this.handler = handler;
			this.gain = gain;
			this.flags = flags;
		}

		void dispatch(final int focusChange) {
			if (listener == null)
				return;
			Handler h = handler != null ? handler : new Handler(Looper.getMainLooper());
			h.post(new Runnable() {
				@Override
				public void run() {
					listener.onAudioFocusChange(focusChange);
				}
			});
		}

		int focusLossForGainRequest(int gainRequest) {
			switch (gainRequest) {
				case AUDIOFOCUS_GAIN:
					return AUDIOFOCUS_LOSS;
				case AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE:
				case AUDIOFOCUS_GAIN_TRANSIENT:
					return lossReceived == AUDIOFOCUS_LOSS ? AUDIOFOCUS_LOSS : AUDIOFOCUS_LOSS_TRANSIENT;
				case AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK:
					if (lossReceived == AUDIOFOCUS_LOSS || lossReceived == AUDIOFOCUS_LOSS_TRANSIENT)
						return lossReceived;
					return AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK;
				default:
					return AUDIOFOCUS_NONE;
			}
		}
	}

	// One stack for all AudioManager instances, with the top at the end, as in MediaFocusControl.
	private static final ArrayList<FocusRequester> focusStack = new ArrayList<FocusRequester>();

	private String focusClientId(OnAudioFocusChangeListener listener) {
		return listener == null ? toString() : toString() + listener.toString();
	}

	public int requestAudioFocus(OnAudioFocusChangeListener listener, int streamType, int durationHint) {
		try {
			AudioFocusRequest.Builder builder = new AudioFocusRequest.Builder(durationHint)
			                                        .setAudioAttributes(new AudioAttributes.Builder().setInternalLegacyStreamType(streamType).build());
			if (listener != null)
				builder.setOnAudioFocusChangeListener(listener);
			return requestAudioFocus(builder.build());
		} catch (IllegalArgumentException e) {
			System.out.println("AudioManager: audio focus request denied: " + e);
			return AUDIOFOCUS_REQUEST_FAILED;
		}
	}

	public int abandonAudioFocus(OnAudioFocusChangeListener listener) {
		return abandonAudioFocus(focusClientId(listener));
	}

	private static int abandonAudioFocus(String clientId) {
		synchronized (focusStack) {
			for (int i = focusStack.size() - 1; i >= 0; i--) {
				if (!focusStack.get(i).clientId.equals(clientId))
					continue;
				boolean top = i == focusStack.size() - 1;
				focusStack.remove(i);
				if (top && !focusStack.isEmpty()) {
					FocusRequester next = focusStack.get(focusStack.size() - 1);
					next.lossReceived = AUDIOFOCUS_NONE;
					next.dispatch(AUDIOFOCUS_GAIN);
				}
				break;
			}
		}
		return AUDIOFOCUS_REQUEST_GRANTED;
	}

	public int requestAudioFocus(AudioFocusRequest focusRequest) {
		if (focusRequest == null) {
			throw new NullPointerException("Illegal null AudioFocusRequest");
		}
		OnAudioFocusChangeListener listener = focusRequest.getOnAudioFocusChangeListener();
		return requestAudioFocus(focusRequest, focusClientId(listener), listener);
	}

	private static int requestAudioFocus(AudioFocusRequest focusRequest, String clientId, OnAudioFocusChangeListener listener) {
		int gain = focusRequest.getFocusGain();
		int flags = focusRequest.getFlags();
		synchronized (focusStack) {
			if (!focusStack.isEmpty()) {
				FocusRequester top = focusStack.get(focusStack.size() - 1);
				if (top.clientId.equals(clientId) && top.gain == gain && top.flags == flags)
					return AUDIOFOCUS_REQUEST_GRANTED;
			}
			for (int i = focusStack.size() - 1; i >= 0; i--) {
				if (focusStack.get(i).clientId.equals(clientId))
					focusStack.remove(i);
			}
			for (int i = focusStack.size() - 1; i >= 0; i--) {
				FocusRequester fr = focusStack.get(i);
				int loss = fr.focusLossForGainRequest(gain);
				if (loss == fr.lossReceived)
					continue;
				fr.lossReceived = loss;
				fr.dispatch(loss);
				if (loss == AUDIOFOCUS_LOSS)
					focusStack.remove(i);
			}
			focusStack.add(new FocusRequester(clientId, listener, focusRequest.getOnAudioFocusChangeListenerHandler(), gain, flags));
		}
		return AUDIOFOCUS_REQUEST_GRANTED;
	}

	// The focus loss arrives at once, without a fade.
	/** @hide */
	public long getFadeOutDurationOnFocusLossMillis(AudioAttributes attributes) {
		return 0;
	}

	// As on Android, the simulated owner gets no focus changes.
	/** @hide */
	public int requestAudioFocusForTest(AudioFocusRequest focusRequest, String clientFakeId, int clientFakeUid, int clientTargetSdk) {
		return requestAudioFocus(focusRequest, Objects.requireNonNull(clientFakeId), null);
	}

	/** @hide */
	public int abandonAudioFocusForTest(AudioFocusRequest focusRequest, String clientFakeId) {
		Objects.requireNonNull(focusRequest);
		return abandonAudioFocus(Objects.requireNonNull(clientFakeId));
	}

	public int abandonAudioFocusRequest(AudioFocusRequest focusRequest) {
		if (focusRequest == null) {
			throw new IllegalArgumentException("Illegal null AudioFocusRequest");
		}
		return abandonAudioFocus(focusRequest.getOnAudioFocusChangeListener());
	}

	public boolean isWiredHeadsetOn() {
		return hasDevice(AudioDeviceInfo.TYPE_WIRED_HEADPHONES) || hasDevice(AudioDeviceInfo.TYPE_WIRED_HEADSET);
	}

	public void setStreamVolume(int streamType, int index, int flags) {
		checkStreamType(streamType);
		changeVolume(streamAlias(streamType), Math.max(0, Math.min(index, MAX_STREAM_VOLUME)), false);
	}

	private void changeVolume(int alias, int index, boolean muted) {
		int oldIndex;
		boolean oldMuted;
		synchronized (streamVolumes) {
			oldIndex = streamVolumes[alias];
			oldMuted = streamMuted[alias];
			streamVolumes[alias] = index;
			streamMuted[alias] = muted;
		}
		// Only the volume of this app changes. The volume of the TV stays with the user.
		if (alias == STREAM_MUSIC)
			nativeSetStreamVolume(muted ? 0 : index);
		Context context = context();
		if (context == null)
			return;
		for (int stream = 0; stream < NUM_STREAM_TYPES; stream++) {
			if (streamAlias(stream) != alias)
				continue;
			if (index != oldIndex)
				context.sendBroadcast(new Intent(VOLUME_CHANGED_ACTION)
				                          .putExtra(EXTRA_VOLUME_STREAM_TYPE, stream)
				                          .putExtra(EXTRA_VOLUME_STREAM_TYPE_ALIAS, alias)
				                          .putExtra(EXTRA_VOLUME_STREAM_VALUE, index)
				                          .putExtra(EXTRA_PREV_VOLUME_STREAM_VALUE, oldIndex));
			if (muted != oldMuted)
				context.sendBroadcast(new Intent(STREAM_MUTE_CHANGED_ACTION)
				                          .putExtra(EXTRA_VOLUME_STREAM_TYPE, stream)
				                          .putExtra(EXTRA_STREAM_VOLUME_MUTED, muted));
		}
	}

	public void adjustStreamVolume(int streamType, int direction, int flags) {
		checkStreamType(streamType);
		int alias = streamAlias(streamType);
		synchronized (streamVolumes) {
			int index = streamVolumes[alias];
			switch (direction) {
				case ADJUST_RAISE:
				case ADJUST_LOWER:
					changeVolume(alias, Math.max(0, Math.min(index + direction, MAX_STREAM_VOLUME)), false);
					break;
				case ADJUST_SAME:
					break;
				case ADJUST_MUTE:
					changeVolume(alias, index, true);
					break;
				case ADJUST_UNMUTE:
					changeVolume(alias, index, false);
					break;
				case ADJUST_TOGGLE_MUTE:
					changeVolume(alias, index, !streamMuted[alias]);
					break;
				default:
					throw new IllegalArgumentException("Bad direction " + direction);
			}
		}
	}

	public void adjustVolume(int direction, int flags) {
		adjustSuggestedStreamVolume(direction, USE_DEFAULT_STREAM_TYPE, flags);
	}

	// On Android the media session service does this later and drops the exception for a wrong direction.
	public void adjustSuggestedStreamVolume(int direction, int suggestedStreamType, int flags) {
		try {
			adjustStreamVolume(STREAM_MUSIC, direction, flags);
		} catch (IllegalArgumentException e) {
			Log.e(TAG, "Cannot adjust volume: direction=" + direction + ", suggestedStream=" + suggestedStreamType, e);
		}
	}

	public boolean isStreamMute(int streamType) {
		checkStreamType(streamType);
		synchronized (streamVolumes) {
			return streamMuted[streamAlias(streamType)];
		}
	}

	public void setStreamMute(int streamType, boolean state) {
		adjustStreamVolume(streamType, state ? ADJUST_MUTE : ADJUST_UNMUTE, 0);
	}

	private static final java.util.WeakHashMap<PlayerBase, AudioAttributes> activePlayers = new java.util.WeakHashMap<PlayerBase, AudioAttributes>();
	private static final ArrayList<Listener<AudioPlaybackCallback>> playbackCallbacks = new ArrayList<Listener<AudioPlaybackCallback>>();

	// AudioTrack and MediaPlayer report here, for isMusicActive and the playback configurations.
	static void playerStarted(PlayerBase player, AudioAttributes attributes) {
		synchronized (activePlayers) {
			if (activePlayers.containsKey(player))
				return;
			activePlayers.put(player, attributes);
			// As AudioService: one report for the start, one for the device.
			reportPlayback(0);
			reportPlayback(outputDeviceId());
		}
	}

	static void playerStopped(PlayerBase player) {
		synchronized (activePlayers) {
			if (activePlayers.remove(player) != null)
				reportPlayback(outputDeviceId());
		}
	}

	private static int outputDeviceId() {
		if (playbackCallbacks.isEmpty())
			return 0;
		AudioDeviceInfo[] outputs = getDevicesStatic(GET_DEVICES_OUTPUTS);
		return outputs.length > 0 ? outputs[0].getId() : 0;
	}

	private static List<AudioPlaybackConfiguration> playbackConfigurations(int deviceId) {
		List<AudioPlaybackConfiguration> list = new ArrayList<AudioPlaybackConfiguration>();
		for (java.util.Map.Entry<PlayerBase, AudioAttributes> entry : activePlayers.entrySet())
			list.add(new AudioPlaybackConfiguration(entry.getKey().piid, deviceId, entry.getValue()));
		return list;
	}

	private static void reportPlayback(int deviceId) {
		for (Listener<AudioPlaybackCallback> entry : playbackCallbacks) {
			List<AudioPlaybackConfiguration> list = playbackConfigurations(deviceId);
			entry.executor.execute(() -> entry.listener.onPlaybackConfigChanged(list));
		}
	}

	public boolean isMusicActive() {
		synchronized (activePlayers) {
			return !activePlayers.isEmpty();
		}
	}

	public void setSpeakerphoneOn(boolean on) {
		if (on == isSpeakerphoneOn())
			return;
		if (!on) {
			selectCommunicationDevice(0);
			return;
		}
		for (AudioDeviceInfo device : getAvailableCommunicationDevices()) {
			if (device.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
				selectCommunicationDevice(device.getId());
				return;
			}
		}
	}

	public boolean isSpeakerphoneOn() {
		return isSpeaker(selectedCommunicationDevice());
	}

	private static boolean isSpeaker(AudioDeviceInfo device) {
		return device != null && device.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER;
	}

	public interface OnCommunicationDeviceChangedListener {
		void onCommunicationDeviceChanged(AudioDeviceInfo device);
	}

	private static final ArrayList<Listener<OnCommunicationDeviceChangedListener>> communicationListeners = new ArrayList<Listener<OnCommunicationDeviceChangedListener>>();

	public void addOnCommunicationDeviceChangedListener(Executor executor, OnCommunicationDeviceChangedListener listener) {
		addListener(communicationListeners, executor, listener);
	}

	public void removeOnCommunicationDeviceChangedListener(OnCommunicationDeviceChangedListener listener) {
		removeListener(communicationListeners, listener);
	}

	// VALID_COMMUNICATION_DEVICE_TYPES of AudioDeviceBroker.
	private static boolean isCommunicationDevice(int type) {
		switch (type) {
			case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER:
			case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:
			case AudioDeviceInfo.TYPE_WIRED_HEADSET:
			case AudioDeviceInfo.TYPE_USB_HEADSET:
			case AudioDeviceInfo.TYPE_BUILTIN_EARPIECE:
			case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
			case AudioDeviceInfo.TYPE_HEARING_AID:
			case AudioDeviceInfo.TYPE_BLE_HEADSET:
			case AudioDeviceInfo.TYPE_USB_DEVICE:
			case AudioDeviceInfo.TYPE_BLE_SPEAKER:
			case AudioDeviceInfo.TYPE_LINE_ANALOG:
			case AudioDeviceInfo.TYPE_HDMI:
			case AudioDeviceInfo.TYPE_AUX_LINE:
				return true;
			default:
				return false;
		}
	}

	public List<AudioDeviceInfo> getAvailableCommunicationDevices() {
		ArrayList<AudioDeviceInfo> devices = new ArrayList<AudioDeviceInfo>();
		for (AudioDeviceInfo device : getDevicesStatic(GET_DEVICES_OUTPUTS)) {
			if (isCommunicationDevice(device.getType()))
				devices.add(device);
		}
		return devices;
	}

	private static AudioDeviceInfo selectedCommunicationDevice() {
		int id;
		synchronized (stateLock) {
			id = communicationDevice;
		}
		return getDeviceForPortId(id, GET_DEVICES_OUTPUTS);
	}

	public AudioDeviceInfo getCommunicationDevice() {
		AudioDeviceInfo device = selectedCommunicationDevice();
		if (device != null)
			return device;
		List<AudioDeviceInfo> devices = getAvailableCommunicationDevices();
		return devices.isEmpty() ? null : devices.get(0);
	}

	// The selection is state for the app. The Sound Output setting of the TV selects the device that plays.
	public boolean setCommunicationDevice(AudioDeviceInfo device) {
		Objects.requireNonNull(device);
		if (!getAvailableCommunicationDevices().contains(device))
			throw new IllegalArgumentException("invalid device type or ID: " + device.getId());
		selectCommunicationDevice(device.getId());
		return true;
	}

	public void clearCommunicationDevice() {
		selectCommunicationDevice(0);
	}

	private void selectCommunicationDevice(int id) {
		AudioDeviceInfo before = getCommunicationDevice();
		boolean speakerBefore = isSpeakerphoneOn();
		synchronized (stateLock) {
			communicationDevice = id;
		}
		final AudioDeviceInfo now = getCommunicationDevice();
		if (!Objects.equals(before, now)) {
			for (final Listener<OnCommunicationDeviceChangedListener> entry : copy(communicationListeners))
				entry.executor.execute(() -> entry.listener.onCommunicationDeviceChanged(now));
		}
		if (speakerBefore != isSpeakerphoneOn())
			broadcast(new Intent(ACTION_SPEAKERPHONE_STATE_CHANGED));
	}

	public void setBluetoothScoOn(boolean on) {
		synchronized (stateLock) {
			bluetoothScoOn = on;
		}
	}

	public boolean isBluetoothScoOn() {
		synchronized (stateLock) {
			return bluetoothScoOn;
		}
	}

	// The TV opens no voice link to a headset for an app. SCO_AUDIO_STATE_DISCONNECTED stays the state, as without a headset.
	public boolean isBluetoothScoAvailableOffCall() {
		return false;
	}

	public void startBluetoothSco() {}

	/** @hide */
	public void startBluetoothScoVirtualCall() {}

	/** @hide */
	public boolean isHdmiSystemAudioSupported() {
		return false;
	}

	/** @hide */
	public long getAdditionalOutputDeviceDelay(AudioDeviceInfo device) {
		Objects.requireNonNull(device);
		return 0;
	}

	/** @hide */
	public long getMaxAdditionalOutputDeviceDelay(AudioDeviceInfo device) {
		Objects.requireNonNull(device);
		return 0;
	}

	public void stopBluetoothSco() {}

	public void setBluetoothA2dpOn(boolean on) {}

	public void setWiredHeadsetOn(boolean on) {}

	public interface OnModeChangedListener {
		void onModeChanged(int mode);
	}

	private static final ArrayList<Listener<OnModeChangedListener>> modeListeners = new ArrayList<Listener<OnModeChangedListener>>();

	public void addOnModeChangedListener(Executor executor, OnModeChangedListener listener) {
		addListener(modeListeners, executor, listener);
	}

	public void removeOnModeChangedListener(OnModeChangedListener listener) {
		removeListener(modeListeners, listener);
	}

	public boolean isCallScreeningModeSupported() {
		return false;
	}

	public void setMode(int mode) {
		// MODE_IN_CALL is for the telephony app, and no device part supports MODE_CALL_SCREENING.
		if (mode != MODE_NORMAL && mode != MODE_RINGTONE && mode != MODE_IN_COMMUNICATION)
			return;
		synchronized (stateLock) {
			if (audioMode == mode)
				return;
			audioMode = mode;
		}
		final int now = mode;
		for (final Listener<OnModeChangedListener> entry : copy(modeListeners))
			entry.executor.execute(() -> entry.listener.onModeChanged(now));
	}

	public int getMode() {
		synchronized (stateLock) {
			return audioMode;
		}
	}

	static boolean microphoneMuted() {
		return microphoneMute;
	}

	public boolean isMicrophoneMute() {
		return microphoneMute;
	}

	// AudioRecord gives silence to this app while the microphone is muted.
	public void setMicrophoneMute(boolean on) {
		if (microphoneMute == on)
			return;
		microphoneMute = on;
		broadcast(new Intent(ACTION_MICROPHONE_MUTE_CHANGED));
	}

	public void setRouting(int mode, int routes, int mask) {}

	public int getRouting(int mode) {
		return -1;
	}

	public void setStreamSolo(int streamType, boolean state) {
		Log.w(TAG, "setStreamSolo has no effect, use requestAudioFocus");
	}

	public void setAllowedCapturePolicy(int policy) {
		if (policy < AudioAttributes.ALLOW_CAPTURE_BY_ALL || policy > AudioAttributes.ALLOW_CAPTURE_BY_NONE) {
			Log.e(TAG, "invalid capture policy " + policy);
			return;
		}
		synchronized (stateLock) {
			capturePolicy = policy;
		}
	}

	public int getAllowedCapturePolicy() {
		synchronized (stateLock) {
			return capturePolicy;
		}
	}

	public boolean setEncodedSurroundMode(int mode) {
		if (mode < ENCODED_SURROUND_OUTPUT_AUTO || mode > ENCODED_SURROUND_OUTPUT_MANUAL)
			return false;
		synchronized (stateLock) {
			surroundMode = mode;
		}
		return true;
	}

	public int getEncodedSurroundMode() {
		synchronized (stateLock) {
			return surroundMode;
		}
	}

	private static boolean isSurroundFormat(int format) {
		for (int surround : AudioFormat.SURROUND_SOUND_ENCODING) {
			if (surround == format)
				return true;
		}
		return false;
	}

	public boolean setSurroundFormatEnabled(int format, boolean enabled) {
		if (!isSurroundFormat(format))
			return false;
		synchronized (stateLock) {
			if (enabled)
				surroundFormats.add(format);
			else
				surroundFormats.remove(format);
		}
		return true;
	}

	public boolean isSurroundFormatEnabled(int format) {
		if (!isSurroundFormat(format))
			return false;
		synchronized (stateLock) {
			return surroundFormats.contains(format);
		}
	}

	public static boolean isHapticPlaybackSupported() {
		return false;
	}

	public int getAudioHwSyncForSession(int sessionId) {
		throw new UnsupportedOperationException("HW A/V synchronization is not supported.");
	}

	// The curve of nativeSetStreamVolume, in decibels.
	private static final float[][] VOLUME_CURVE = {{1, -58}, {20, -40}, {60, -17}, {100, 0}};

	public float getStreamVolumeDb(int streamType, int index, int deviceType) {
		switch (streamType) {
			case STREAM_VOICE_CALL:
			case STREAM_SYSTEM:
			case STREAM_RING:
			case STREAM_MUSIC:
			case STREAM_ALARM:
			case STREAM_NOTIFICATION:
			case STREAM_DTMF:
			case STREAM_ACCESSIBILITY:
				break;
			default:
				throw new IllegalArgumentException("Invalid stream type " + streamType);
		}
		if (index > getStreamMaxVolume(streamType) || index < getStreamMinVolume(streamType))
			throw new IllegalArgumentException("Invalid stream volume index " + index);
		if (AudioDeviceInfo.convertDeviceTypeToInternalDevice(deviceType) == 0)
			throw new IllegalArgumentException("Invalid audio output device type " + deviceType);
		if (index == 0)
			return Float.NEGATIVE_INFINITY;
		int i = 0;
		while (index > VOLUME_CURVE[i + 1][0])
			i++;
		float[] low = VOLUME_CURVE[i], high = VOLUME_CURVE[i + 1];
		return low[1] + (index - low[0]) / (high[0] - low[0]) * (high[1] - low[1]);
	}

	// The TV has no vibrator, and the extractor reports no haptic channels.
	public static boolean hasHapticChannels(Context context, Uri uri) {
		return false;
	}

	// Every ringtone plays in the app.
	public IRingtonePlayer getRingtonePlayer() {
		return null;
	}

	public void dispatchMediaKeyEvent(KeyEvent event) {
		Context context = context();
		if (context != null)
			((MediaSessionManager)context.getSystemService(Context.MEDIA_SESSION_SERVICE)).dispatchMediaKeyEvent(event, false);
	}

	static MicrophoneInfo microphoneInfoFromAudioDeviceInfo(AudioDeviceInfo device) {
		int location = device.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC ? MicrophoneInfo.LOCATION_MAINBODY : MicrophoneInfo.LOCATION_PERIPHERAL;
		MicrophoneInfo microphone = new MicrophoneInfo(device.getProductName().toString() + device.getId(), device.getType(), device.getAddress(), location,
		                                               MicrophoneInfo.GROUP_UNKNOWN, MicrophoneInfo.INDEX_IN_THE_GROUP_UNKNOWN,
		                                               MicrophoneInfo.POSITION_UNKNOWN, MicrophoneInfo.ORIENTATION_UNKNOWN,
		                                               new ArrayList<android.util.Pair<Float, Float>>(), new ArrayList<android.util.Pair<Integer, Integer>>(),
		                                               MicrophoneInfo.SENSITIVITY_UNKNOWN, MicrophoneInfo.SPL_UNKNOWN,
		                                               MicrophoneInfo.SPL_UNKNOWN, MicrophoneInfo.DIRECTIONALITY_UNKNOWN);
		microphone.setId(device.getId());
		return microphone;
	}

	public List<MicrophoneInfo> getMicrophones() throws java.io.IOException {
		ArrayList<MicrophoneInfo> microphones = new ArrayList<MicrophoneInfo>();
		for (AudioDeviceInfo device : getDevicesStatic(GET_DEVICES_INPUTS))
			microphones.add(microphoneInfoFromAudioDeviceInfo(device));
		return microphones;
	}

	public static abstract class AudioRecordingCallback {
		public void onRecordingConfigChanged(List<AudioRecordingConfiguration> configs) {}
	}

	private static final ArrayList<AudioRecord> recorders = new ArrayList<AudioRecord>();
	private static final HashMap<AudioRecordingCallback, Handler> recordingCallbacks = new HashMap<AudioRecordingCallback, Handler>();

	// AudioRecord reports here. The recordings of other apps are not known.
	static void recorderActive(AudioRecord recorder, boolean active) {
		HashMap<AudioRecordingCallback, Handler> callbacks;
		synchronized (stateLock) {
			if (active ? recorders.contains(recorder) || !recorders.add(recorder) : !recorders.remove(recorder))
				return;
			callbacks = new HashMap<AudioRecordingCallback, Handler>(recordingCallbacks);
		}
		final List<AudioRecordingConfiguration> configs = recordingConfigurations();
		for (java.util.Map.Entry<AudioRecordingCallback, Handler> entry : callbacks.entrySet()) {
			final AudioRecordingCallback callback = entry.getKey();
			entry.getValue().post(() -> callback.onRecordingConfigChanged(configs));
		}
	}

	private static List<AudioRecordingConfiguration> recordingConfigurations() {
		ArrayList<AudioRecord> active;
		synchronized (stateLock) {
			active = new ArrayList<AudioRecord>(recorders);
		}
		ArrayList<AudioRecordingConfiguration> configs = new ArrayList<AudioRecordingConfiguration>();
		for (AudioRecord recorder : active)
			configs.add(recorder.configuration());
		return configs;
	}

	public List<AudioRecordingConfiguration> getActiveRecordingConfigurations() {
		return recordingConfigurations();
	}

	public void registerAudioRecordingCallback(AudioRecordingCallback cb, Handler handler) {
		if (cb == null)
			throw new IllegalArgumentException("Illegal null AudioRecordingCallback argument");
		if (handler == null)
			handler = new Handler(Looper.myLooper() != null ? Looper.myLooper() : Looper.getMainLooper());
		synchronized (stateLock) {
			if (!recordingCallbacks.containsKey(cb))
				recordingCallbacks.put(cb, handler);
		}
	}

	public void unregisterAudioRecordingCallback(AudioRecordingCallback cb) {
		if (cb == null)
			throw new IllegalArgumentException("Illegal null AudioRecordingCallback argument");
		synchronized (stateLock) {
			recordingCallbacks.remove(cb);
		}
	}

	public void loadSoundEffects() {}

	public void unloadSoundEffects() {}

	private static final java.util.concurrent.atomic.AtomicInteger sessionCounter = new java.util.concurrent.atomic.AtomicInteger();

	// As AudioFlinger::newAudioUniqueId: the low three bits give the use, and 1 is AUDIO_UNIQUE_ID_USE_SESSION.
	static int newAudioSessionId() {
		return (sessionCounter.incrementAndGet() << 3) | 1;
	}

	public int generateAudioSessionId() {
		return newAudioSessionId();
	}

	private static final int[] OUT_MASKS = {AudioFormat.CHANNEL_OUT_MONO, AudioFormat.CHANNEL_OUT_STEREO};
	private static final int[] IN_MASKS = {AudioFormat.CHANNEL_IN_MONO, AudioFormat.CHANNEL_IN_STEREO};
	private static final int[] COUNTS = {1, 2};
	private static final int[] PCM_16 = {AudioFormat.ENCODING_PCM_16BIT};

	// The speaker, when the sound manager of Tizen is missing, as on a computer.
	private static final AudioDeviceInfo[] SPEAKER = {
		new AudioDeviceInfo(2, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, true, OUT_MASKS, COUNTS, PCM_16),
	};

	// The Android types of the Tizen sound_device_type_e values, for an output and for an input.
	private static final int[][] TYPES = {
		{AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_UNKNOWN},
		{AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, AudioDeviceInfo.TYPE_UNKNOWN},
		{AudioDeviceInfo.TYPE_UNKNOWN, AudioDeviceInfo.TYPE_BUILTIN_MIC},
		{AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET},
		{AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_UNKNOWN},
		// the TV is the HDMI sink, so its HDMI output is the audio return channel
		{AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_UNKNOWN},
		{AudioDeviceInfo.TYPE_UNKNOWN, AudioDeviceInfo.TYPE_UNKNOWN},
		{AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_DEVICE},
		{AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLUETOOTH_SCO},
		{AudioDeviceInfo.TYPE_IP, AudioDeviceInfo.TYPE_IP},
	};

	// The media route priority of the AOSP audio policy. The first output is the one that plays.
	private static final int[] OUTPUT_ORDER = {
		AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
		AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_IP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
		AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
	};

	private static native int[] native_devices();
	private static native int native_playback_type();

	// The output that the sound output setting of the TV selects comes first, as it is the one that plays.
	private static int outputRank(AudioDeviceInfo device, int selected) {
		if (device.getType() == selected)
			return -1;
		for (int i = 0; i < OUTPUT_ORDER.length; i++) {
			if (OUTPUT_ORDER[i] == device.getType())
				return i;
		}
		return OUTPUT_ORDER.length;
	}

	static AudioDeviceInfo[] ports() {
		int[] raw = native_devices();
		if (raw == null)
			return SPEAKER;
		ArrayList<AudioDeviceInfo> outputs = new ArrayList<AudioDeviceInfo>();
		ArrayList<AudioDeviceInfo> inputs = new ArrayList<AudioDeviceInfo>();
		for (int i = 0; i + 2 < raw.length; i += 3) {
			int id = raw[i], kind = raw[i + 1], direction = raw[i + 2];
			if (kind < 0 || kind >= TYPES.length)
				continue;
			// sound_device_io_direction_e: 0 in, 1 out, 2 both. The ids of Android are unique over both directions.
			if (direction != 0 && TYPES[kind][0] != AudioDeviceInfo.TYPE_UNKNOWN)
				outputs.add(new AudioDeviceInfo(2 * id + 2, TYPES[kind][0], true, OUT_MASKS, COUNTS, PCM_16));
			if (direction != 1 && TYPES[kind][1] != AudioDeviceInfo.TYPE_UNKNOWN)
				inputs.add(new AudioDeviceInfo(2 * id + 3, TYPES[kind][1], false, IN_MASKS, COUNTS, PCM_16));
		}
		if (outputs.isEmpty())
			outputs.add(SPEAKER[0]);
		int playing = native_playback_type();
		final int selected = playing >= 0 && playing < TYPES.length ? TYPES[playing][0] : AudioDeviceInfo.TYPE_UNKNOWN;
		Collections.sort(outputs, new java.util.Comparator<AudioDeviceInfo>() {
			@Override
			public int compare(AudioDeviceInfo a, AudioDeviceInfo b) {
				return outputRank(a, selected) - outputRank(b, selected);
			}
		});
		outputs.addAll(inputs);
		return outputs.toArray(new AudioDeviceInfo[outputs.size()]);
	}

	private static boolean hasDevice(int type) {
		for (AudioDeviceInfo device : ports()) {
			if (device.getType() == type)
				return true;
		}
		return false;
	}

	private static final int MSG_DEVICES_CALLBACK_REGISTERED = 0;

	private final HashMap<AudioDeviceCallback, Handler> deviceCallbacks = new HashMap<AudioDeviceCallback, Handler>();

	private static AudioDeviceInfo[] infoListFromPortList(int flags) {
		ArrayList<AudioDeviceInfo> list = new ArrayList<AudioDeviceInfo>();
		for (AudioDeviceInfo port : ports()) {
			if ((port.isSink() && (flags & GET_DEVICES_OUTPUTS) != 0) || (port.isSource() && (flags & GET_DEVICES_INPUTS) != 0))
				list.add(port);
		}
		return list.toArray(new AudioDeviceInfo[list.size()]);
	}

	public AudioDeviceInfo[] getDevices(int flags) {
		return getDevicesStatic(flags);
	}

	static AudioDeviceInfo[] getDevicesStatic(int flags) {
		return infoListFromPortList(flags);
	}

	static AudioDeviceInfo getDeviceForPortId(int portId, int flags) {
		if (portId == 0)
			return null;
		AudioDeviceInfo[] devices = getDevicesStatic(flags);
		for (AudioDeviceInfo device : devices) {
			if (device.getId() == portId)
				return device;
		}
		return null;
	}

	public void registerAudioDeviceCallback(final AudioDeviceCallback callback, Handler handler) {
		synchronized (deviceCallbacks) {
			if (callback == null || deviceCallbacks.containsKey(callback))
				return;
			Handler delegate = new Handler(handler != null ? handler.getLooper() : Looper.getMainLooper()) {
				@Override
				public void handleMessage(Message msg) {
					if (msg.what == MSG_DEVICES_CALLBACK_REGISTERED || msg.what == MSG_DEVICES_ADDED)
						callback.onAudioDevicesAdded((AudioDeviceInfo[])msg.obj);
					else if (msg.what == MSG_DEVICES_REMOVED)
						callback.onAudioDevicesRemoved((AudioDeviceInfo[])msg.obj);
				}
			};
			if (deviceCallbacks.isEmpty())
				watchDevices();
			deviceCallbacks.put(callback, delegate);
			delegate.sendMessage(Message.obtain(delegate, MSG_DEVICES_CALLBACK_REGISTERED, infoListFromPortList(GET_DEVICES_ALL)));
		}
	}

	private static final int MSG_DEVICES_ADDED = 1;
	private static final int MSG_DEVICES_REMOVED = 2;

	// The managers with device callbacks. onDevicesChanged informs them.
	private static final ArrayList<AudioManager> watching = new ArrayList<AudioManager>();
	private static boolean nativeWatch;
	private AudioDeviceInfo[] lastDevices;

	private static native boolean native_watch_devices();

	private static int lastOutput;

	private void watchDevices() {
		lastDevices = infoListFromPortList(GET_DEVICES_ALL);
		synchronized (watching) {
			startWatch();
			watching.add(this);
		}
	}

	// The native watch also reports a change of the Sound Output setting, so AudioTrack uses it for its routing listeners.
	static void watchRouting() {
		synchronized (watching) {
			startWatch();
		}
	}

	private static void startWatch() {
		if (nativeWatch)
			return;
		lastOutput = firstOutputId();
		nativeWatch = native_watch_devices();
	}

	private static int firstOutputId() {
		AudioDeviceInfo[] outputs = getDevicesStatic(GET_DEVICES_OUTPUTS);
		return outputs.length > 0 ? outputs[0].getId() : 0;
	}

	private static ArrayList<AudioDeviceInfo> missing(AudioDeviceInfo[] from, AudioDeviceInfo[] in) {
		ArrayList<AudioDeviceInfo> out = new ArrayList<AudioDeviceInfo>();
		for (AudioDeviceInfo device : from) {
			boolean found = false;
			for (AudioDeviceInfo other : in)
				found |= other.getId() == device.getId() && other.getType() == device.getType();
			if (!found)
				out.add(device);
		}
		return out;
	}

	// The host calls this on the main thread when the sound manager of Tizen reports a connected or a removed device,
	// and when the Sound Output setting of the TV changes.
	private static void onDevicesChanged() {
		AudioDeviceInfo[] now = infoListFromPortList(GET_DEVICES_ALL);
		AudioManager[] managers;
		synchronized (watching) {
			managers = watching.toArray(new AudioManager[watching.size()]);
		}
		for (AudioManager manager : managers)
			manager.reportDevices(now);
		int output = firstOutputId();
		boolean moved;
		synchronized (watching) {
			moved = output != lastOutput;
			lastOutput = output;
		}
		if (moved)
			AudioTrack.outputChanged();
	}

	private void reportDevices(AudioDeviceInfo[] now) {
		synchronized (deviceCallbacks) {
			if (deviceCallbacks.isEmpty())
				return;
			ArrayList<AudioDeviceInfo> added = missing(now, lastDevices);
			ArrayList<AudioDeviceInfo> removed = missing(lastDevices, now);
			lastDevices = now;
			for (Handler delegate : deviceCallbacks.values()) {
				if (!removed.isEmpty())
					delegate.sendMessage(Message.obtain(delegate, MSG_DEVICES_REMOVED, removed.toArray(new AudioDeviceInfo[0])));
				if (!added.isEmpty())
					delegate.sendMessage(Message.obtain(delegate, MSG_DEVICES_ADDED, added.toArray(new AudioDeviceInfo[0])));
			}
		}
	}

	public void unregisterAudioDeviceCallback(AudioDeviceCallback callback) {
		synchronized (deviceCallbacks) {
			if (deviceCallbacks.remove(callback) == null || !deviceCallbacks.isEmpty())
				return;
		}
		synchronized (watching) {
			watching.remove(this);
		}
	}

	private static native void native_play_sound_effect(int effectType);

	// The TV plays its menu sounds with the volume of its Sound Feedback setting.
	public void playSoundEffect(int effectType) {
		native_play_sound_effect(effectType);
	}

	public void playSoundEffect(int effectType, float volume) {
		native_play_sound_effect(effectType);
	}

	public List<AudioDeviceInfo> getAudioDevicesForAttributes(AudioAttributes attributes) {
		if (attributes == null)
			return Collections.emptyList();
		return new ArrayList<AudioDeviceInfo>(Arrays.asList(getDevices(GET_DEVICES_OUTPUTS)));
	}

	public List getDirectProfilesForAttributes(AudioAttributes attributes) {
		Objects.requireNonNull(attributes);
		return new ArrayList();
	}

	public static final int PLAYBACK_OFFLOAD_NOT_SUPPORTED = 0;
	public static final int DIRECT_PLAYBACK_NOT_SUPPORTED = 0;

	public static int getDirectPlaybackSupport(AudioFormat format, AudioAttributes attributes) {
		Objects.requireNonNull(format);
		Objects.requireNonNull(attributes);
		return DIRECT_PLAYBACK_NOT_SUPPORTED;
	}

	public static int getPlaybackOffloadSupport(AudioFormat format, AudioAttributes attributes) {
		if (format == null) {
			throw new NullPointerException("Illegal null AudioFormat");
		}
		if (attributes == null) {
			throw new NullPointerException("Illegal null AudioAttributes");
		}
		return PLAYBACK_OFFLOAD_NOT_SUPPORTED;
	}

	public static boolean isOffloadedPlaybackSupported(AudioFormat format, AudioAttributes attributes) {
		if (format == null) {
			throw new NullPointerException("Illegal null AudioFormat");
		}
		if (attributes == null) {
			throw new NullPointerException("Illegal null AudioAttributes");
		}
		return false;
	}

	public void registerMediaButtonEventReceiver(ComponentName eventReceiver) {
		if (eventReceiver == null)
			return;
		if (!eventReceiver.getPackageName().equals(context().getPackageName())) {
			Log.e("AudioManager", "registerMediaButtonEventReceiver() error: receiver and context package names don't match");
			return;
		}
		registerMediaButtonIntent(mediaButtonIntent(eventReceiver), eventReceiver);
	}

	public void registerMediaButtonEventReceiver(PendingIntent eventReceiver) {
		if (eventReceiver != null)
			registerMediaButtonIntent(eventReceiver, null);
	}

	private PendingIntent mediaButtonIntent(ComponentName eventReceiver) {
		Intent intent = new Intent(Intent.ACTION_MEDIA_BUTTON).setComponent(eventReceiver);
		return PendingIntent.getBroadcast(context(), 0, intent, PendingIntent.FLAG_IMMUTABLE);
	}

	public void registerMediaButtonIntent(PendingIntent pi, ComponentName eventReceiver) {
		if (pi == null) {
			Log.e("AudioManager", "Cannot call registerMediaButtonIntent() with a null parameter");
			return;
		}
		MediaSessionLegacyHelper.getHelper(context()).addMediaButtonListener(pi, eventReceiver, context());
	}

	public void unregisterMediaButtonEventReceiver(ComponentName eventReceiver) {
		if (eventReceiver != null)
			unregisterMediaButtonIntent(mediaButtonIntent(eventReceiver));
	}

	public void unregisterMediaButtonEventReceiver(PendingIntent eventReceiver) {
		if (eventReceiver != null)
			unregisterMediaButtonIntent(eventReceiver);
	}

	public void unregisterMediaButtonIntent(PendingIntent pi) {
		MediaSessionLegacyHelper.getHelper(context()).removeMediaButtonListener(pi);
	}

	public void registerRemoteControlClient(RemoteControlClient rcClient) {
		if (rcClient != null && rcClient.getRcMediaIntent() != null)
			rcClient.registerWithSession(MediaSessionLegacyHelper.getHelper(context()));
	}

	public void unregisterRemoteControlClient(RemoteControlClient rcClient) {
		if (rcClient != null && rcClient.getRcMediaIntent() != null)
			rcClient.unregisterWithSession(MediaSessionLegacyHelper.getHelper(context()));
	}

	// generated stubs
	public java.lang.String getParameters(java.lang.String a0) { return ""; }
	public int getStreamMinVolume(int a0) { return 0; }
	public boolean isVolumeFixed() { return false; }

	// generated stubs
	public void setParameters(java.lang.String a0) {}

	// generated stubs

	public static final int USE_DEFAULT_STREAM_TYPE = Integer.MIN_VALUE;
	public static final int FX_KEY_CLICK = 0;
	public static final int FX_FOCUS_NAVIGATION_UP = 1;
	public static final int FX_FOCUS_NAVIGATION_DOWN = 2;
	public static final int FX_FOCUS_NAVIGATION_LEFT = 3;
	public static final int FX_FOCUS_NAVIGATION_RIGHT = 4;
	public static final int FX_FOCUS_NAVIGATION_REPEAT_1 = 12;
	public static final int FX_FOCUS_NAVIGATION_REPEAT_2 = 13;
	public static final int FX_FOCUS_NAVIGATION_REPEAT_3 = 14;
	public static final int FX_FOCUS_NAVIGATION_REPEAT_4 = 15;
	public static final int NUM_NAVIGATION_REPEAT_SOUND_EFFECTS = 4;
	public static int getNthNavigationRepeatSoundEffect(int n) {
		switch (n) {
			case 0:
				return FX_FOCUS_NAVIGATION_REPEAT_1;
			case 1:
				return FX_FOCUS_NAVIGATION_REPEAT_2;
			case 2:
				return FX_FOCUS_NAVIGATION_REPEAT_3;
			case 3:
				return FX_FOCUS_NAVIGATION_REPEAT_4;
			default:
				Log.w(TAG, "Invalid navigation repeat sound effect id: " + n);
				return -1;
		}
	}

	private static final String TAG = "AudioManager";

	public void preDispatchKeyEvent(KeyEvent event, int stream) {}

	public boolean areNavigationRepeatSoundEffectsEnabled() {
		return false;
	}

	public int requestAudioFocus(OnAudioFocusChangeListener l, AudioAttributes requestAttributes, int durationHint, int flags) {
		return requestAudioFocus(new AudioFocusRequest.Builder(durationHint).setAudioAttributes(requestAttributes).build());
	}

	public static final String ACTION_HEADSET_PLUG = "android.intent.action.HEADSET_PLUG";

	public static abstract class AudioPlaybackCallback {
		public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {}
	}

	public void registerAudioPlaybackCallback(AudioPlaybackCallback cb, Handler handler) {
		if (cb == null)
			throw new IllegalArgumentException("Illegal null AudioPlaybackCallback argument");
		Looper looper = handler != null ? handler.getLooper() : Looper.myLooper() != null ? Looper.myLooper() : Looper.getMainLooper();
		Handler target = new Handler(looper);
		synchronized (activePlayers) {
			for (Listener<AudioPlaybackCallback> entry : playbackCallbacks) {
				if (entry.listener == cb) {
					Log.w(TAG, "attempt to call registerAudioPlaybackCallback() on a previously registered callback");
					return;
				}
			}
			playbackCallbacks.add(new Listener<AudioPlaybackCallback>(cb, target::post));
		}
	}

	public void unregisterAudioPlaybackCallback(AudioPlaybackCallback cb) {
		if (cb == null)
			throw new IllegalArgumentException("Illegal null AudioPlaybackCallback argument");
		synchronized (activePlayers) {
			playbackCallbacks.removeIf(entry -> entry.listener == cb);
		}
	}

	public List<AudioPlaybackConfiguration> getActivePlaybackConfigurations() {
		AudioDeviceInfo[] outputs = getDevicesStatic(GET_DEVICES_OUTPUTS);
		synchronized (activePlayers) {
			return playbackConfigurations(outputs.length > 0 ? outputs[0].getId() : 0);
		}
	}
}
