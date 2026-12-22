package android.media;

import android.media.audiofx.AudioEffect;
import android.os.Parcel;
import android.os.Parcelable;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

// The recording of one AudioRecord of this app. Android keeps an audio patch handle here, and ATL keeps the device ID.
public final class AudioRecordingConfiguration implements Parcelable {
	private final int uid;
	private final int session;
	private final int source;
	private final AudioFormat clientFormat;
	private final AudioFormat deviceFormat;
	private final String packageName;
	private final int deviceId;
	private final boolean silenced;

	AudioRecordingConfiguration(int uid, int session, int source, AudioFormat clientFormat, AudioFormat deviceFormat, String packageName, AudioDeviceInfo device, boolean silenced) {
		this.uid = uid;
		this.session = session;
		this.source = source;
		this.clientFormat = clientFormat;
		this.deviceFormat = deviceFormat;
		this.packageName = packageName;
		this.deviceId = device == null ? 0 : device.getId();
		this.silenced = silenced;
	}

	private AudioRecordingConfiguration(Parcel in) {
		uid = in.readInt();
		session = in.readInt();
		source = in.readInt();
		clientFormat = AudioFormat.CREATOR.createFromParcel(in);
		deviceFormat = AudioFormat.CREATOR.createFromParcel(in);
		packageName = in.readString();
		deviceId = in.readInt();
		silenced = in.readInt() != 0;
	}

	@Override
	public void writeToParcel(Parcel dest, int flags) {
		dest.writeInt(uid);
		dest.writeInt(session);
		dest.writeInt(source);
		clientFormat.writeToParcel(dest, 0);
		deviceFormat.writeToParcel(dest, 0);
		dest.writeString(packageName);
		dest.writeInt(deviceId);
		dest.writeInt(silenced ? 1 : 0);
	}

	@Override
	public int describeContents() {
		return 0;
	}

	public static final Parcelable.Creator<AudioRecordingConfiguration> CREATOR = new Parcelable.Creator<AudioRecordingConfiguration>() {
		@Override
		public AudioRecordingConfiguration createFromParcel(Parcel in) {
			return new AudioRecordingConfiguration(in);
		}

		@Override
		public AudioRecordingConfiguration[] newArray(int size) {
			return new AudioRecordingConfiguration[size];
		}
	};

	public int getClientAudioSource() {
		return source;
	}

	public int getAudioSource() {
		return source;
	}

	public int getClientAudioSessionId() {
		return session;
	}

	public AudioFormat getFormat() {
		return deviceFormat;
	}

	public AudioFormat getClientFormat() {
		return clientFormat;
	}

	public String getClientPackageName() {
		return packageName;
	}

	public int getClientUid() {
		return uid;
	}

	public AudioDeviceInfo getAudioDevice() {
		return AudioManager.getDeviceForPortId(deviceId, AudioManager.GET_DEVICES_INPUTS);
	}

	public boolean isClientSilenced() {
		return silenced;
	}

	public List<AudioEffect.Descriptor> getClientEffects() {
		return Collections.emptyList();
	}

	public List<AudioEffect.Descriptor> getEffects() {
		return Collections.emptyList();
	}

	@Override
	public int hashCode() {
		return Objects.hash(session, source);
	}

	@Override
	public boolean equals(Object o) {
		if (!(o instanceof AudioRecordingConfiguration))
			return false;
		AudioRecordingConfiguration that = (AudioRecordingConfiguration)o;
		return uid == that.uid && session == that.session && source == that.source && clientFormat.equals(that.clientFormat)
		    && deviceFormat.equals(that.deviceFormat) && packageName.equals(that.packageName) && deviceId == that.deviceId && silenced == that.silenced;
	}
}
