package android.media;

import android.os.Parcel;
import android.os.Parcelable;

public final class PlaybackParams implements Parcelable {

	public static final int AUDIO_FALLBACK_MODE_DEFAULT = 0;
	public static final int AUDIO_FALLBACK_MODE_MUTE = 1;
	public static final int AUDIO_FALLBACK_MODE_FAIL = 2;

	public static final int AUDIO_STRETCH_MODE_DEFAULT = 0;
	public static final int AUDIO_STRETCH_MODE_VOICE = 1;

	static final int SET_SPEED = 1 << 0;
	static final int SET_PITCH = 1 << 1;
	static final int SET_AUDIO_FALLBACK_MODE = 1 << 2;
	static final int SET_AUDIO_STRETCH_MODE = 1 << 3;
	int set = 0;

	int audioFallbackMode = AUDIO_FALLBACK_MODE_DEFAULT;
	int audioStretchMode = AUDIO_STRETCH_MODE_DEFAULT;
	float pitch = 1.0f;
	float speed = 1.0f;

	public PlaybackParams() {}

	public PlaybackParams allowDefaults() {
		set |= SET_AUDIO_FALLBACK_MODE | SET_AUDIO_STRETCH_MODE | SET_PITCH | SET_SPEED;
		return this;
	}

	public PlaybackParams setAudioFallbackMode(int audioFallbackMode) {
		this.audioFallbackMode = audioFallbackMode;
		set |= SET_AUDIO_FALLBACK_MODE;
		return this;
	}

	public int getAudioFallbackMode() {
		if ((set & SET_AUDIO_FALLBACK_MODE) == 0)
			throw new IllegalStateException("audio fallback mode not set");
		return audioFallbackMode;
	}

	public PlaybackParams setAudioStretchMode(int audioStretchMode) {
		this.audioStretchMode = audioStretchMode;
		set |= SET_AUDIO_STRETCH_MODE;
		return this;
	}

	public int getAudioStretchMode() {
		if ((set & SET_AUDIO_STRETCH_MODE) == 0)
			throw new IllegalStateException("audio stretch mode not set");
		return audioStretchMode;
	}

	public PlaybackParams setPitch(float pitch) {
		if (pitch < 0.f)
			throw new IllegalArgumentException("pitch must not be negative");
		this.pitch = pitch;
		set |= SET_PITCH;
		return this;
	}

	public float getPitch() {
		if ((set & SET_PITCH) == 0)
			throw new IllegalStateException("pitch not set");
		return pitch;
	}

	public PlaybackParams setSpeed(float speed) {
		this.speed = speed;
		set |= SET_SPEED;
		return this;
	}

	public float getSpeed() {
		if ((set & SET_SPEED) == 0)
			throw new IllegalStateException("speed not set");
		return speed;
	}

	public static final Parcelable.Creator<PlaybackParams> CREATOR = new Parcelable.Creator<PlaybackParams>() {
		@Override
		public PlaybackParams createFromParcel(Parcel in) {
			PlaybackParams params = new PlaybackParams();
			params.set = in.readInt();
			params.audioFallbackMode = in.readInt();
			params.audioStretchMode = in.readInt();
			params.pitch = Math.max(in.readFloat(), 0.f);
			params.speed = in.readFloat();
			return params;
		}

		@Override
		public PlaybackParams[] newArray(int size) {
			return new PlaybackParams[size];
		}
	};

	@Override
	public int describeContents() {
		return 0;
	}

	@Override
	public void writeToParcel(Parcel dest, int flags) {
		dest.writeInt(set);
		dest.writeInt(audioFallbackMode);
		dest.writeInt(audioStretchMode);
		dest.writeFloat(pitch);
		dest.writeFloat(speed);
	}
}
