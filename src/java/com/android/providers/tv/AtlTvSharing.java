package com.android.providers.tv;

import android.atl.AtlLoadedApp;
import android.atl.AtlPaths;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.tv.TvContract;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Environment;
import android.os.FileObserver;
import android.util.Slog;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * Lets the apps of one TV use one TV database, so a launcher shows the channels of the other apps. The runtime package
 * owns the folder, and each package of the same signer can write in it. A file for each app tells the others about a change.
 */
final class AtlTvSharing {
	private static final String TAG = "AtlTvSharing";
	static final Uri ALL = Uri.parse("content://" + TvContract.AUTHORITY);

	private static boolean searched;
	private static File folder;
	private static FileObserver observer;

	private AtlTvSharing() {}

	/** The shared folder, or null if the app is not a package of the TV. */
	static synchronized File folder() {
		if (!searched) {
			searched = true;
			folder = find(Environment.getExternalStorageDirectory());
		}
		return folder;
	}

	static File find(File data) {
		File trusted = AtlPaths.sharedFolder(data);
		if (trusted == null)
			return null;
		File shared = new File(trusted, "tv");
		new File(shared, "changes").mkdirs();
		if (new File(shared, "changes").canWrite())
			return shared;
		Slog.w(TAG, "no shared TV database in " + trusted);
		return null;
	}

	static void start(final TvProvider provider) {
		final Context context = provider.getContext();
		final String self = provider.getCallingPackage_();
		if (folder() != null) {
			observer = new FileObserver(changes(), FileObserver.CLOSE_WRITE) {
				@Override
				public void onEvent(int event, String path) {
					if (path != null && !path.equals(self))
						context.getContentResolver().notifyChange(ALL, null);
				}
			};
			observer.startWatching();
		}
		IntentFilter filter = new IntentFilter(Intent.ACTION_PACKAGE_FULLY_REMOVED);
		filter.addDataScheme("package");
		context.registerReceiver(new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, final Intent intent) {
				AsyncTask.execute(new Runnable() {
					@Override
					public void run() {
						provider.deleteRowsOf(intent.getData().getSchemeSpecificPart());
					}
				});
			}
		}, filter);
	}

	static void tellOtherApps() {
		if (folder() == null)
			return;
		String self = AtlLoadedApp.getPrimaryApplication().getApplication().getPackageName();
		try (FileOutputStream file = new FileOutputStream(new File(changes(), self))) {
			file.write('\n');
		} catch (IOException e) {
			Slog.w(TAG, "the other apps do not get the change: " + e);
		}
	}

	private static File changes() {
		return new File(folder(), "changes");
	}
}
