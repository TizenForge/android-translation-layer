package com.android.server;

import android.os.Binder;
import android.os.IBinder;
import com.android.internal.textservice.ITextServicesManager;

// The device has no spell checker.
public final class AtlTextServicesManagerService extends ITextServicesManager.Default {
	private final Binder binder = new Binder();

	public AtlTextServicesManagerService() {
		binder.attachInterface(this, ITextServicesManager.Stub.DESCRIPTOR);
	}

	@Override
	public IBinder asBinder() {
		return binder;
	}
}
