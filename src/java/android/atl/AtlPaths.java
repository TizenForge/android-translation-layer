package android.atl;

import java.io.File;

public final class AtlPaths {
	public static final File framework_jar;

	/**
	 * The folder of the runtime package that each ATL app of the same signer can write, or null outside the TV. The app data is in
	 * "apps_rw/(package)/data/app-data".
	 */
	public static File sharedFolder(File data) {
		File home = data.getAbsoluteFile().getParentFile();
		File tizenPackage = home == null ? null : home.getParentFile();
		File apps = tizenPackage == null ? null : tizenPackage.getParentFile();
		return apps == null || !apps.getName().equals("apps_rw") ? null : new File(apps, "io.github.tizenforge.atl/shared/trusted");
	}

	static {
		// The host sets framework.jar as the first or the only element of "java.class.path".
		String cp = System.getProperty("java.class.path");
		framework_jar = new File(cp.split(File.pathSeparator, 2)[0]).getAbsoluteFile();
	}
}
