package android.media;

import android.content.Context;
import android.os.RemoteException;

/** The functions of the Android audio service that MediaRouter calls. The sound of the app goes to the TV and to no other route. */
final class AtlAudioRoutes {
	private final AudioManager manager;

	AtlAudioRoutes(Context context) {
		manager = context.getSystemService(AudioManager.class);
	}

	AudioRoutesInfo startWatchingRoutes(IAudioRoutesObserver observer) throws RemoteException {
		return new AudioRoutesInfo();
	}

	boolean isBluetoothA2dpOn() throws RemoteException {
		return manager.isBluetoothA2dpOn();
	}

	void setBluetoothA2dpOn(boolean on) throws RemoteException {
		manager.setBluetoothA2dpOn(on);
	}

	int getStreamVolume(int streamType) throws RemoteException {
		return manager.getStreamVolume(streamType);
	}

	int getStreamMaxVolume(int streamType) throws RemoteException {
		return manager.getStreamMaxVolume(streamType);
	}

	void setStreamVolume(int streamType, int index, int flags, String callingPackage) throws RemoteException {
		manager.setStreamVolume(streamType, index, flags);
	}
}
