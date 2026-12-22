package com.android.server.uri;

import android.app.GrantedUriPermission;
import android.app.IUriGrantsManager;
import android.atl.AtlUriGrants;
import android.content.UriPermission;
import android.content.pm.ParceledListSlice;
import android.net.Uri;
import android.os.Binder;
import android.os.IBinder;
import java.util.Collections;
import java.util.List;

public final class AtlUriGrantsManagerService extends IUriGrantsManager.Default {
	private final Binder binder = new Binder();

	public AtlUriGrantsManagerService() {
		binder.attachInterface(this, IUriGrantsManager.Stub.DESCRIPTOR);
	}

	@Override
	public IBinder asBinder() {
		return binder;
	}

	@Override
	public void takePersistableUriPermission(Uri uri, int modeFlags, String toPackage, int userId) {
		AtlUriGrants.take(uri, modeFlags);
	}

	@Override
	public void releasePersistableUriPermission(Uri uri, int modeFlags, String toPackage, int userId) {
		AtlUriGrants.release(uri, modeFlags);
	}

	@Override
	public ParceledListSlice<GrantedUriPermission> getGrantedUriPermissions(String packageName, int userId) {
		return new ParceledListSlice<>(Collections.<GrantedUriPermission>emptyList());
	}

	@Override
	public ParceledListSlice<UriPermission> getUriPermissions(String packageName, boolean incoming, boolean persistedOnly) {
		List<UriPermission> permissions = incoming ? AtlUriGrants.list() : Collections.<UriPermission>emptyList();
		return new ParceledListSlice<>(permissions);
	}
}
