package android.media;

import android.os.Parcel;
import android.os.Parcelable;
import java.util.Objects;

/** The anonymized part of the Android 12 class: an app never gets the identity of a player. */
public final class AudioPlaybackConfiguration implements Parcelable {
	/** @hide */
	public static final int PLAYER_TYPE_UNKNOWN = -1;
	/** @hide */
	public static final int PLAYER_STATE_UNKNOWN = -1;
	/** @hide */
	public static final int PLAYER_STATE_RELEASED = 0;
	/** @hide */
	public static final int PLAYER_STATE_IDLE = 1;
	/** @hide */
	public static final int PLAYER_STATE_STARTED = 2;
	/** @hide */
	public static final int PLAYER_STATE_PAUSED = 3;
	/** @hide */
	public static final int PLAYER_STATE_STOPPED = 4;

	private final int mPlayerIId;
	private final int mDeviceId;
	private final int mPlayerState;
	private final AudioAttributes mPlayerAttr;

	/** The configuration of a playing player. The device ID is 0 before the player has a device. */
	AudioPlaybackConfiguration(int piid, int deviceId, AudioAttributes attributes) {
		mPlayerIId = piid;
		mDeviceId = deviceId;
		mPlayerState = PLAYER_STATE_STARTED;
		AudioAttributes.Builder builder = new AudioAttributes.Builder()
		                                      .setContentType(attributes.getContentType())
		                                      .setFlags(attributes.getFlags())
		                                      .setAllowedCapturePolicy(attributes.getAllowedCapturePolicy() == AudioAttributes.ALLOW_CAPTURE_BY_ALL
		                                                                   ? AudioAttributes.ALLOW_CAPTURE_BY_ALL
		                                                                   : AudioAttributes.ALLOW_CAPTURE_BY_NONE);
		if (AudioAttributes.isSystemUsage(attributes.getSystemUsage()))
			builder.setSystemUsage(attributes.getSystemUsage());
		else
			builder.setUsage(attributes.getUsage());
		mPlayerAttr = builder.build();
	}

	private AudioPlaybackConfiguration(Parcel in) {
		mPlayerIId = in.readInt();
		mDeviceId = in.readInt();
		mPlayerState = in.readInt();
		mPlayerAttr = AudioAttributes.CREATOR.createFromParcel(in);
	}

	public AudioAttributes getAudioAttributes() {
		return mPlayerAttr;
	}

	public AudioDeviceInfo getAudioDeviceInfo() {
		return AudioManager.getDeviceForPortId(mDeviceId, AudioManager.GET_DEVICES_OUTPUTS);
	}

	/** @hide */
	public int getClientUid() {
		return -1;
	}

	/** @hide */
	public int getClientPid() {
		return -1;
	}

	/** @hide */
	public int getSessionId() {
		return AudioManager.AUDIO_SESSION_ID_GENERATE;
	}

	/** @hide */
	public int getPlayerType() {
		return PLAYER_TYPE_UNKNOWN;
	}

	/** @hide */
	public int getPlayerState() {
		return mPlayerState;
	}

	/** @hide */
	public int getPlayerInterfaceId() {
		return mPlayerIId;
	}

	/** @hide */
	public boolean isActive() {
		return mPlayerState == PLAYER_STATE_STARTED;
	}

	public static final Parcelable.Creator<AudioPlaybackConfiguration> CREATOR = new Parcelable.Creator<AudioPlaybackConfiguration>() {
		@Override
		public AudioPlaybackConfiguration createFromParcel(Parcel in) {
			return new AudioPlaybackConfiguration(in);
		}

		@Override
		public AudioPlaybackConfiguration[] newArray(int size) {
			return new AudioPlaybackConfiguration[size];
		}
	};

	@Override
	public int describeContents() {
		return 0;
	}

	@Override
	public void writeToParcel(Parcel dest, int flags) {
		dest.writeInt(mPlayerIId);
		dest.writeInt(mDeviceId);
		dest.writeInt(mPlayerState);
		mPlayerAttr.writeToParcel(dest, 0);
	}

	@Override
	public int hashCode() {
		return Objects.hash(mPlayerIId, mDeviceId);
	}

	@Override
	public boolean equals(Object o) {
		if (!(o instanceof AudioPlaybackConfiguration))
			return false;
		AudioPlaybackConfiguration other = (AudioPlaybackConfiguration)o;
		return mPlayerIId == other.mPlayerIId && mDeviceId == other.mDeviceId;
	}

	@Override
	public String toString() {
		return "AudioPlaybackConfiguration piid:" + mPlayerIId + " deviceId:" + mDeviceId + " state:" + mPlayerState + " attr:" + mPlayerAttr;
	}
}
