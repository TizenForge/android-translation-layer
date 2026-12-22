package test.junit;

import android.app.Activity;
import android.app.Application;
import android.app.Fragment;
import android.content.Intent;
import android.os.Bundle;

public class ActivityLifecycleCallbacksTest extends ActivityCase {
	private static final EventLog events = new EventLog();

	public static class CallbacksActivity extends LogActivity {
		@Override
		protected void onCreate(Bundle state) {
			registerActivityLifecycleCallbacks(new Callbacks("A", this));
			registerActivityLifecycleCallbacks(new Callbacks("B", this));
			getApplication().registerActivityLifecycleCallbacks(new Callbacks("C", this));
			super.onCreate(state);
		}
	}

	public static class FragmentActivity extends Activity {
		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			getFragmentManager().beginTransaction().add(new EventFragment(), "f").commit();
			getFragmentManager().executePendingTransactions();
		}

		@Override
		protected void onStart() {
			events.add("start<");
			super.onStart();
			events.add("start>");
		}

		@Override
		protected void onResume() {
			events.add("resume<");
			super.onResume();
			events.add("resume>");
		}

		@Override
		protected void onPause() {
			events.add("pause<");
			super.onPause();
			events.add("pause>");
		}

		@Override
		protected void onStop() {
			events.add("stop<");
			super.onStop();
			events.add("stop>");
		}

		@Override
		protected void onDestroy() {
			events.add("destroy<");
			super.onDestroy();
			events.add("destroy>");
		}
	}

	public static class EventFragment extends Fragment {
		@Override
		public void onCreate(Bundle state) {
			super.onCreate(state);
			events.add("f.create");
		}

		@Override
		public void onActivityCreated(Bundle state) {
			super.onActivityCreated(state);
			events.add("f.activityCreated");
		}

		@Override
		public void onStart() {
			super.onStart();
			events.add("f.start");
		}

		@Override
		public void onResume() {
			super.onResume();
			events.add("f.resume");
		}

		@Override
		public void onPause() {
			super.onPause();
			events.add("f.pause");
		}

		@Override
		public void onStop() {
			super.onStop();
			events.add("f.stop");
		}

		@Override
		public void onDestroy() {
			super.onDestroy();
			events.add("f.destroy");
		}
	}

	static class Callbacks implements Application.ActivityLifecycleCallbacks {
		final String name;
		final Activity only;

		Callbacks(String name, Activity only) {
			this.name = name;
			this.only = only;
		}

		private void add(Activity activity, String event) {
			if (activity == only)
				events.add(name + "." + event);
		}

		@Override
		public void onActivityPreCreated(Activity activity, Bundle state) {
			add(activity, "preCreated");
		}

		@Override
		public void onActivityCreated(Activity activity, Bundle state) {
			add(activity, "created");
		}

		@Override
		public void onActivityPostCreated(Activity activity, Bundle state) {
			add(activity, "postCreated");
		}

		@Override
		public void onActivityPreStarted(Activity activity) {
			add(activity, "preStarted");
		}

		@Override
		public void onActivityStarted(Activity activity) {
			add(activity, "started");
		}

		@Override
		public void onActivityPostStarted(Activity activity) {
			add(activity, "postStarted");
		}

		@Override
		public void onActivityPreResumed(Activity activity) {
			add(activity, "preResumed");
		}

		@Override
		public void onActivityResumed(Activity activity) {
			add(activity, "resumed");
		}

		@Override
		public void onActivityPostResumed(Activity activity) {
			add(activity, "postResumed");
		}

		@Override
		public void onActivityPrePaused(Activity activity) {
			add(activity, "prePaused");
		}

		@Override
		public void onActivityPaused(Activity activity) {
			add(activity, "paused");
		}

		@Override
		public void onActivityPostPaused(Activity activity) {
			add(activity, "postPaused");
		}

		@Override
		public void onActivityPreStopped(Activity activity) {
			add(activity, "preStopped");
		}

		@Override
		public void onActivityStopped(Activity activity) {
			add(activity, "stopped");
		}

		@Override
		public void onActivityPostStopped(Activity activity) {
			add(activity, "postStopped");
		}

		@Override
		public void onActivitySaveInstanceState(Activity activity, Bundle state) {
		}

		@Override
		public void onActivityPreDestroyed(Activity activity) {
			add(activity, "preDestroyed");
		}

		@Override
		public void onActivityDestroyed(Activity activity) {
			add(activity, "destroyed");
		}

		@Override
		public void onActivityPostDestroyed(Activity activity) {
			add(activity, "postDestroyed");
			if (activity == only && name.equals("C"))
				activity.getApplication().unregisterActivityLifecycleCallbacks(this);
		}
	}

	private static String order(String order, String event) {
		StringBuilder events = new StringBuilder();
		for (int i = 0; i < order.length(); i++)
			events.append(i == 0 ? "" : ",").append(order.charAt(i)).append('.').append(event);
		return events.toString();
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		events.clear();
	}

	public void testCallbacksOfAnActivityAndItsApplication() {
		LogActivity activity = launch(CallbacksActivity.class, "a");
		events.await(order("CAB", "created") + "," + order("ABC", "postCreated") + "," + order("CAB", "preStarted") + "," + order("CAB", "started") + "," + order("ABC", "postStarted")
		             + "," + order("CAB", "preResumed") + "," + order("CAB", "resumed") + "," + order("ABC", "postResumed"));
		events.clear();
		finish(activity);
		events.await(order("CBA", "prePaused") + "," + order("BAC", "paused") + "," + order("BAC", "postPaused") + "," + order("CBA", "preStopped") + "," + order("BAC", "stopped") + "," + order("BAC", "postStopped")
		             + "," + order("CBA", "preDestroyed") + "," + order("BAC", "destroyed") + "," + order("BAC", "postDestroyed"));
	}

	public void testFragmentFollowsItsActivity() {
		final Activity activity = getInstrumentation().startActivitySync(new Intent(context, FragmentActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
		events.await("f.create,f.activityCreated,start<,start>,f.start,resume<,resume>,f.resume");
		events.clear();
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.finish();
			}
		});
		events.await("f.pause,pause<,pause>,f.stop,stop<,stop>,f.destroy,destroy<,destroy>");
	}
}
