package android.atl;

import android.atl.annotation.Export;
import android.content.ContentProvider;
import android.content.Context;
import android.content.pm.PackageParser;
import android.media.tv.TvContract;
import com.android.providers.tv.TvProvider;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.function.Predicate;

public final class AtlContentProviders {
	private static final HashMap<String, AtlProvider> providers = new HashMap<>();
	private static AtlProvider tvProvider;

	private AtlContentProviders() {}

	public static ArrayList<ContentProvider> getLoadedAppProviders() {
		ArrayList<ContentProvider> loaded = new ArrayList<>();
		for (AtlProvider provider : providers.values()) {
			ContentProvider contentProvider = provider.getLoadedAppProvider();
			if (contentProvider != null && !loaded.contains(contentProvider))
				loaded.add(contentProvider);
		}
		return loaded;
	}

	@Export
	static void createContentProviders() {
		AtlLoadedApp primary = AtlLoadedApp.getPrimaryApplication();
		Context context = primary.getApplication();
		providers.put("media", new AtlProvider(context, "media", new AtlMediaContentProvider()));
		providers.put(AtlExternalStorageProvider.AUTHORITY, new AtlProvider(context, AtlExternalStorageProvider.AUTHORITY, new AtlExternalStorageProvider()));
		providers.put("downloads", new AtlProvider(context, "downloads", new AtlDownloadsContentProvider()));
		final HashSet<AtlProvider> loadedOnDemand = new HashSet<>();
		for (PackageParser.Provider parsed : primary.pkg.providers) {
			if (!parsed.isEnabled(0))
				continue;
			String processName = parsed.info.processName;
			boolean otherProcess = processName != null && processName.contains(":");
			if (otherProcess && !parsed.info.multiprocess) {
				/* NOTE: even if it doesn't contain `:`, if it's not null we probably
				 * need to check what it's requesting; `:` means it wants us to spawn
				 * a new process, which we currently don't support */
				System.out.println("not creating provider " + parsed.className + ", it wants to be started in a new process (" + processName + ")");
				continue;
			}
			AtlProvider provider = new AtlProvider(primary, parsed);
			if (otherProcess)
				loadedOnDemand.add(provider);
			for (String authority : parsed.info.authority.split(";"))
				providers.put(authority, provider);
		}
		// getContentProvider() initializes the content providers,
		// we also opportunistically remove the ones that failed to load
		providers.values().removeIf(new Predicate<AtlProvider>() {
			@Override
			public boolean test(AtlProvider provider) {
				return !loadedOnDemand.contains(provider) && provider.getContentProvider() == null;
			}
		});
	}

	public static ContentProvider get(String authority) {
		AtlProvider provider = providers.get(authority);
		if (provider == null && TvContract.AUTHORITY.equals(authority))
			provider = getTvProvider();
		return provider == null ? null : provider.getContentProvider();
	}

	private static synchronized AtlProvider getTvProvider() {
		if (tvProvider == null)
			tvProvider = new AtlProvider(AtlLoadedApp.getPrimaryApplication().getApplication(), TvContract.AUTHORITY, new TvProvider());
		return tvProvider;
	}
}
