package test.junit;

import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.FileInputStream;
import java.util.concurrent.TimeUnit;

/** The activities that install and remove an app for an intent. In the emulator, the test agrees to the question of Android. */
public class InstallerActivityTest extends InstrumentationTestCase {
	private static final String PACKAGE = "test.conf.installed";
	private static final String APK_TYPE = "application/vnd.android.package-archive";
	private static final long TIMEOUT = 40000;

	private Context context;
	private PackageManager packages;
	private UiAutomation automation;
	private RequestActivity activity;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		packages = context.getPackageManager();
		automation = getInstrumentation().getUiAutomation();
		shell("appops set " + context.getPackageName() + " REQUEST_INSTALL_PACKAGES allow");
		activity = launchActivity(context.getPackageName(), RequestActivity.class, null);
		if (version() != 0)
			remove();
	}

	@Override
	protected void tearDown() throws Exception {
		if (version() != 0)
			remove();
		activity.finish();
		super.tearDown();
	}

	private void shell(String command) throws Exception {
		ParcelFileDescriptor output = automation.executeShellCommand(command);
		if (output == null)
			return;
		try (FileInputStream in = new ParcelFileDescriptor.AutoCloseInputStream(output)) {
			while (in.read() >= 0) {}
		}
	}

	private int version() {
		try {
			return packages.getPackageInfo(PACKAGE, 0).versionCode;
		} catch (PackageManager.NameNotFoundException e) {
			return 0;
		}
	}

	private static boolean agree(AccessibilityNodeInfo node) {
		if (node == null)
			return false;
		CharSequence text = node.getText();
		if (text != null && text.toString().matches("(?i)install|update|ok")) {
			for (AccessibilityNodeInfo target = node; target != null; target = target.getParent()) {
				if (target.isClickable())
					return target.performAction(AccessibilityNodeInfo.ACTION_CLICK);
			}
		}
		for (int i = 0; i < node.getChildCount(); i++) {
			if (agree(node.getChild(i)))
				return true;
		}
		return false;
	}

	private RequestActivity.Result request(final Intent intent) throws Exception {
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				activity.startActivityForResult(intent, 1);
			}
		});
		long end = SystemClock.uptimeMillis() + TIMEOUT;
		while (SystemClock.uptimeMillis() < end) {
			RequestActivity.Result result = activity.results.poll(300, TimeUnit.MILLISECONDS);
			if (result != null)
				return result;
			agree(automation.getRootInActiveWindow());
		}
		fail("no result");
		return null;
	}

	private static Uri asset(String name) {
		return Uri.parse("content://test.conf.installer.assets/" + name);
	}

	private static Intent installIntent(String asset) {
		return new Intent(Intent.ACTION_INSTALL_PACKAGE)
			.setData(asset(asset))
			.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
			.putExtra(Intent.EXTRA_RETURN_RESULT, true);
	}

	private RequestActivity.Result remove() throws Exception {
		return request(new Intent(Intent.ACTION_UNINSTALL_PACKAGE, Uri.fromParts("package", PACKAGE, null)).putExtra(Intent.EXTRA_RETURN_RESULT, true));
	}

	public void testInstallPackage() throws Exception {
		assertEquals(RequestActivity.RESULT_OK, request(installIntent("first.apk")).code);
		assertEquals(1, version());
	}

	public void testViewApk() throws Exception {
		Intent intent = installIntent("second.apk").setAction(Intent.ACTION_VIEW).setDataAndType(asset("second.apk"), APK_TYPE);
		assertEquals(RequestActivity.RESULT_OK, request(intent).code);
		assertEquals(2, version());
	}

	public void testOtherSigner() throws Exception {
		assertEquals(RequestActivity.RESULT_OK, request(installIntent("first.apk")).code);
		RequestActivity.Result result = request(installIntent("other.apk"));
		assertEquals(RequestActivity.RESULT_FIRST_USER, result.code);
		assertEquals(-7, result.data.getIntExtra("android.intent.extra.INSTALL_RESULT", 0));
		assertEquals(1, version());
	}

	public void testUninstallPackage() throws Exception {
		assertEquals(RequestActivity.RESULT_OK, request(installIntent("first.apk")).code);
		assertEquals(RequestActivity.RESULT_OK, remove().code);
		assertEquals(0, version());
	}
}
