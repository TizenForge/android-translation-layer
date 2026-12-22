package test.junit;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;

public class ActivityResultTest extends ActivityCase {
	public static class RootActivity extends LogActivity {
		@Override
		public void onUserInteraction() {
			add("interaction");
		}

		@Override
		protected void onUserLeaveHint() {
			add("leaveHint");
		}
	}

	public static class ResultActivity extends LogActivity {
		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			setResult(1);
			setResult(2, new Intent().putExtra("x", 2));
			finish();
			setResult(3);
		}
	}

	public static class FinishedActivity extends LogActivity {
		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			finish();
		}
	}

	private LogActivity root;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		root = launch(RootActivity.class, "root");
		clearLog("root");
	}

	private void startForResult(final Intent intent, final int request) {
		onMain(new Runnable() {
			@Override
			public void run() {
				root.startActivityForResult(intent, request);
			}
		});
	}

	public void testLastResultBeforeFinishWins() {
		startForResult(LogActivity.intent(context, ResultActivity.class, "child"), 7);
		awaitLog("root", "interaction,leaveHint,pause,result:7:2:2,resume");
	}

	public void testFinishWithoutAResultIsCancelled() {
		startForResult(LogActivity.intent(context, FinishedActivity.class, "child"), 8);
		awaitLog("root", "interaction,leaveHint,pause,result:8:0,resume");
		awaitLog("child", "create:null,destroy");
	}

	public void testNegativeRequestCodeGivesNoResult() {
		startForResult(LogActivity.intent(context, ResultActivity.class, "child"), -1);
		awaitLog("root", "interaction,leaveHint,pause,resume");
	}

	public void testNoUserActionFlagSkipsTheLeaveHint() {
		startFrom(root, LogActivity.intent(context, FinishedActivity.class, "child").addFlags(Intent.FLAG_ACTIVITY_NO_USER_ACTION));
		awaitLog("root", "pause,resume");
	}

	public void testMissingActivityThrowsAndCancels() {
		final boolean[] thrown = {false};
		onMain(new Runnable() {
			@Override
			public void run() {
				try {
					root.startActivityForResult(new Intent("test.junit.NO_SUCH_ACTION"), 9);
				} catch (ActivityNotFoundException e) {
					thrown[0] = true;
				}
			}
		});
		assertTrue(thrown[0]);
		awaitLog("root", "pause,result:9:0,resume");
	}

	public void testFinishAffinityWithAResultThrows() {
		startForResult(LogActivity.intent(context, LogActivity.class, "child"), 12);
		awaitLog("child", CREATED);
		final boolean[] thrown = {false};
		onMain(new Runnable() {
			@Override
			public void run() {
				LogActivity child = LogActivity.last("child");
				child.setResult(-1);
				try {
					child.finishAffinity();
				} catch (IllegalStateException e) {
					thrown[0] = true;
				}
				child.finish();
			}
		});
		assertTrue(thrown[0]);
		awaitLog("child", CREATED + ",pause,stop,destroy");
	}

	public void testFinishAffinityFinishesTheActivitiesBelow() {
		startFrom(root, LogActivity.intent(context, LogActivity.class, "middle"));
		awaitLog("middle", CREATED);
		startFrom(LogActivity.last("middle"), LogActivity.intent(context, LogActivity.class, "top"));
		awaitLog("top", CREATED);
		awaitLog("middle", CREATED + ",pause,stop,save");
		onMain(new Runnable() {
			@Override
			public void run() {
				LogActivity.last("top").finishAffinity();
			}
		});
		awaitLog("top", CREATED + ",pause,stop,destroy");
		awaitLog("middle", CREATED + ",pause,stop,save,destroy");
		awaitLog("root", "interaction,leaveHint,pause,stop,save,destroy");
	}
}
