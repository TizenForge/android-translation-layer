package com.android.server.power;

import android.os.Binder;
import android.os.CoolingDevice;
import android.os.IBinder;
import android.os.IThermalService;
import android.os.IThermalStatusListener;
import android.os.PowerManager;
import android.os.RemoteException;
import android.os.Temperature;
import java.util.HashSet;

/** The TV gives no temperature to an app, so the status is always the normal one. */
public final class AtlThermalService extends IThermalService.Default {
	private final Binder binder = new Binder();
	private final HashSet<IThermalStatusListener> listeners = new HashSet<>();

	public AtlThermalService() {
		binder.attachInterface(this, IThermalService.Stub.DESCRIPTOR);
	}

	@Override
	public IBinder asBinder() {
		return binder;
	}

	@Override
	public int getCurrentThermalStatus() {
		return PowerManager.THERMAL_STATUS_NONE;
	}

	@Override
	public boolean registerThermalStatusListener(IThermalStatusListener listener) throws RemoteException {
		synchronized (listeners) {
			if (!listeners.add(listener))
				return false;
		}
		listener.onStatusChange(getCurrentThermalStatus());
		return true;
	}

	@Override
	public boolean unregisterThermalStatusListener(IThermalStatusListener listener) {
		synchronized (listeners) {
			return listeners.remove(listener);
		}
	}

	@Override
	public Temperature[] getCurrentTemperatures() {
		return new Temperature[0];
	}

	@Override
	public Temperature[] getCurrentTemperaturesWithType(int type) {
		return new Temperature[0];
	}

	@Override
	public CoolingDevice[] getCurrentCoolingDevices() {
		return new CoolingDevice[0];
	}

	@Override
	public CoolingDevice[] getCurrentCoolingDevicesWithType(int type) {
		return new CoolingDevice[0];
	}

	@Override
	public float getThermalHeadroom(int forecastSeconds) {
		return Float.NaN;
	}
}
