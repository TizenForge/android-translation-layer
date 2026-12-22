package android.media;

/** @hide */
public class AudioSystem {
	// The limits of AudioFlinger in Android 12 (SAMPLE_RATE_HZ_MIN and SAMPLE_RATE_HZ_MAX of system/audio.h).
	public static final int SAMPLE_RATE_HZ_MIN = 4000;
	public static final int SAMPLE_RATE_HZ_MAX = 192000;

	public static final int STREAM_VOICE_CALL = 0;
	public static final int STREAM_SYSTEM = 1;
	public static final int STREAM_RING = 2;
	public static final int STREAM_MUSIC = 3;
	public static final int STREAM_ALARM = 4;
	public static final int STREAM_NOTIFICATION = 5;
	public static final int STREAM_BLUETOOTH_SCO = 6;
	public static final int STREAM_SYSTEM_ENFORCED = 7;
	public static final int STREAM_DTMF = 8;
	public static final int STREAM_TTS = 9;
	public static final int STREAM_ACCESSIBILITY = 10;
	public static final int STREAM_ASSISTANT = 11;

	public static final int MODE_CALL_SCREENING = 4;
	public static final int MODE_CURRENT = -1;
	public static final int MODE_INVALID = -2;
	public static final int MODE_IN_CALL = 2;
	public static final int MODE_IN_COMMUNICATION = 3;
	public static final int MODE_NORMAL = 0;
	public static final int MODE_RINGTONE = 1;
	public static final int NUM_STREAMS = 5;
	public static final int OFFLOAD_GAPLESS_SUPPORTED = 2;
	public static final int OFFLOAD_SUPPORTED = 1;
	public static final int ROUTE_ALL = 0xFFFFFFFF;
	public static final int ROUTE_BLUETOOTH_SCO = (1 << 2);
	public static final int ROUTE_BLUETOOTH_A2DP = (1 << 4);
	public static final int ROUTE_EARPIECE = (1 << 0);
	public static final int ROUTE_HEADSET = (1 << 3);
	public static final int ROUTE_SPEAKER = (1 << 1);
	public static final int SYNC_EVENT_NONE = 0;
	public static final int SYNC_EVENT_PRESENTATION_COMPLETE = 1;
	public static final int SYNC_EVENT_SHARE_AUDIO_HISTORY = 100;
}
