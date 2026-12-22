package test.junit;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.test.InstrumentationTestCase;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public class PackageInstallerTest extends InstrumentationTestCase {
	private static final String PACKAGE = "test.conf.installed";
	private static final String STATUS = "test.junit.INSTALL_STATUS";
	private static final long TIMEOUT = 30;

	private Context context;
	private PackageManager packages;
	private PackageInstaller installer;
	private String lastChange;
	private final LinkedBlockingQueue<Intent> statuses = new LinkedBlockingQueue<>();
	private final LinkedBlockingQueue<Intent> changes = new LinkedBlockingQueue<>();
	private final List<String> events = Collections.synchronizedList(new ArrayList<String>());
	private final LinkedBlockingQueue<Boolean> finished = new LinkedBlockingQueue<>();

	private final BroadcastReceiver statusReceiver = new BroadcastReceiver() {
		@Override
		public void onReceive(Context context, Intent intent) {
			statuses.add(intent);
		}
	};
	private final BroadcastReceiver changeReceiver = new BroadcastReceiver() {
		@Override
		public void onReceive(Context context, Intent intent) {
			if (PACKAGE.equals(intent.getData().getSchemeSpecificPart()))
				changes.add(intent);
		}
	};
	private final PackageInstaller.SessionCallback callback = new PackageInstaller.SessionCallback() {
		@Override
		public void onCreated(int id) {
			events.add("created");
		}

		@Override
		public void onBadgingChanged(int id) {}

		@Override
		public void onActiveChanged(int id, boolean active) {
			events.add("active " + active);
		}

		@Override
		public void onProgressChanged(int id, float progress) {}

		@Override
		public void onFinished(int id, boolean success) {
			events.add("finished " + success);
			finished.add(success);
		}
	};

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		packages = context.getPackageManager();
		installer = packages.getPackageInstaller();
		getInstrumentation().getUiAutomation().adoptShellPermissionIdentity();
		context.registerReceiver(statusReceiver, new IntentFilter(STATUS));
		IntentFilter filter = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
		filter.addAction(Intent.ACTION_PACKAGE_REPLACED);
		filter.addAction(Intent.ACTION_PACKAGE_REMOVED);
		filter.addDataScheme("package");
		context.registerReceiver(changeReceiver, filter);
		clear();
		installer.registerSessionCallback(callback, new Handler(Looper.getMainLooper()));
	}

	@Override
	protected void tearDown() throws Exception {
		installer.unregisterSessionCallback(callback);
		for (PackageInstaller.SessionInfo session : installer.getMySessions())
			abandon(session.getSessionId());
		clear();
		context.unregisterReceiver(changeReceiver);
		context.unregisterReceiver(statusReceiver);
		getInstrumentation().getUiAutomation().dropShellPermissionIdentity();
		super.tearDown();
	}

	/** Removes the test package and waits for the broadcast, so that the next test does not get it. */
	private void clear() throws Exception {
		if (version() == 0)
			return;
		uninstall(PACKAGE);
		Intent intent;
		do {
			intent = changes.poll(TIMEOUT, TimeUnit.SECONDS);
			assertNotNull("no broadcast of the removal", intent);
		} while (!Intent.ACTION_PACKAGE_REMOVED.equals(intent.getAction()) || intent.getBooleanExtra(Intent.EXTRA_REPLACING, false));
		changes.clear();
	}

	private int version() {
		try {
			return packages.getPackageInfo(PACKAGE, 0).versionCode;
		} catch (PackageManager.NameNotFoundException e) {
			return 0;
		}
	}

	private PendingIntent status() {
		Intent intent = new Intent(STATUS).setPackage(context.getPackageName());
		return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
	}

	private int create(String packageName) throws IOException {
		PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
		if (packageName != null)
			params.setAppPackageName(packageName);
		return installer.createSession(params);
	}

	private void write(PackageInstaller.Session session, String name, InputStream in) throws IOException {
		try (InputStream input = in; OutputStream out = session.openWrite(name, 0, -1)) {
			byte[] buffer = new byte[8192];
			for (int count = input.read(buffer); count >= 0; count = input.read(buffer))
				out.write(buffer, 0, count);
			session.fsync(out);
		}
	}

	private Intent nextStatus() throws InterruptedException {
		Intent intent = statuses.poll(TIMEOUT, TimeUnit.SECONDS);
		assertNotNull("no status", intent);
		return intent;
	}

	private Intent install(String asset, String packageName) throws Exception {
		return installParts(packageName, asset);
	}

	private Intent installParts(String packageName, String... assets) throws Exception {
		int id = create(packageName);
		try (PackageInstaller.Session session = installer.openSession(id)) {
			for (int i = 0; i < assets.length; i++)
				write(session, i + ".apk", context.getAssets().open(assets[i]));
			session.commit(status().getIntentSender());
		}
		Intent intent = nextStatus();
		assertEquals(id, intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, 0));
		return intent;
	}

	private Intent uninstall(String packageName) throws Exception {
		installer.uninstall(packageName, status().getIntentSender());
		return nextStatus();
	}

	private static int code(Intent intent) {
		return intent.getIntExtra(PackageInstaller.EXTRA_STATUS, 100);
	}

	private void assertStatus(int expected, Intent intent) {
		assertEquals(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE), expected, code(intent));
	}

	private void assertMessage(String start, Intent intent) {
		String message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
		assertTrue(message, message.startsWith(start));
	}

	private void abandon(int id) {
		try {
			installer.abandonSession(id);
		} catch (SecurityException e) {
			// The session of a committed installation ends after its status.
		}
	}

	private void assertChange(String action, boolean replacing) throws InterruptedException {
		Intent intent = changes.poll(TIMEOUT, TimeUnit.SECONDS);
		// Android sends some broadcasts a second time to the app that installed the package.
		while (intent != null && intent.getAction().equals(lastChange))
			intent = changes.poll(TIMEOUT, TimeUnit.SECONDS);
		lastChange = action;
		assertNotNull("no " + action, intent);
		assertEquals(action, intent.getAction());
		assertEquals(replacing, intent.getBooleanExtra(Intent.EXTRA_REPLACING, false));
	}

	public void testInstall() throws Exception {
		Intent intent = install("first.apk", PACKAGE);
		assertStatus(PackageInstaller.STATUS_SUCCESS, intent);
		assertEquals(PACKAGE, intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME));
		PackageInfo info = packages.getPackageInfo(PACKAGE, 0);
		assertEquals(1, info.versionCode);
		assertEquals("1.0", info.versionName);
		assertEquals("Installed 1", info.applicationInfo.loadLabel(packages).toString());
		assertNotNull(packages.getLaunchIntentForPackage(PACKAGE));
		assertChange(Intent.ACTION_PACKAGE_ADDED, false);
	}

	public void testInstallerName() throws Exception {
		assertStatus(PackageInstaller.STATUS_SUCCESS, install("first.apk", null));
		assertEquals(context.getPackageName(), packages.getInstallerPackageName(PACKAGE));
		assertEquals(context.getPackageName(), packages.getInstallSourceInfo(PACKAGE).getInstallingPackageName());
	}

	public void testCallbacks() throws Exception {
		assertStatus(PackageInstaller.STATUS_SUCCESS, install("first.apk", PACKAGE));
		assertEquals(Boolean.TRUE, finished.poll(TIMEOUT, TimeUnit.SECONDS));
		assertEquals("created", events.get(0));
		assertEquals("active true", events.get(1));
		assertTrue(events.contains("active false"));
		assertEquals(1, Collections.frequency(events, "finished true"));
	}

	public void testUpdate() throws Exception {
		assertStatus(PackageInstaller.STATUS_SUCCESS, install("first.apk", PACKAGE));
		assertChange(Intent.ACTION_PACKAGE_ADDED, false);
		PackageInfo before = packages.getPackageInfo(PACKAGE, PackageManager.GET_SIGNATURES);
		assertStatus(PackageInstaller.STATUS_SUCCESS, install("second.apk", PACKAGE));
		PackageInfo info = packages.getPackageInfo(PACKAGE, PackageManager.GET_SIGNATURES);
		assertEquals(2, info.versionCode);
		assertEquals("2.0", info.versionName);
		assertEquals("Installed 2", info.applicationInfo.loadLabel(packages).toString());
		assertEquals("Installed 2", packages.getApplicationInfo(PACKAGE, 0).loadLabel(packages).toString());
		assertTrue(Arrays.equals(before.signatures, info.signatures));
		assertChange(Intent.ACTION_PACKAGE_REMOVED, true);
		assertChange(Intent.ACTION_PACKAGE_ADDED, true);
		assertChange(Intent.ACTION_PACKAGE_REPLACED, true);
	}

	public void testSameVersion() throws Exception {
		assertStatus(PackageInstaller.STATUS_SUCCESS, install("first.apk", PACKAGE));
		assertStatus(PackageInstaller.STATUS_SUCCESS, install("first.apk", PACKAGE));
		assertEquals(1, version());
	}

	public void testDowngrade() throws Exception {
		assertStatus(PackageInstaller.STATUS_SUCCESS, install("second.apk", PACKAGE));
		Intent intent = install("first.apk", PACKAGE);
		assertStatus(PackageInstaller.STATUS_FAILURE_INVALID, intent);
		assertMessage("INSTALL_FAILED_VERSION_DOWNGRADE", intent);
		assertEquals(2, version());
	}

	public void testOtherSigner() throws Exception {
		assertStatus(PackageInstaller.STATUS_SUCCESS, install("first.apk", PACKAGE));
		Intent intent = install("other.apk", PACKAGE);
		assertStatus(PackageInstaller.STATUS_FAILURE_CONFLICT, intent);
		assertMessage("INSTALL_FAILED_UPDATE_INCOMPATIBLE", intent);
		assertEquals(1, version());
	}

	public void testOtherSignerAfterRemoval() throws Exception {
		assertStatus(PackageInstaller.STATUS_SUCCESS, install("first.apk", PACKAGE));
		assertStatus(PackageInstaller.STATUS_SUCCESS, uninstall(PACKAGE));
		assertStatus(PackageInstaller.STATUS_SUCCESS, install("other.apk", PACKAGE));
		assertEquals(3, version());
	}

	public void testNoSignature() throws Exception {
		Intent intent = install("unsigned.apk", PACKAGE);
		assertStatus(PackageInstaller.STATUS_FAILURE_INVALID, intent);
		assertMessage("INSTALL_PARSE_FAILED_NO_CERTIFICATES", intent);
		assertEquals(0, version());
	}

	public void testNoApk() throws Exception {
		int id = create(PACKAGE);
		try (PackageInstaller.Session session = installer.openSession(id)) {
			write(session, "base.apk", new java.io.ByteArrayInputStream(new byte[1000]));
			session.commit(status().getIntentSender());
		}
		Intent intent = nextStatus();
		assertStatus(PackageInstaller.STATUS_FAILURE_INVALID, intent);
		assertMessage("INSTALL_PARSE_FAILED_NOT_APK", intent);
		assertEquals(Boolean.FALSE, finished.poll(TIMEOUT, TimeUnit.SECONDS));
	}

	public void testSplits() throws Exception {
		assertStatus(PackageInstaller.STATUS_SUCCESS, installParts(PACKAGE, "extra.apk", "base.apk"));
		PackageInfo info = packages.getPackageInfo(PACKAGE, PackageManager.GET_ACTIVITIES);
		assertEquals(Arrays.asList("extra"), Arrays.asList(info.splitNames));
		assertEquals(1, info.splitRevisionCodes.length);
		assertEquals(Arrays.asList("extra"), Arrays.asList(info.applicationInfo.splitNames));
		assertEquals(1, info.applicationInfo.splitSourceDirs.length);
		assertTrue(new File(info.applicationInfo.splitPublicSourceDirs[0]).isFile());
		assertTrue(new File(info.applicationInfo.publicSourceDir).isFile());
		assertEquals(2, info.activities.length);
		assertNull(packages.getActivityInfo(new ComponentName(PACKAGE, "android.app.Activity"), 0).splitName);
		assertEquals("extra", packages.getActivityInfo(new ComponentName(PACKAGE, "android.app.ListActivity"), 0).splitName);
		assertStatus(PackageInstaller.STATUS_SUCCESS, install("second.apk", PACKAGE));
		info = packages.getPackageInfo(PACKAGE, PackageManager.GET_ACTIVITIES);
		assertEquals(2, info.versionCode);
		assertNull(info.splitNames);
		assertEquals(1, info.activities.length);
	}

	private void assertRefused(String message, String... assets) throws Exception {
		Intent intent = installParts(PACKAGE, assets);
		assertMessage(message, intent);
		assertStatus(PackageInstaller.STATUS_FAILURE_INVALID, intent);
		assertEquals(0, version());
	}

	public void testMissingSplit() throws Exception {
		Intent intent = install("base.apk", PACKAGE);
		assertMessage("INSTALL_FAILED_MISSING_SPLIT", intent);
		assertStatus(PackageInstaller.STATUS_FAILURE_INCOMPATIBLE, intent);
		assertEquals(0, version());
	}

	public void testMissingBase() throws Exception {
		assertRefused("INSTALL_FAILED_INVALID_APK", "extra.apk");
	}

	public void testSplitTwice() throws Exception {
		assertRefused("INSTALL_FAILED_INVALID_APK", "base.apk", "extra.apk", "extra.apk");
	}

	public void testSplitOfOtherVersion() throws Exception {
		assertRefused("INSTALL_FAILED_INVALID_APK", "base.apk", "newer.apk");
	}

	public void testSplitOfOtherSigner() throws Exception {
		assertRefused("INSTALL_FAILED_INVALID_APK", "base.apk", "foreign.apk");
	}

	public void testEmptySession() throws Exception {
		int id = create(PACKAGE);
		try (PackageInstaller.Session session = installer.openSession(id)) {
			session.commit(status().getIntentSender());
		}
		Intent intent = nextStatus();
		assertStatus(PackageInstaller.STATUS_FAILURE_INVALID, intent);
		assertMessage("INSTALL_FAILED_INVALID_APK", intent);
	}

	public void testOtherPackageName() throws Exception {
		Intent intent = install("first.apk", "test.conf.wrong");
		assertStatus(PackageInstaller.STATUS_FAILURE_INVALID, intent);
		assertEquals(0, version());
	}

	public void testAbandon() throws Exception {
		int id = create(PACKAGE);
		try (PackageInstaller.Session session = installer.openSession(id)) {
			write(session, "base.apk", context.getAssets().open("first.apk"));
			assertEquals(Arrays.asList("base.apk"), Arrays.asList(session.getNames()));
			session.abandon();
		}
		assertEquals(Boolean.FALSE, finished.poll(TIMEOUT, TimeUnit.SECONDS));
		assertNull(installer.getSessionInfo(id));
		assertEquals(0, version());
	}

	public void testSessionInfo() throws Exception {
		PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
		params.setAppPackageName(PACKAGE);
		params.setAppLabel("Label");
		params.setSize(1234);
		int id = installer.createSession(params);
		PackageInstaller.SessionInfo info = installer.getSessionInfo(id);
		assertEquals(PACKAGE, info.getAppPackageName());
		assertEquals("Label", info.getAppLabel().toString());
		assertEquals(1234, info.getSize());
		assertEquals(context.getPackageName(), info.getInstallerPackageName());
		assertFalse(info.isActive());
		assertFalse(info.isCommitted());
		assertEquals(1, installer.getMySessions().size());
		try (PackageInstaller.Session session = installer.openSession(id)) {
			assertTrue(installer.getSessionInfo(id).isActive());
			session.setStagingProgress(0.5f);
			assertEquals(0.4f, installer.getSessionInfo(id).getProgress(), 0.001f);
		}
		assertFalse(installer.getSessionInfo(id).isActive());
	}

	public void testOpenUnknownSession() throws Exception {
		try {
			installer.openSession(12345);
			fail();
		} catch (SecurityException expected) {
		}
	}

	public void testUninstall() throws Exception {
		assertStatus(PackageInstaller.STATUS_SUCCESS, install("first.apk", PACKAGE));
		assertChange(Intent.ACTION_PACKAGE_ADDED, false);
		Intent intent = uninstall(PACKAGE);
		assertStatus(PackageInstaller.STATUS_SUCCESS, intent);
		assertEquals(PACKAGE, intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME));
		assertEquals(0, version());
		assertNull(packages.getLaunchIntentForPackage(PACKAGE));
		assertChange(Intent.ACTION_PACKAGE_REMOVED, false);
	}

	public void testUninstallUnknown() throws Exception {
		try {
			uninstall("test.conf.unknown");
			fail();
		} catch (IllegalArgumentException expected) {
		}
		try {
			packages.getInstallerPackageName("test.conf.unknown");
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}
}
