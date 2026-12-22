package android.renderscript;

import android.compat.annotation.UnsupportedAppUsage;

import java.io.File;

@Deprecated
public class RenderScriptCacheDir {
	@UnsupportedAppUsage
	public static void setupDiskCache(File cacheDir) {
		mCacheDir = cacheDir;
	}

	@UnsupportedAppUsage
	static File mCacheDir;
}
