package android.atl;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import com.android.server.pm.AtlPackageInstallerService;
import java.io.IOException;
import java.io.InputStream;

/**
 * The package installer activity of Android for an app that opens an APK or asks for a removal with an intent. The TV shows
 * the question to the user, so this page shows only the progress and the result.
 */
public final class AtlPackageInstaller extends Activity {
	private static final String APK_TYPE = "application/vnd.android.package-archive";

	private AtlBar bar;
	private String label;

	public static boolean handles(Intent intent) {
		if (intent.getAction() == null || intent.getComponent() != null || intent.getData() == null)
			return false;
		switch (intent.getAction()) {
			case Intent.ACTION_VIEW:
				return APK_TYPE.equals(intent.getType());
			case Intent.ACTION_INSTALL_PACKAGE:
				return true;
			case Intent.ACTION_DELETE:
			case Intent.ACTION_UNINSTALL_PACKAGE:
				return "package".equals(intent.getData().getScheme());
			default:
				return false;
		}
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		bar = new AtlBar(this);
		bar.setProgress(true);

		if (isRemoval()) {
			String packageName = getIntent().getData().getSchemeSpecificPart();
			describe(packageName);
			bar.setText("Removing " + label, "");
			AtlPackageInstallerService.getInstance().uninstall(packageName, this::onResult);
		} else {
			bar.setIcon(null);
			bar.setText("Installing the app", "");
			Uri uri = getIntent().getData();
			new Thread(() -> copy(uri), "PackageInstallerCopy").start();
		}
	}

	private void describe(String packageName) {
		try {
			ApplicationInfo info = getPackageManager().getApplicationInfo(packageName, 0);
			label = String.valueOf(info.loadLabel(getPackageManager()));
			bar.setIcon(info.loadIcon(getPackageManager()));
		} catch (PackageManager.NameNotFoundException e) {
			label = "the app";
			bar.setIcon(null);
		}
	}

	private boolean isRemoval() {
		String action = getIntent().getAction();
		return Intent.ACTION_DELETE.equals(action) || Intent.ACTION_UNINSTALL_PACKAGE.equals(action);
	}

	private void copy(Uri uri) {
		try (InputStream apk = getContentResolver().openInputStream(uri)) {
			if (apk == null)
				throw new IOException("no content in " + uri);
			AtlPackageInstallerService.getInstance().install(apk, this::onResult);
		} catch (IOException | RuntimeException e) {
			runOnUiThread(() -> onResult(null, PackageManager.INSTALL_FAILED_INVALID_URI, String.valueOf(e.getMessage())));
		}
	}

	private void onResult(String packageName, int status, String text) {
		boolean success = status == PackageManager.INSTALL_SUCCEEDED;
		boolean aborted = status == (isRemoval() ? PackageManager.DELETE_FAILED_ABORTED : PackageManager.INSTALL_FAILED_ABORTED);
		Intent result = new Intent().putExtra(Intent.EXTRA_INSTALL_RESULT, status);
		setResult(success ? RESULT_OK : aborted ? RESULT_CANCELED : RESULT_FIRST_USER, result);
		if (isDestroyed() || isFinishing())
			return;
		if (aborted || (success && isRemoval()) || getIntent().getBooleanExtra(Intent.EXTRA_RETURN_RESULT, false)) {
			finish();
			return;
		}
		bar.setProgress(false);
		if (success) {
			describe(packageName);
			bar.setText("Installed " + label, "");
		} else {
			bar.setText(isRemoval() ? "Cannot remove " + label : "Cannot install the app", text);
		}
		Intent launch = success ? getPackageManager().getLaunchIntentForPackage(packageName) : null;
		if (launch != null) {
			bar.addAnswer("Open", () -> {
				startActivity(launch);
				finish();
			});
		}
		bar.addAnswer("Done", this::finish);
	}
}
