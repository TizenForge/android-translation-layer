package test.junit;

import android.app.Activity;
import android.app.Service;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ComponentInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.IBinder;
import android.test.InstrumentationTestCase;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class IntentResolutionTest extends InstrumentationTestCase {
	private static final String ACTION = "test.junit.ACTION";
	private static final String ORDER = "test.junit.ORDER";
	private static final List<String> created = Collections.synchronizedList(new ArrayList<String>());

	public static class CallerActivity extends Activity {
		final List<String> results = Collections.synchronizedList(new ArrayList<String>());

		@Override
		protected void onActivityResult(int requestCode, int resultCode, Intent data) {
			results.add(requestCode + " " + resultCode + " " + (data == null ? null : data.getAction()));
		}
	}

	private static class ResultActivity extends Activity {
		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			created.add(getClass().getSimpleName());
			setResult(RESULT_OK, new Intent("picked"));
			finish();
		}
	}

	public static class ActionActivity extends ResultActivity {
	}

	public static class NoDefaultActivity extends ResultActivity {
	}

	public static class WebActivity extends ResultActivity {
	}

	public static class VideoActivity extends ResultActivity {
	}

	public static class ShareActivity extends ResultActivity {
	}

	public static class LowReceiver extends BroadcastReceiver {
		@Override
		public void onReceive(Context context, Intent intent) {
		}
	}

	public static class HighReceiver extends LowReceiver {
	}

	public static class TypedService extends Service {
		@Override
		public IBinder onBind(Intent intent) {
			return null;
		}
	}

	private CallerActivity caller;

	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	private PackageManager packages() {
		return context().getPackageManager();
	}

	private Intent own(Intent intent) {
		return intent.setPackage(context().getPackageName());
	}

	private static Intent web(String host) {
		return new Intent(Intent.ACTION_VIEW, Uri.parse("http://" + host + "/path"));
	}

	private static Intent share() {
		return new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "text");
	}

	private void assertResolves(Class<?> expected, Intent intent, int flags) {
		ResolveInfo info = packages().resolveActivity(intent, flags);
		assertEquals(expected == null ? null : expected.getName(), info == null ? null : info.activityInfo.name);
	}

	public void testPackageManagerAppliesTheFilterRules() {
		int defaultOnly = PackageManager.MATCH_DEFAULT_ONLY;
		assertResolves(ActionActivity.class, new Intent(ACTION), defaultOnly);
		assertResolves(ActionActivity.class, own(new Intent()), defaultOnly);
		assertResolves(NoDefaultActivity.class, own(new Intent("test.junit.NO_DEFAULT")), 0);
		assertResolves(null, own(new Intent("test.junit.NO_DEFAULT")), defaultOnly);
		assertResolves(null, own(new Intent(ACTION, Uri.parse("http://junit.example.com"))), 0);
		assertResolves(null, own(new Intent(ACTION).addCategory("test.junit.CATEGORY")), 0);
		assertResolves(WebActivity.class, own(web("junit.example.com")), defaultOnly);
		assertResolves(null, own(web("other.example.com")), 0);
		assertResolves(null, new Intent(), 0);
		assertResolves(null, new Intent(), defaultOnly);
	}

	public void testIntentResolvesToADefaultActivity() {
		assertEquals(new ComponentName(context(), WebActivity.class), own(web("junit.example.com")).resolveActivity(packages()));
		assertEquals(new ComponentName(context(), NoDefaultActivity.class), new Intent(context(), NoDefaultActivity.class).resolveActivity(packages()));
		assertNull(own(new Intent("test.junit.NO_DEFAULT")).resolveActivity(packages()));
	}

	public void testMalformedChooserDoesNotCrash() {
		Intent[] choosers = {
			new Intent(Intent.ACTION_CHOOSER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
			new Intent(Intent.ACTION_CHOOSER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(Intent.EXTRA_INTENT, "not an intent"),
		};
		for (Intent chooser : choosers) {
			try {
				context().startActivity(chooser);
			} catch (ActivityNotFoundException expected) {
				// ATL has no chooser and no target to start.
			}
		}
	}

	public void testSystemPagesResolve() {
		Intent[] intents = {
			new Intent(android.provider.Settings.ACTION_SETTINGS),
			new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
			new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),
		};
		for (Intent intent : intents) {
			ResolveInfo info = packages().resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
			assertNotNull(intent.toString(), info);
			assertFalse(context().getPackageName().equals(info.activityInfo.packageName));
			assertTrue(info.activityInfo.exported);
			assertNotNull(info.loadLabel(packages()));
			assertFalse(packages().queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).isEmpty());
		}
	}

	public void testTypedVideoIntentReachesItsActivity() {
		Intent video = new Intent(Intent.ACTION_VIEW)
		    .setDataAndType(Uri.parse("http://junit.example.com/video"), "video/*");
		List<ResolveInfo> infos = packages().queryIntentActivities(video, PackageManager.MATCH_DEFAULT_ONLY);
		boolean found = false;
		for (ResolveInfo info : infos)
			found |= VideoActivity.class.getName().equals(info.activityInfo.name);
		assertTrue(found);

		Intent[] webIntents = {
			new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("http://junit.example.com/page"), "text/html"),
			new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("http://junit.example.com/page"), "*/*"),
			web("junit.example.com"),
		};
		for (Intent intent : webIntents)
			assertFalse(packages().queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).isEmpty());
	}

	public void testServiceOfAnotherPackageIsNotFound() {
		assertTrue(packages().queryIntentServices(new Intent(ACTION).setPackage("test.junit.unknown"), 0).isEmpty());
		assertNull(packages().resolveService(new Intent("test.junit.NO_SERVICE"), 0));
	}

	public void testUnknownProviderActionHasNoProvider() {
		assertEquals(0, packages().queryIntentContentProviders(new Intent("test.junit.NO_PROVIDER"), 0).size());
	}

	private static String describe(List<ResolveInfo> infos) {
		StringBuilder text = new StringBuilder();
		for (ResolveInfo info : infos) {
			ComponentInfo component = info.activityInfo != null ? info.activityInfo : info.serviceInfo;
			text.append(component.name.replaceAll(".*[.$]", "")).append(' ').append(info.priority).append("\n");
		}
		return text.toString();
	}

	public void testActivitiesComeInTheOrderOfTheirFilters() {
		Intent intent = own(new Intent(ORDER, Uri.parse("order:1")));
		assertEquals("High 0\nPlain 0\nTwice 0\nLow -5\n", describe(packages().queryIntentActivities(intent, 0)));
		assertEquals("Twice 0\nHigh 0\nLow -5\n", describe(packages().queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)));
	}

	public void testAMatchHasItsFilterOnRequest() {
		Intent intent = own(web("junit.example.com"));
		ResolveInfo info = packages().queryIntentActivities(intent, PackageManager.GET_RESOLVED_FILTER).get(0);
		assertEquals("junit.example.com", info.filter.getDataAuthority(0).getHost());
		assertEquals(IntentFilter.MATCH_CATEGORY_HOST, info.match & IntentFilter.MATCH_CATEGORY_MASK);
		assertNull(packages().queryIntentActivities(intent, 0).get(0).filter);
		info = packages().resolveActivity(new Intent(context(), WebActivity.class), PackageManager.GET_RESOLVED_FILTER);
		assertNull(info.filter);
		assertEquals(0, info.match);
	}

	public void testReceiversComeInTheOrderOfTheirPriority() {
		assertEquals("HighReceiver 9\nLowReceiver 1\n", describe(packages().queryBroadcastReceivers(own(new Intent(ORDER)), 0)));
		assertEquals("LowReceiver 0\n", describe(packages().queryBroadcastReceivers(new Intent(context(), LowReceiver.class), 0)));
		assertEquals(0, packages().queryBroadcastReceivers(own(new Intent("test.junit.NONE")), 0).size());
	}

	public void testServiceMustMatchTheType() {
		assertEquals(0, packages().queryIntentServices(own(new Intent(ORDER)), 0).size());
		assertEquals("TypedService 3\n", describe(packages().queryIntentServices(own(new Intent(ORDER)).setType("text/plain"), 0)));
		assertEquals("TypedService 3\n", describe(Collections.singletonList(packages().resolveService(own(new Intent(ORDER)).setType("text/plain"), 0))));
	}

	private void startCaller() {
		created.clear();
		Intent intent = new Intent(context(), CallerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		caller = (CallerActivity)getInstrumentation().startActivitySync(intent);
	}

	@Override
	protected void tearDown() throws Exception {
		if (caller != null)
			caller.finish();
		super.tearDown();
	}

	private void startForResult(final Intent intent, final int code) {
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				caller.startActivityForResult(intent, code);
			}
		});
	}

	private void closeStarted(final int code) {
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				caller.finishActivity(code);
			}
		});
	}

	public void testEmptyIntentStartsNothing() throws Exception {
		startCaller();
		final List<String> errors = new ArrayList<>();
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				try {
					caller.startActivity(new Intent());
				} catch (ActivityNotFoundException e) {
					errors.add("start");
				}
				try {
					caller.startActivityForResult(new Intent(), 31);
				} catch (ActivityNotFoundException e) {
					errors.add("start for result");
				}
			}
		});
		assertEquals("[start, start for result]", errors.toString());
		Wait.forSize(caller.results, 1);
		assertEquals("[31 0 null]", caller.results.toString());
		assertEquals("[]", created.toString());
	}

	public void testOwnActionAndOwnPackageStartTheActivity() throws Exception {
		startCaller();
		startForResult(new Intent(ACTION), 20);
		Wait.forSize(caller.results, 1);
		startForResult(own(new Intent()), 24);
		Wait.forSize(caller.results, 2);
		assertEquals("[20 -1 picked, 24 -1 picked]", caller.results.toString());
		assertEquals("[ActionActivity, ActionActivity]", created.toString());
	}

	public void testChooserGivesTheResultOfTheOnlyActivity() throws Exception {
		startCaller();
		startForResult(Intent.createChooser(own(web("junit.example.com")), "Open"), 42);
		Wait.forSize(caller.results, 1);
		assertEquals("[42 -1 picked]", caller.results.toString());
		assertEquals("[WebActivity]", created.toString());
	}

	private void assertGoesToAnotherApp(Intent intent, int code) throws Exception {
		startCaller();
		startForResult(intent, code);
		closeStarted(code);
		startForResult(new Intent(ACTION), 20);
		Wait.forSize(caller.results, 2);
		Collections.sort(caller.results);
		assertEquals("[20 -1 picked, " + code + " 0 null]", caller.results.toString());
		assertEquals("[ActionActivity]", created.toString());
		caller.finish();
	}

	public void testWebAndShareIntentsGoToAnotherApp() throws Exception {
		assertGoesToAnotherApp(web("junit.example.com"), 21);
		assertGoesToAnotherApp(share(), 22);
		assertGoesToAnotherApp(Intent.createChooser(share(), "Share"), 23);
	}

	public void testClosedDocumentPickerGivesACanceledResult() throws Exception {
		startCaller();
		String[] actions = {Intent.ACTION_OPEN_DOCUMENT, Intent.ACTION_GET_CONTENT};
		for (String action : actions) {
			startForResult(new Intent(action).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 51);
			closeStarted(51);
			Wait.forSize(caller.results, 1);
			assertEquals("[51 0 null]", caller.results.toString());
			caller.results.clear();
		}
	}
}
