package android.media;

import android.util.Log;

/** The volume part of the Android class: the players are in this process, so there is no player record for AudioService. */
public abstract class PlayerBase {
	private static final java.util.concurrent.atomic.AtomicInteger lastPiid = new java.util.concurrent.atomic.AtomicInteger();

	/** The number of the player in its playback configuration. */
	final int piid = lastPiid.incrementAndGet();
	private VolumeHandler volumeHandler;

	/** The place of the player on its own clock, for a shaper without OPTION_FLAG_CLOCK_TIME. */
	abstract long shaperFrames();

	abstract int shaperRate();

	abstract boolean shaperPlaying();

	abstract void setShaperVolume(float volume);

	synchronized VolumeHandler volumeHandler(boolean create) {
		if (volumeHandler == null && create)
			volumeHandler = new VolumeHandler(this);
		return volumeHandler;
	}

	int playerApplyVolumeShaper(VolumeShaper.Configuration configuration, VolumeShaper.Operation operation) {
		return volumeHandler(true).apply(configuration, operation);
	}

	VolumeShaper.State playerGetVolumeShaperState(int id) {
		VolumeHandler handler = volumeHandler(false);
		return handler == null ? null : handler.state(id);
	}

	/** Call it after the player starts to play and before the sound starts. */
	void startShapers() {
		VolumeHandler handler = volumeHandler(false);
		if (handler != null)
			handler.start();
	}

	static void deprecateStreamTypeForPlayback(int streamType, String className, String opName) {
		if (streamType == AudioManager.STREAM_ACCESSIBILITY)
			throw new IllegalArgumentException("Use of STREAM_ACCESSIBILITY is reserved for volume control");
		Log.w(className, "Use of stream types is deprecated for operations other than volume control");
		Log.w(className, "See the documentation of " + opName + " for what to use instead with android.media.AudioAttributes to qualify your playback use case");
	}
}
