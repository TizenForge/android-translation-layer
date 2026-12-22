package android.atl;

import android.annotation.Nullable;
import android.content.pm.PackageParser;

/** Finds the packages that this process knows. The code of another app never runs here, see docs/architecture.md. */
public final class AtlLoadedAppManager {
	private static volatile AtlLoadedApp instrumentation;

	private AtlLoadedAppManager() {}

	@Nullable
	public static PackageParser.Package getPackageFromPackageName(String packageName) {
		AtlLoadedApp app = getAppFromPackageName(packageName);
		return app == null ? null : app.pkg;
	}

	@Nullable
	public static AtlLoadedApp getAppFromPackageName(String packageName) {
		AtlLoadedApp primary = AtlLoadedApp.getPrimaryApplication();
		if (primary.pkg.packageName.equals(packageName)) {
			return primary;
		}
		if ("android".equals(packageName) || "atl".equals(packageName)) {
			return AtlLoadedApp.getSystemApplication();
		}
		AtlLoadedApp test = instrumentation;
		if (test != null && test.pkg.packageName.equals(packageName)) {
			return test;
		}
		return AtlTizenApps.get(packageName);
	}

	/** Makes the package of the instrumentation that runs in this process visible. */
	public static void setInstrumentation(AtlLoadedApp app) {
		instrumentation = app;
	}

	/** The package whose manifest declares the instrumentations of this process. */
	public static PackageParser.Package getInstrumentationPackage() {
		AtlLoadedApp app = instrumentation;
		return (app != null ? app : AtlLoadedApp.getPrimaryApplication()).pkg;
	}
}
