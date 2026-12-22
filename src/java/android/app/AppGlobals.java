package android.app;

import android.atl.AtlLoadedApp;
import android.content.pm.IPackageManager;

public class AppGlobals {
	private static final IPackageManager PACKAGE_MANAGER = new IPackageManager();

	public static Application getInitialApplication() {
		return AtlLoadedApp.getPrimaryApplication().getApplication();
	}

	public static String getInitialPackage() {
		return AtlLoadedApp.getPrimaryApplication().pkg.packageName;
	}

	public static int getIntCoreSetting(String key, int defaultValue) {
		return defaultValue;
	}

	public static float getFloatCoreSetting(String key, float defaultValue) {
		return defaultValue;
	}

	public static IPackageManager getPackageManager() {
		return PACKAGE_MANAGER;
	}
}
