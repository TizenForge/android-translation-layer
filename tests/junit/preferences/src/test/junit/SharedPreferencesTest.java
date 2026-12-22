package test.junit;

import android.app.Activity;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.test.InstrumentationTestCase;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public class SharedPreferencesTest extends InstrumentationTestCase {
	private static final String NAME = "test";
	private static final LinkedBlockingQueue<String> flushed = new LinkedBlockingQueue<>();

	private final List<String> events = new ArrayList<>();
	private final SharedPreferences.OnSharedPreferenceChangeListener listener = new SharedPreferences.OnSharedPreferenceChangeListener() {
		@Override
		public void onSharedPreferenceChanged(SharedPreferences changed, String key) {
			assertSame(preferences, changed);
			assertSame(Looper.getMainLooper(), Looper.myLooper());
			events.add(key);
		}
	};
	private SharedPreferences preferences;

	private static File file(Context context) {
		return new File(context.getDataDir(), "shared_prefs/" + NAME + ".xml");
	}

	private static boolean fileHas(Context context, String key) {
		try {
			return new String(Files.readAllBytes(file(context).toPath()), "UTF-8").contains("name=\"" + key + "\"");
		} catch (IOException e) {
			return false;
		}
	}

	// The next message of the main thread must find the data in the file.
	private static void applyAndCheck(final Context context, final String key) {
		context.getSharedPreferences(NAME, Context.MODE_PRIVATE).edit().putString(key, "1").apply();
		new Handler(Looper.getMainLooper()).postAtFrontOfQueue(new Runnable() {
			@Override
			public void run() {
				flushed.add(key + " " + fileHas(context, key));
			}
		});
	}

	public static class TestActivity extends Activity {
		@Override
		protected void onStop() {
			super.onStop();
			applyAndCheck(this, "activity stop");
		}
	}

	public static class TestService extends Service {
		@Override
		public int onStartCommand(Intent intent, int flags, int startId) {
			applyAndCheck(this, "service start");
			return START_NOT_STICKY;
		}

		@Override
		public void onDestroy() {
			applyAndCheck(this, "service stop");
		}

		@Override
		public IBinder onBind(Intent intent) {
			return null;
		}
	}

	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		flushed.clear();
		preferences = context().getSharedPreferences(NAME, Context.MODE_PRIVATE);
		assertTrue(preferences.edit().clear().commit());
		getInstrumentation().waitForIdleSync();
		preferences.registerOnSharedPreferenceChangeListener(listener);
	}

	@Override
	protected void tearDown() throws Exception {
		preferences.unregisterOnSharedPreferenceChangeListener(listener);
		super.tearDown();
	}

	private static SharedPreferences.Editor put(SharedPreferences.Editor editor, String... keys) {
		for (String key : keys)
			editor.putString(key, "1");
		return editor;
	}

	private void assertEvents(final String expected, final SharedPreferences.Editor editor, final boolean commit) {
		getInstrumentation().waitForIdleSync();
		events.clear();
		final String[] atOnce = new String[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				if (commit)
					editor.commit();
				else
					editor.apply();
				atOnce[0] = events.toString();
			}
		});
		assertEquals(expected, atOnce[0]);
	}

	public void testCommitWritesTheFileAtOnce() {
		assertTrue(put(preferences.edit(), "a").commit());
		assertTrue(fileHas(context(), "a"));
		assertFalse(new File(file(context()) + ".bak").exists());
	}

	public void testCommitWritesAnEarlierApply() {
		put(preferences.edit(), "a").apply();
		assertTrue(put(preferences.edit(), "b").commit());
		assertTrue(fileHas(context(), "a"));
		assertTrue(fileHas(context(), "b"));
	}

	public void testApplyChangesTheMemoryAtOnce() {
		for (int i = 0; i < 50; i++) {
			preferences.edit().putInt("n", i).apply();
			assertEquals(i, preferences.getInt("n", -1));
		}
	}

	public void testListenerGetsTheChangedKeysInReverseOrder() {
		assertEvents("[z, y, x]", put(preferences.edit(), "x", "y", "z").remove("missing"), false);
		assertEvents("[]", put(preferences.edit(), "x"), true);
		assertEvents("[x]", preferences.edit().remove("x"), true);
		assertNull(preferences.getString("x", null));
	}

	public void testUnregisteredListenerGetsNothing() {
		preferences.unregisterOnSharedPreferenceChangeListener(listener);
		assertEvents("[]", put(preferences.edit(), "x"), true);
	}

	public void testClearGivesANullKey() {
		put(preferences.edit(), "x", "y").commit();
		assertEvents("[null]", preferences.edit().clear(), true);
		assertEvents("[null]", preferences.edit().clear(), true);
		assertEvents("[null]", preferences.edit().clear(), false);
		assertEvents("[null, k]", put(preferences.edit(), "k").clear(), false);
		assertEquals("{k=1}", new TreeMap<String, Object>(preferences.getAll()).toString());
		assertEvents("[k]", put(preferences.edit(), "k").remove("k"), false);
	}

	public void testWorkerThreadPostsTheEvent() {
		final boolean[] early = new boolean[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				Thread worker = new Thread() {
					@Override
					public void run() {
						put(preferences.edit(), "applied").apply();
						put(preferences.edit(), "committed").commit();
					}
				};
				worker.start();
				try {
					worker.join();
				} catch (InterruptedException e) {
					throw new AssertionError(e);
				}
				early[0] = !events.isEmpty();
			}
		});
		getInstrumentation().waitForIdleSync();
		assertFalse(early[0]);
		assertEquals("[applied, committed]", events.toString());
	}

	private void assertFlushed(String key) throws Exception {
		assertEquals(key + " true", flushed.poll(10, TimeUnit.SECONDS));
	}

	public void testStopOfAnActivityWritesTheFile() throws Exception {
		Intent intent = new Intent(context(), TestActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		getInstrumentation().startActivitySync(intent).finish();
		assertFlushed("activity stop");
	}

	public void testStartAndStopOfAServiceWriteTheFile() throws Exception {
		Intent intent = new Intent(context(), TestService.class);
		context().startService(intent);
		assertFlushed("service start");
		context().stopService(intent);
		assertFlushed("service stop");
	}
}
