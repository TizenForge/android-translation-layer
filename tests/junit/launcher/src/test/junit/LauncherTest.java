package test.junit;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.role.RoleManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.IBinder;
import android.provider.Settings;
import android.test.InstrumentationTestCase;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** The functions that a launcher uses. The tests of the Tizen apps end at once on Android, which has no such apps. */
public class LauncherTest extends InstrumentationTestCase {
	private static final String APPS = System.getenv("ATLTV_APPS");
	private static final String SAMSUNG = "com.samsung.tv.csfs";
	private static final String OWN_HOME = "io.github.tizenforge.atl.home";
	private static final String SQUARE = "org.example.square";
	private static final String WIDE = "org.example.wide";
	private static final String PEER = "org.example.peer";

	private Context context;
	private PackageManager packages;
	private final LinkedBlockingQueue<String> events = new LinkedBlockingQueue<String>();

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		packages = context.getPackageManager();
		// The first query loads the list, and later changes are then events.
		find(SAMSUNG);
	}

	private static Intent main(String category) {
		return new Intent(Intent.ACTION_MAIN).addCategory(category);
	}

	private String image(String name, int width, int height) throws Exception {
		File file = new File(context.getFilesDir(), name);
		try (FileOutputStream out = new FileOutputStream(file)) {
			Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, out);
		}
		return file.getPath();
	}

	private void show(String... lines) throws Exception {
		try (FileWriter out = new FileWriter(APPS)) {
			for (String line : lines)
				out.write(line + "\n");
		}
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				try {
					Class.forName("android.atl.AtlTizenApps").getMethod("refresh").invoke(null);
				} catch (ReflectiveOperationException e) {
					throw new IllegalStateException(e);
				}
			}
		});
	}

	private ResolveInfo find(String name) {
		for (ResolveInfo info : packages.queryIntentActivities(main(Intent.CATEGORY_LEANBACK_LAUNCHER), 0)) {
			if (name.equals(info.activityInfo.packageName))
				return info;
		}
		return null;
	}

	public void testThisAppCanBeHome() {
		Intent home = main(Intent.CATEGORY_HOME).setPackage(context.getPackageName());
		ResolveInfo info = packages.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
		assertEquals(HomeActivity.class.getName(), info.activityInfo.name);
	}

	public void testHomeRoleIsAvailable() {
		RoleManager roles = context.getSystemService(RoleManager.class);
		assertTrue(roles.isRoleAvailable(RoleManager.ROLE_HOME));
		assertFalse(roles.isRoleHeld(RoleManager.ROLE_HOME));
		assertEquals("android.app.role.action.REQUEST_ROLE", roles.createRequestRoleIntent(RoleManager.ROLE_HOME).getAction());
	}

	public void testEachLauncherPackageHasNameIconAndIntent() throws Exception {
		List<ResolveInfo> apps = packages.queryIntentActivities(main(Intent.CATEGORY_LAUNCHER), 0);
		for (ResolveInfo app : apps) {
			String name = app.activityInfo.packageName;
			assertTrue(name, app.loadLabel(packages).length() > 0);
			assertNotNull(name, app.loadIcon(packages));
			assertEquals(name, packages.getPackageInfo(name, 0).packageName);
			assertEquals(name, packages.getLaunchIntentForPackage(name).getComponent().getPackageName());
		}
	}

	public void testTizenAppsHaveNameIconAndBanner() throws Exception {
		if (APPS == null)
			return;
		show(SQUARE + "\tSquare\t" + image("square.png", 120, 120) + "\t0", WIDE + "\tWide\t" + image("wide.png", 320, 180) + "\t1");
		ResolveInfo square = find(SQUARE);
		ResolveInfo wide = find(WIDE);
		assertEquals("Square", square.loadLabel(packages).toString());
		assertEquals("Wide", wide.loadLabel(packages).toString());
		assertNull(packages.getApplicationBanner(SQUARE));
		Drawable banner = packages.getApplicationBanner(WIDE);
		assertTrue(banner.getIntrinsicWidth() > banner.getIntrinsicHeight());
		Drawable icon = packages.getApplicationIcon(SQUARE);
		assertEquals(icon.getIntrinsicWidth(), icon.getIntrinsicHeight());
		assertEquals(0, packages.getApplicationInfo(SQUARE, 0).flags & ApplicationInfo.FLAG_SYSTEM);
		assertTrue((packages.getApplicationInfo(WIDE, 0).flags & ApplicationInfo.FLAG_SYSTEM) != 0);
		show();
	}

	public void testDreamActivityOfTheSystemStarts() {
		if (APPS == null)
			return;
		Intent dream = new Intent(Intent.ACTION_MAIN).setClassName("com.android.systemui", "com.android.systemui.Somnambulator");
		context.startActivity(dream.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
	}

	public void testAppWithoutIconHasItsNameAsBanner() throws Exception {
		if (APPS == null)
			return;
		show(SQUARE + "\tSquare\t/no/such/file.png\t0");
		Drawable banner = packages.getApplicationBanner(SQUARE);
		assertTrue(banner.getIntrinsicWidth() > banner.getIntrinsicHeight());
		assertNotNull(packages.getApplicationIcon(SQUARE));
		show();
	}

	private BroadcastReceiver watchPackages() {
		BroadcastReceiver receiver = new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				events.add(intent.getAction() + " " + intent.getData().getSchemeSpecificPart());
			}
		};
		IntentFilter filter = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
		filter.addAction(Intent.ACTION_PACKAGE_CHANGED);
		filter.addAction(Intent.ACTION_PACKAGE_REMOVED);
		filter.addDataScheme("package");
		context.registerReceiver(receiver, filter);
		return receiver;
	}

	public void testChangesOfTheTizenAppsAreBroadcast() throws Exception {
		if (APPS == null)
			return;
		show();
		BroadcastReceiver receiver = watchPackages();
		try {
			show(SQUARE + "\tSquare\t\t0");
			assertEquals(Intent.ACTION_PACKAGE_ADDED + " " + SQUARE, events.poll(5, TimeUnit.SECONDS));
			show(SQUARE + "\tNew name\t\t0");
			assertEquals(Intent.ACTION_PACKAGE_CHANGED + " " + SQUARE, events.poll(5, TimeUnit.SECONDS));
			assertEquals("New name", find(SQUARE).loadLabel(packages).toString());
			show();
			assertEquals(Intent.ACTION_PACKAGE_REMOVED + " " + SQUARE, events.poll(5, TimeUnit.SECONDS));
			assertNull(find(SQUARE));
		} finally {
			context.unregisterReceiver(receiver);
		}
	}

	private void showPeer() throws Exception {
		File apk = new File(context.getFilesDir(), "peer.apk");
		try (InputStream in = context.getAssets().open("peer.apk"); OutputStream out = new FileOutputStream(apk)) {
			byte[] buffer = new byte[8192];
			for (int count = in.read(buffer); count >= 0; count = in.read(buffer))
				out.write(buffer, 0, count);
		}
		show(PEER + "\tPeer\t\t0\t" + apk.getPath());
	}

	private static Intent peer(String activity) {
		return new Intent(Intent.ACTION_VIEW).setClassName(PEER, PEER + activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
	}

	private void assertNotStarted(Class<? extends RuntimeException> expected, Intent intent) {
		RuntimeException error = null;
		try {
			context.startActivity(intent);
		} catch (RuntimeException e) {
			error = e;
		}
		assertNotNull("started " + intent, error);
		assertEquals(expected, error.getClass());
	}

	public void testActivityOfAnotherAppStartsWithUriAndSimpleExtras() throws Exception {
		if (APPS == null)
			return;
		showPeer();
		context.startActivity(peer(".Open").setData(Uri.parse("example://item/1")).putExtra("ItemId", "1").putExtra("ItemIsUserView", true));
		context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("example://item/1")).setPackage(PEER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
		show();
	}

	public void testUnsupportedIntentForAnotherAppIsRefused() throws Exception {
		if (APPS == null)
			return;
		showPeer();
		Uri content = Uri.parse("content://org.example/1");
		assertNotStarted(ActivityNotFoundException.class, peer(".Open").setData(content));
		assertNotStarted(ActivityNotFoundException.class, peer(".Open").putExtra(Intent.EXTRA_STREAM, content));
		assertNotStarted(ActivityNotFoundException.class, peer(".Open").putExtra("bundle", new Bundle()));
		assertNotStarted(ActivityNotFoundException.class, peer(".Missing").putExtra("a", 1));
		assertNotStarted(ActivityNotFoundException.class, new Intent("org.example.OTHER").setPackage(PEER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
		assertNotStarted(SecurityException.class, peer(".Guarded"));
		assertNotStarted(SecurityException.class, peer(".Hidden"));
		show();
	}

	public void testServiceOfAnotherAppIsListedButNotBound() throws Exception {
		if (APPS == null)
			return;
		showPeer();
		List<ResolveInfo> plugins = packages.queryIntentServices(new Intent("org.example.PLUGIN"), 0);
		assertEquals(1, plugins.size());
		assertEquals(PEER, plugins.get(0).serviceInfo.packageName);
		Intent service = new Intent().setClassName(PEER, PEER + ".Plugin");
		ServiceConnection connection = new ServiceConnection() {
			@Override
			public void onServiceConnected(ComponentName name, IBinder binder) {
			}

			@Override
			public void onServiceDisconnected(ComponentName name) {
			}
		};
		assertFalse(context.bindService(service, connection, Context.BIND_AUTO_CREATE));
		context.unbindService(connection);
		assertNull(context.startService(service));
		assertNull(context.startService(new Intent("org.example.PLUGIN").setPackage(PEER)));
		assertNull(context.startService(new Intent("org.example.PLUGIN").setPackage("org.example.missing")));
		assertFalse(context.stopService(service));
		show();
	}

	private Activity receive(final String text, long wait) throws Exception {
		Instrumentation.ActivityMonitor monitor = getInstrumentation().addMonitor(HomeActivity.class.getName(), null, false);
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				try {
					Method method = Activity.class.getDeclaredMethod("onIntentReceived", String.class);
					method.setAccessible(true);
					method.invoke(null, text);
				} catch (ReflectiveOperationException e) {
					throw new IllegalStateException(e);
				}
			}
		});
		Activity activity = monitor.waitForActivityWithTimeout(wait);
		getInstrumentation().removeMonitor(monitor);
		return activity;
	}

	public void testIntentOfAnotherAppOpensAnExportedActivity() throws Exception {
		if (APPS == null)
			return;
		Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("example://item/1?a=b#c")).setClass(context, HomeActivity.class);
		intent.putExtra("ItemId", "x;y=z").putExtra("ItemIsUserView", true).putExtra("position", 5L);
		Activity activity = receive(intent.toUri(Intent.URI_INTENT_SCHEME), 10000);
		assertNotNull("not started", activity);
		Intent received = activity.getIntent();
		assertEquals(intent.getData(), received.getData());
		assertEquals("x;y=z", received.getStringExtra("ItemId"));
		assertTrue(received.getBooleanExtra("ItemIsUserView", false));
		assertEquals(5L, received.getLongExtra("position", 0));
		getInstrumentation().waitForIdleSync();
		activity.finish();
		getInstrumentation().waitForIdleSync();
		assertNull(receive(intent.setClass(context, PrivateActivity.class).toUri(Intent.URI_INTENT_SCHEME), 1000));
		assertNull(receive("intent:#Intent;i.bad=x;end", 1000));
		String link = "https://open.example.org/watch?id=a.1&time=auto";
		activity = receive(link, 10000);
		assertNotNull("link not started", activity);
		assertEquals(HomeActivity.class, activity.getClass());
		assertEquals(Intent.ACTION_VIEW, activity.getIntent().getAction());
		assertEquals(link, activity.getIntent().getDataString());
		getInstrumentation().waitForIdleSync();
		activity.finish();
		getInstrumentation().waitForIdleSync();
		assertNull(receive("https://private.example.org/watch", 1000));
		assertNull(receive("https://other.example.org/watch", 1000));
		assertNull(receive("intent://open.example.org/#Intent;scheme=https;action=android.intent.action.VIEW;package=org.example.peer;end", 1000));
	}

	private static ListView list(View view) {
		if (view instanceof ListView)
			return (ListView)view;
		for (int i = 0; view instanceof ViewGroup && i < ((ViewGroup)view).getChildCount(); i++) {
			ListView found = list(((ViewGroup)view).getChildAt(i));
			if (found != null)
				return found;
		}
		return null;
	}

	private int choose(final HomeActivity home, final Intent intent, final int row) throws Exception {
		Instrumentation.ActivityMonitor monitor = row < 0 ? null : getInstrumentation().addMonitor("android.atl.AtlHomeAccess", null, false);
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				home.startActivityForResult(intent, 1);
			}
		});
		if (monitor != null) {
			final Activity page = monitor.waitForActivityWithTimeout(10000);
			getInstrumentation().removeMonitor(monitor);
			getInstrumentation().waitForIdleSync();
			getInstrumentation().runOnMainSync(new Runnable() {
				@Override
				public void run() {
					ListView list = list(page.getWindow().getDecorView());
					list.performItemClick(list.getChildAt(row), row, row);
				}
			});
		}
		Integer result = home.results.poll(10, TimeUnit.SECONDS);
		assertNotNull("no result", result);
		return result;
	}

	public void testHomeAppIsSelectedOnThePage() throws Exception {
		if (APPS == null)
			return;
		RoleManager roles = context.getSystemService(RoleManager.class);
		HomeActivity home = launchActivity(context.getPackageName(), HomeActivity.class, null);
		try {
			assertNotNull(find(SAMSUNG));
			assertFalse(roles.isRoleHeld(RoleManager.ROLE_HOME));
			assertEquals(Activity.RESULT_OK, choose(home, roles.createRequestRoleIntent(RoleManager.ROLE_HOME), -1));
			assertTrue(roles.isRoleHeld(RoleManager.ROLE_HOME));
			context.startActivity(context.getPackageManager().getLeanbackLaunchIntentForPackage(SAMSUNG));
			assertTrue("the entry of Samsung Home changed the Home app", roles.isRoleHeld(RoleManager.ROLE_HOME));
			assertEquals(Activity.RESULT_OK, choose(home, roles.createRequestRoleIntent(RoleManager.ROLE_HOME), -1));
			assertEquals(Activity.RESULT_CANCELED, choose(home, roles.createRequestRoleIntent(RoleManager.ROLE_BROWSER), -1));
			assertEquals(Activity.RESULT_CANCELED, choose(home, new Intent(Settings.ACTION_HOME_SETTINGS), 1));
			assertFalse(roles.isRoleHeld(RoleManager.ROLE_HOME));
		} finally {
			home.finish();
		}
	}

	public void testOwnHomeEntrySelectsThisAppAndOnlyTheEntryGoesAway() throws Exception {
		if (APPS == null)
			return;
		RoleManager roles = context.getSystemService(RoleManager.class);
		HomeActivity home = launchActivity(context.getPackageName(), HomeActivity.class, null);
		BroadcastReceiver receiver = watchPackages();
		try {
			context.startActivity(packages.getLeanbackLaunchIntentForPackage(OWN_HOME));
			assertEquals(Intent.ACTION_PACKAGE_REMOVED + " " + OWN_HOME, events.poll(5, TimeUnit.SECONDS));
			assertTrue(roles.isRoleHeld(RoleManager.ROLE_HOME));
			assertNull(find(OWN_HOME));
			choose(home, new Intent(Settings.ACTION_HOME_SETTINGS), 1);
			assertEquals(Intent.ACTION_PACKAGE_ADDED + " " + OWN_HOME, events.poll(5, TimeUnit.SECONDS));
		} finally {
			context.unregisterReceiver(receiver);
			home.finish();
		}
	}

	public void testHomeStartsAgainAfterTheLastActivity() throws Exception {
		if (APPS == null)
			return;
		RoleManager roles = context.getSystemService(RoleManager.class);
		HomeActivity first = launchActivity(context.getPackageName(), HomeActivity.class, null);
		assertEquals(Activity.RESULT_OK, choose(first, roles.createRequestRoleIntent(RoleManager.ROLE_HOME), -1));
		getInstrumentation().waitForIdleSync();
		Instrumentation.ActivityMonitor monitor = getInstrumentation().addMonitor(HomeActivity.class.getName(), null, false);
		first.finish();
		Activity second = monitor.waitForActivityWithTimeout(10000);
		getInstrumentation().removeMonitor(monitor);
		assertNotNull("Home did not start again", second);
		assertNotSame(first, second);
		choose((HomeActivity)second, new Intent(Settings.ACTION_HOME_SETTINGS), 1);
		assertFalse(roles.isRoleHeld(RoleManager.ROLE_HOME));
		second.finish();
	}
}
