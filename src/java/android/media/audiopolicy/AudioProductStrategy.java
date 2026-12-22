package android.media.audiopolicy;

import android.media.AudioAttributes;
import android.media.AudioSystem;

import java.util.Collections;
import java.util.List;

/** @hide */
public final class AudioProductStrategy {
	private AudioProductStrategy() {}

	// Without strategies, AudioAttributes uses its own table of stream types.
	public static List<AudioProductStrategy> getAudioProductStrategies() {
		return Collections.emptyList();
	}

	public static AudioAttributes getAudioAttributesForStrategyWithLegacyStreamType(int streamType) {
		return null;
	}

	public static int getLegacyStreamTypeForStrategyWithAudioAttributes(AudioAttributes audioAttributes) {
		return AudioSystem.STREAM_MUSIC;
	}
}
