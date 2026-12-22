package android.util;

import android.annotation.NonNull;

// Android 12 sends the events to statsd. The TV has no statsd, so the events are dropped.
public final class StatsLog {
	public static final byte ANNOTATION_ID_IS_UID = 1;
	public static final byte ANNOTATION_ID_TRUNCATE_TIMESTAMP = 2;
	public static final byte ANNOTATION_ID_PRIMARY_FIELD = 3;
	public static final byte ANNOTATION_ID_EXCLUSIVE_STATE = 4;
	public static final byte ANNOTATION_ID_PRIMARY_FIELD_FIRST_UID = 5;
	public static final byte ANNOTATION_ID_DEFAULT_STATE = 6;
	public static final byte ANNOTATION_ID_TRIGGER_STATE_RESET = 7;
	public static final byte ANNOTATION_ID_STATE_NESTED = 8;

	private StatsLog() {}

	public static boolean logStart(int label) {
		return true;
	}

	public static boolean logStop(int label) {
		return true;
	}

	public static boolean logEvent(int label) {
		return true;
	}

	public static boolean logBinaryPushStateChanged(@NonNull String trainName, long trainVersionCode,
			int options, int state, @NonNull long[] experimentIds) {
		return true;
	}

	public static void writeRaw(@NonNull byte[] buffer, int size) {
	}

	public static void write(@NonNull final StatsEvent statsEvent) {
		statsEvent.release();
	}
}
