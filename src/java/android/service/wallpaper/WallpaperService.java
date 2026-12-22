package android.service.wallpaper;

import android.app.Service;

// The device has no wallpaper, so an app cannot show a live wallpaper.
public abstract class WallpaperService extends Service {
	public static final String SERVICE_INTERFACE = "android.service.wallpaper.WallpaperService";
	public static final String SERVICE_META_DATA = "android.service.wallpaper";
}
