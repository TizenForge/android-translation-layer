package test.junit;

import android.os.Bundle;

public class ActivityRecreateTest extends ActivityCase {
	public static class RetainActivity extends LogActivity {
		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			add("last:" + getLastNonConfigurationInstance());
		}

		@Override
		protected void onResume() {
			super.onResume();
			add("last:" + getLastNonConfigurationInstance());
		}

		@Override
		public Object onRetainNonConfigurationInstance() {
			add("retain:" + isChangingConfigurations());
			return "kept";
		}

		@Override
		protected void onDestroy() {
			super.onDestroy();
			if (isChangingConfigurations() && !isFinishing())
				add("changing");
		}
	}

	public static class FinishSecondActivity extends LogActivity {
		static int count;

		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			if (++count == 2)
				finish();
		}
	}

	private void recreate(final LogActivity activity) {
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.recreate();
			}
		});
	}

	public void testRecreateRestoresTheState() {
		final LogActivity activity = LogActivity.class.cast(getInstrumentation().startActivitySync(LogActivity.intent(context, RetainActivity.class, "a").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK)));
		awaitLog("a", "create:null,last:null,start,postCreate:null,resume,last:null");
		clearLog("a");
		recreate(activity);
		awaitLog("a", "pause,stop,save,retain:true,destroy,changing,create:42,last:kept,start,restore:42,postCreate:42,resume,last:null");
		assertNotSame(activity, LogActivity.last("a"));
		assertTrue(activity.isDestroyed());
	}

	public void testRecreateBelowAnotherActivityStopsAgain() {
		LogActivity below = launch(LogActivity.class, "below");
		startFrom(below, LogActivity.intent(context, LogActivity.class, "top"));
		awaitLog("top", CREATED);
		awaitLog("below", CREATED + ",pause,stop,save");
		clearLog("below");
		recreate(below);
		awaitLog("below", "destroy,create:42,start,restore:42,postCreate:42,resume,pause,stop,save");
		finish(LogActivity.last("top"));
		awaitLog("below", "destroy,create:42,start,restore:42,postCreate:42,resume,pause,stop,save,restart,start,resume");
	}

	public void testFinishInTheSecondOnCreate() {
		FinishSecondActivity.count = 0;
		recreate(launch(FinishSecondActivity.class, "a"));
		awaitLog("a", CREATED + ",pause,stop,save,destroy,create:42,destroy");
	}
}
