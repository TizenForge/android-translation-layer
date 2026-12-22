package android.atl;

import android.content.ContentProvider;
import android.content.Context;
import android.content.pm.PackageParser;
import android.content.pm.ProviderInfo;
import android.util.Slog;
import java.util.Objects;

public final class AtlProvider {
	private static final String TAG = "AtlProvider";
	private final AtlLoadedApp atlLoadedApp;
	private final PackageParser.Provider provider;
	private ContentProvider contentProvider;
	private boolean triedLoading;

	public AtlProvider(AtlLoadedApp atlLoadedApp, PackageParser.Provider provider) {
		Objects.requireNonNull(atlLoadedApp);
		Objects.requireNonNull(provider);
		this.atlLoadedApp = atlLoadedApp;
		this.provider = provider;
		this.triedLoading = false;
	}

	AtlProvider(Context context, String authority, ContentProvider contentProvider) {
		Objects.requireNonNull(contentProvider);
		ProviderInfo info = new ProviderInfo();
		info.authority = authority;
		info.exported = true;
		contentProvider.attachInfo(context, info);
		this.atlLoadedApp = null;
		this.provider = null;
		this.contentProvider = contentProvider;
		this.triedLoading = true;
	}

	public ContentProvider getLoadedAppProvider() {
		return atlLoadedApp != null ? contentProvider : null;
	}

	public ContentProvider getContentProvider() {
		if (this.triedLoading) {
			return this.contentProvider;
		}
		this.triedLoading = true;
		ContentProvider contentProvider = null;
		Slog.i(TAG, "Loading content provider " + this.provider.info.authority + "(" + this.provider.className + ")");
		try {
			contentProvider = this.atlLoadedApp.loadClass(this.provider.className)
			                      .asSubclass(ContentProvider.class)
			                      .newInstance();
			contentProvider.attachInfo(this.atlLoadedApp.getApplication(), this.provider.info);
			this.contentProvider = contentProvider;
		} catch (Exception e) {
			throw new RuntimeException("Unable to get provider " + this.provider.className + ": " + e.toString(), e);
		}
		return contentProvider;
	}
}
