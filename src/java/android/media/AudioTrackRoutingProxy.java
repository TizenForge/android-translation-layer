package android.media;

import android.os.Handler;
import android.os.Looper;
import android.util.ArrayMap;
import java.lang.ref.WeakReference;
import java.util.ArrayList;

/** The routing of an OpenSL ES player. The backend plays every player on the one output of AudioManager. */
class AudioTrackRoutingProxy implements AudioRouting {
	private static final ArrayList<WeakReference<AudioTrackRoutingProxy>> proxies = new ArrayList<WeakReference<AudioTrackRoutingProxy>>();

	private final ArrayMap<OnRoutingChangedListener, NativeRoutingEventHandlerDelegate> listeners = new ArrayMap<OnRoutingChangedListener, NativeRoutingEventHandlerDelegate>();
	private AudioDeviceInfo preferred;
	private boolean released;

	AudioTrackRoutingProxy() {
		synchronized (proxies) {
			proxies.removeIf(reference -> reference.get() == null);
			proxies.add(new WeakReference<AudioTrackRoutingProxy>(this));
		}
	}

	@Override
	public synchronized boolean setPreferredDevice(AudioDeviceInfo device) {
		if (released || (device != null && !device.isSink()))
			return false;
		preferred = device;
		return true;
	}

	@Override
	public synchronized AudioDeviceInfo getPreferredDevice() {
		return preferred;
	}

	@Override
	public synchronized AudioDeviceInfo getRoutedDevice() {
		if (released)
			return null;
		AudioDeviceInfo[] outputs = AudioManager.getDevicesStatic(AudioManager.GET_DEVICES_OUTPUTS);
		return outputs.length > 0 ? outputs[0] : null;
	}

	@Override
	public void addOnRoutingChangedListener(OnRoutingChangedListener listener, Handler handler) {
		synchronized (this) {
			if (released || listener == null || listeners.containsKey(listener))
				return;
			listeners.put(listener, new NativeRoutingEventHandlerDelegate(this, listener, handler != null ? handler : new Handler(Looper.getMainLooper())));
		}
		AudioManager.watchRouting();
	}

	@Override
	public synchronized void removeOnRoutingChangedListener(OnRoutingChangedListener listener) {
		listeners.remove(listener);
	}

	synchronized void native_release() {
		released = true;
		listeners.clear();
	}

	static void outputChanged() {
		ArrayList<AudioTrackRoutingProxy> all = new ArrayList<AudioTrackRoutingProxy>();
		synchronized (proxies) {
			for (WeakReference<AudioTrackRoutingProxy> reference : proxies) {
				AudioTrackRoutingProxy proxy = reference.get();
				if (proxy != null)
					all.add(proxy);
			}
		}
		for (AudioTrackRoutingProxy proxy : all) {
			synchronized (proxy) {
				for (NativeRoutingEventHandlerDelegate delegate : proxy.listeners.values())
					delegate.notifyClient();
			}
		}
	}
}
