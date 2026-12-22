package test.junit;

import android.content.AttributionSource;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.ContextParams;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Process;
import android.util.AndroidRuntimeException;
import java.util.Collections;

public class ContextTest extends ActivityCase {
	private static final String NAME = "context_test";

	private LogActivity root;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		root = launch(LogActivity.class, "root");
	}

	public void testAttributionContext() throws Exception {
		Context tagged = context.createAttributionContext("tag");
		assertEquals("tag", tagged.getAttributionTag());
		assertEquals("tag", tagged.getAttributionSource().getAttributionTag());
		assertEquals(context.getPackageName(), tagged.getAttributionSource().getPackageName());
		assertEquals(Process.myUid(), tagged.getAttributionSource().getUid());
		assertEquals("tag", tagged.createConfigurationContext(new Configuration()).getAttributionTag());
		assertNull(tagged.createAttributionContext(null).getAttributionTag());
		assertNull(context.getAttributionTag());
	}

	public void testContextParams() throws Exception {
		AttributionSource next = new AttributionSource.Builder(Process.myUid()).setPackageName(context.getPackageName()).setAttributionTag("next").build();
		ContextParams params = new ContextParams.Builder().setAttributionTag("first").setNextAttributionSource(next).build();
		Context created = context.createContext(params);
		assertEquals("first", created.getAttributionTag());
		assertEquals("next", created.getParams().getNextAttributionSource().getAttributionTag());
		assertEquals("next", created.getAttributionSource().getNext().getAttributionTag());
		assertNotNull(context.getParams());
	}

	public void testDeviceProtectedStorageIsSeparate() throws Exception {
		Context device = context.createDeviceProtectedStorageContext();
		assertTrue(device.isDeviceProtectedStorage());
		assertFalse(context.isDeviceProtectedStorage());
		assertFalse(device.getDataDir().equals(context.getDataDir()));
		assertFalse(device.getFilesDir().equals(context.getFilesDir()));
		assertEquals(context.getExternalFilesDir(null), device.getExternalFilesDir(null));
		assertEquals(context.getApplicationInfo().deviceProtectedDataDir, device.getDataDir().getPath());
	}

	public void testMoveOfPreferences() throws Exception {
		Context device = context.createDeviceProtectedStorageContext();
		device.deleteSharedPreferences(NAME);
		context.getSharedPreferences(NAME, 0).edit().putInt("a", 4).commit();
		assertTrue(device.moveSharedPreferencesFrom(context, NAME));
		assertEquals(4, device.getSharedPreferences(NAME, 0).getInt("a", 0));
		assertEquals(0, context.getSharedPreferences(NAME, 0).getInt("a", 0));
		// A second move finds no file and keeps the target.
		assertTrue(device.moveSharedPreferencesFrom(context, NAME));
		assertEquals(4, device.getSharedPreferences(NAME, 0).getInt("a", 0));
		assertTrue(device.deleteSharedPreferences(NAME));
		assertEquals(0, device.getSharedPreferences(NAME, 0).getInt("a", 0));
	}

	public void testMoveOfDatabase() throws Exception {
		Context device = context.createDeviceProtectedStorageContext();
		device.deleteDatabase(NAME);
		SQLiteDatabase db = context.openOrCreateDatabase(NAME, 0, null);
		db.execSQL("CREATE TABLE IF NOT EXISTS t (a INTEGER)");
		db.close();
		assertTrue(device.moveDatabaseFrom(context, NAME));
		assertFalse(context.getDatabasePath(NAME).exists());
		assertTrue(device.getDatabasePath(NAME).exists());
		assertTrue(device.deleteDatabase(NAME));
	}

	public void testPermissionChecks() throws Exception {
		try {
			context.checkPermission(null, 1, 1);
			fail();
		} catch (IllegalArgumentException e) {
			assertEquals("permission is null", e.getMessage());
		}
		String unknown = "test.junit.UNKNOWN";
		assertEquals(PackageManager.PERMISSION_DENIED, context.checkSelfPermission(unknown));
		assertEquals(PackageManager.PERMISSION_GRANTED, context.checkPermission(unknown, 1, Process.ROOT_UID));
		assertEquals(PackageManager.PERMISSION_GRANTED, context.checkPermission(unknown, 1, Process.SYSTEM_UID));
		assertEquals(PackageManager.PERMISSION_DENIED, context.checkCallingPermission("android.permission.INTERNET"));
		assertEquals(PackageManager.PERMISSION_DENIED, context.getPackageManager().checkPermission(null, context.getPackageName()));
		try {
			context.enforceCallingOrSelfPermission(unknown, "message");
			fail();
		} catch (SecurityException e) {
			assertEquals("message: Neither user " + Process.myUid() + " nor current process has " + unknown + ".", e.getMessage());
		}
	}

	public void testUriPermissions() throws Exception {
		Uri unknown = Uri.parse("content://test.junit.unknown/1");
		int read = Intent.FLAG_GRANT_READ_URI_PERMISSION;
		int self = Process.myUid();
		assertEquals(PackageManager.PERMISSION_DENIED, context.checkUriPermission(unknown, Process.myPid(), self, read));
		assertEquals(PackageManager.PERMISSION_GRANTED, context.checkUriPermission(unknown, 1, Process.ROOT_UID, read));
		assertEquals(PackageManager.PERMISSION_GRANTED, context.checkUriPermission(unknown, null, null, Process.myPid(), self, read));
		assertEquals(PackageManager.PERMISSION_DENIED, context.checkUriPermission(unknown, "test.junit.NO", null, Process.myPid(), self, read));
		assertEquals(PackageManager.PERMISSION_DENIED, context.checkCallingUriPermission(unknown, read));
		int[] results = context.checkUriPermissions(Collections.singletonList(unknown), Process.myPid(), self, read);
		assertEquals(1, results.length);
		assertEquals(PackageManager.PERMISSION_DENIED, results[0]);
		try {
			context.enforceUriPermission(unknown, Process.myPid(), self, read, "message");
			fail();
		} catch (SecurityException e) {
			assertEquals("message: User " + self + " does not have read permission on " + unknown + ".", e.getMessage());
		}
	}

	public void testKindsOfContext() throws Exception {
		assertTrue(root.isUiContext());
		assertFalse(context.getApplicationContext().isUiContext());
		assertTrue(new ContextWrapper(root).isUiContext());
		Context configured = context.getApplicationContext().createConfigurationContext(new Configuration());
		assertFalse(configured.isUiContext());
	}

	public void testStartActivitiesFromActivity() throws Exception {
		root.startActivities(new Intent[] {LogActivity.intent(root, LogActivity.class, "below"), LogActivity.intent(root, LogActivity.class, "above")});
		awaitLog("above", CREATED);
		finish(LogActivity.last("above"));
		awaitLog("below", CREATED);
		finish(LogActivity.last("below"));
	}

	public void testStartActivitiesNeedsNewTask() throws Exception {
		try {
			context.getApplicationContext().startActivities(new Intent[] {LogActivity.intent(context, LogActivity.class, "a")});
			fail();
		} catch (AndroidRuntimeException e) {
			assertTrue(e.getMessage().startsWith("Calling startActivities() from outside of an Activity"));
		}
	}

	private static class LoggingContext extends ContextWrapper {
		final StringBuilder log = new StringBuilder();

		LoggingContext(Context base) {
			super(base);
		}

		@Override
		public void sendBroadcast(Intent intent) {
			log.append("send ");
		}

		@Override
		public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter) {
			log.append("register ");
			return null;
		}

		@Override
		public void startActivity(Intent intent) {
			log.append("start ");
		}

		@Override
		public SharedPreferences getSharedPreferences(String name, int mode) {
			log.append("preferences ");
			return super.getSharedPreferences(name, mode);
		}
	}

	public void testWrapperCallsItsBase() throws Exception {
		LoggingContext base = new LoggingContext(context);
		ContextWrapper wrapper = new ContextWrapper(base);
		wrapper.sendBroadcast(new Intent("a"));
		wrapper.registerReceiver(null, new IntentFilter("a"));
		wrapper.startActivity(new Intent("a"));
		wrapper.getSharedPreferences(NAME, 0);
		assertEquals("send register start preferences ", base.log.toString());
	}

	public void testReceiverGetsTheContext() throws Exception {
		final Context[] received = new Context[1];
		BroadcastReceiver receiver = new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				synchronized (received) {
					received[0] = context;
					received.notifyAll();
				}
			}
		};
		root.registerReceiver(receiver, new IntentFilter("test.junit.CONTEXT"));
		root.sendBroadcast(new Intent("test.junit.CONTEXT").setPackage(root.getPackageName()));
		synchronized (received) {
			if (received[0] == null)
				received.wait(5000);
		}
		root.unregisterReceiver(receiver);
		assertSame(root, received[0]);
	}
}
