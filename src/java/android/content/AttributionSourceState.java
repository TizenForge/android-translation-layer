package android.content;

import android.os.IBinder;
import android.os.Parcel;
import android.os.Parcelable;

public class AttributionSourceState implements Parcelable {
	public int pid = -1;
	public int uid = -1;
	public String packageName;
	public String attributionTag;
	public IBinder token;
	public String[] renouncedPermissions;
	public AttributionSourceState[] next;

	@Override
	public int describeContents() {
		return 0;
	}

	@Override
	public void writeToParcel(Parcel out, int flags) {
		out.writeInt(pid);
		out.writeInt(uid);
		out.writeString(packageName);
		out.writeString(attributionTag);
		out.writeStrongBinder(token);
		out.writeStringArray(renouncedPermissions);
		out.writeTypedArray(next, flags);
	}

	public static final Parcelable.Creator<AttributionSourceState> CREATOR = new Parcelable.Creator<AttributionSourceState>() {
		@Override
		public AttributionSourceState createFromParcel(Parcel in) {
			AttributionSourceState state = new AttributionSourceState();
			state.pid = in.readInt();
			state.uid = in.readInt();
			state.packageName = in.readString();
			state.attributionTag = in.readString();
			state.token = in.readStrongBinder();
			state.renouncedPermissions = in.createStringArray();
			state.next = in.createTypedArray(CREATOR);
			return state;
		}

		@Override
		public AttributionSourceState[] newArray(int size) {
			return new AttributionSourceState[size];
		}
	};
}
