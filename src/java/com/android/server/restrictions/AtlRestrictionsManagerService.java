package com.android.server.restrictions;

import android.content.IRestrictionsManager;
import android.content.Intent;
import android.os.Bundle;
import android.os.PersistableBundle;

/* The TV has no device owner, so there are no restrictions and no restrictions provider. */
public final class AtlRestrictionsManagerService extends IRestrictionsManager.Stub {
	@Override
	public Bundle getApplicationRestrictions(String packageName) {
		return new Bundle();
	}

	@Override
	public boolean hasRestrictionsProvider() {
		return false;
	}

	@Override
	public void requestPermission(String packageName, String requestType, String requestId, PersistableBundle requestData) {
		throw new IllegalStateException("Cannot request permission without a restrictions provider registered");
	}

	@Override
	public void notifyPermissionResponse(String packageName, PersistableBundle response) {
		throw new SecurityException("No restrictions provider registered for user");
	}

	@Override
	public Intent createLocalApprovalIntent() {
		return null;
	}
}
