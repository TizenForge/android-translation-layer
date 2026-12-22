package com.android.server;

import android.app.ISearchManager;
import android.os.Binder;
import android.os.IBinder;

// The device has no global search and no assistant.
public final class AtlSearchManagerService extends ISearchManager.Default {
	private final Binder binder = new Binder();

	public AtlSearchManagerService() {
		binder.attachInterface(this, ISearchManager.Stub.DESCRIPTOR);
	}

	@Override
	public IBinder asBinder() {
		return binder;
	}
}
