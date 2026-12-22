package com.android.server.appwidget;

import android.content.ComponentName;
import android.content.pm.ParceledListSlice;
import android.os.Bundle;
import com.android.internal.appwidget.IAppWidgetService;

/* The TV has no widget host, so there are no providers and no widgets. */
public final class AtlAppWidgetService extends IAppWidgetService.Default {
	@Override
	public Bundle getAppWidgetOptions(String callingPackage, int appWidgetId) {
		return Bundle.EMPTY;
	}

	@Override
	public ParceledListSlice getInstalledProvidersForProfile(int categoryFilter, int profileId, String packageName) {
		return ParceledListSlice.emptyList();
	}

	@Override
	public int[] getAppWidgetIds(ComponentName providerComponent) {
		return new int[0];
	}
}
