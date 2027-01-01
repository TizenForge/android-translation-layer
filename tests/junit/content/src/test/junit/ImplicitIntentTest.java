package test.junit;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.test.InstrumentationTestCase;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The implicit intents that go to another installed Android app. Android has no wrappers of ATL, so the tests end at once there.
 * The desktop build simulates the other apps with the list of ATLTV_APPS, as the launcher tests do.
 */
public class ImplicitIntentTest extends InstrumentationTestCase {
	private static final String APPS = System.getenv("ATLTV_APPS");
	private static final String PLAYER = "test.conf.player";
	private static final String HIGH = "test.conf.player2";

	public static class Caller extends Activity {
		final List<String> results = Collections.synchronizedList(new ArrayList<String>());

		@Override
		protected void onActivityResult(int requestCode, int resultCode, Intent data) {
			results.add(requestCode + " " + resultCode + " " + (data == null ? null : data.getAction()));
		}
	}

	private Context context;
	private PackageManager packages;
	private Caller caller;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		packages = context.getPackageManager();
		// The first query loads the list of apps, so a later change of the file is an event of the host.
		if (APPS != null)
			packages.queryIntentActivities(new Intent(Intent.ACTION_MAIN), 0);
	}

	@Override
	protected void tearDown() throws Exception {
		if (APPS != null)
			show();
		if (caller != null)
			caller.finish();
		super.tearDown();
	}

	private File asset(String name) throws IOException {
		File file = new File(context.getFilesDir(), name);
		try (InputStream in = context.getAssets().open(name); FileOutputStream out = new FileOutputStream(file)) {
			byte[] buffer = new byte[8192];
			for (int count; (count = in.read(buffer)) > 0; )
				out.write(buffer, 0, count);
		}
		return file;
	}

	private static String line(String packageName, File apk) {
		return packageName + "\t" + packageName + "\t\t0\t" + apk.getAbsolutePath() + "\t0";
	}

	private void show(final String... apps) throws IOException {
		try (FileWriter out = new FileWriter(APPS)) {
			for (String app : apps)
				out.write(app + "\n");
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

	private static Intent video() {
		return new Intent(Intent.ACTION_VIEW).setType("video/*");
	}

	private static Intent share() {
		return new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "text");
	}

	private static List<String> components(List<ResolveInfo> infos) {
		List<String> names = new ArrayList<String>();
		for (ResolveInfo info : infos)
			names.add(info.activityInfo.packageName + "/" + info.activityInfo.name);
		return names;
	}

	private void startForResult(final Intent intent, final int code) {
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				caller.startActivityForResult(intent, code);
			}
		});
	}

	public void testTypedViewResolvesToAnInstalledPlayer() throws Exception {
		if (APPS == null)
			return;
		show(line(PLAYER, asset("player.apk")));
		ResolveInfo info = packages.resolveActivity(video(), PackageManager.MATCH_DEFAULT_ONLY);
		assertNotNull(info);
		assertEquals(PLAYER + "/" + PLAYER + ".PlayerActivity", info.activityInfo.packageName + "/" + info.activityInfo.name);
		assertEquals(Collections.singletonList(PLAYER + "/" + PLAYER + ".PlayerActivity"),
			components(packages.queryIntentActivities(video(), PackageManager.MATCH_DEFAULT_ONLY)));
	}

	public void testPriorityChoosesTheFirstOtherApp() throws Exception {
		if (APPS == null)
			return;
		show(line(PLAYER, asset("player.apk")), line(HIGH, asset("player-high.apk")));
		List<String> names = components(packages.queryIntentActivities(video(), PackageManager.MATCH_DEFAULT_ONLY));
		assertEquals(2, names.size());
		assertEquals(HIGH + "/" + HIGH + ".PlayerActivity", names.get(0));
		assertEquals(PLAYER + "/" + PLAYER + ".PlayerActivity", names.get(1));
		ResolveInfo info = packages.resolveActivity(video(), PackageManager.MATCH_DEFAULT_ONLY);
		assertEquals(HIGH, info.activityInfo.packageName);
	}

	public void testTheAppAndATLGoBeforeAnotherApp() throws Exception {
		if (APPS == null)
			return;
		show(line(PLAYER, asset("player.apk")));
		// This app has a SEND filter of text/plain, so resolveActivity of this app keeps its own activity.
		ResolveInfo own = packages.resolveActivity(share(), PackageManager.MATCH_DEFAULT_ONLY);
		assertEquals(context.getPackageName(), own.activityInfo.packageName);
		List<String> names = components(packages.queryIntentActivities(share(), PackageManager.MATCH_DEFAULT_ONLY));
		assertEquals(2, names.size());
		assertEquals(context.getPackageName() + "/test.junit.IntentResolutionTest$ShareActivity", names.get(0));
		assertEquals(PLAYER + "/" + PLAYER + ".PlayerActivity", names.get(1));
		// A page of ATL, here the document picker, goes before another app that takes the same intent.
		Intent documents = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
		ResolveInfo picker = packages.resolveActivity(documents, PackageManager.MATCH_DEFAULT_ONLY);
		assertNotNull(picker);
		assertEquals("atl", picker.activityInfo.packageName);
	}

	public void testStartReachesAnInstalledPlayer() throws Exception {
		if (APPS == null)
			return;
		show(line(PLAYER, asset("player.apk")));
		Intent start = new Intent(context, Caller.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		caller = (Caller)getInstrumentation().startActivitySync(start);
		startForResult(video(), 61);
		Wait.forSize(caller.results, 1);
		assertEquals("[61 0 null]", caller.results.toString());
		// The context that is not an activity starts the player too.
		context.startActivity(video().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
		// The chooser starts the only match as if the user picked it.
		startForResult(Intent.createChooser(video(), "Open"), 62);
		Wait.forSize(caller.results, 2);
		assertEquals("[61 0 null, 62 0 null]", caller.results.toString());
	}

	public void testShareReachesAnInstalledApp() throws Exception {
		if (APPS == null)
			return;
		show(line(PLAYER, asset("player.apk")));
		Intent start = new Intent(context, Caller.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		caller = (Caller)getInstrumentation().startActivitySync(start);
		startForResult(share(), 71);
		Wait.forSize(caller.results, 1);
		assertEquals("[71 0 null]", caller.results.toString());
		context.startActivity(share().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
	}
}
