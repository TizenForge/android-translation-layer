package test.junit;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.IntentSender;

public class IntentSenderTest extends ActivityCase {
	private LogActivity root;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		root = launch(LogActivity.class, "root");
		clearLog("root");
	}

	private PendingIntent child(int flags) {
		return PendingIntent.getActivity(context, 1, LogActivity.intent(context, ActivityResultTest.ResultActivity.class, "child"), flags);
	}

	private void startSender(final PendingIntent pending, final int request) {
		onMain(new Runnable() {
			@Override
			public void run() {
				try {
					root.startIntentSenderForResult(pending.getIntentSender(), request, null, 0, 0, 0);
				} catch (IntentSender.SendIntentException e) {
					LogActivity.log("root").add("exception");
				}
			}
		});
	}

	public void testSenderGivesTheResult() {
		startSender(child(PendingIntent.FLAG_IMMUTABLE), 7);
		awaitLog("root", "pause,result:7:2:2,resume");
	}

	public void testCanceledSenderGivesACanceledResult() {
		PendingIntent pending = child(PendingIntent.FLAG_IMMUTABLE);
		pending.cancel();
		startSender(pending, 8);
		awaitLog("root", "exception");
	}

	public void testOneShotWorksOnce() throws Exception {
		PendingIntent pending = PendingIntent.getBroadcast(context, 2, new Intent("test.junit.NOBODY"), PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_IMMUTABLE);
		pending.send();
		try {
			pending.send();
			fail();
		} catch (PendingIntent.CanceledException expected) {
		}
	}

	public void testSameIntentGivesAnEqualPendingIntent() {
		PendingIntent first = child(PendingIntent.FLAG_IMMUTABLE);
		assertEquals(first, child(PendingIntent.FLAG_IMMUTABLE));
		assertEquals(first, child(PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_NO_CREATE));
		assertFalse(first.equals(child(PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_CANCEL_CURRENT)));
		child(PendingIntent.FLAG_IMMUTABLE).cancel();
		assertNull(child(PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_NO_CREATE));
	}

	public void testActivitiesStartTheLastOne() throws Exception {
		Intent[] intents = {LogActivity.intent(context, LogActivity.class, "below").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK), LogActivity.intent(context, LogActivity.class, "above")};
		PendingIntent pending = PendingIntent.getActivities(context, 3, intents, PendingIntent.FLAG_IMMUTABLE);
		pending.send();
		awaitLog("above", CREATED);
		finish(LogActivity.last("above"));
		awaitLog("below", CREATED);
	}

	public void testPendingResultReachesTheActivity() throws Exception {
		PendingIntent pending = root.createPendingResult(9, new Intent().putExtra("x", 5), PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_IMMUTABLE);
		pending.send(Activity.RESULT_FIRST_USER);
		awaitLog("root", "pause,result:9:1:5,resume");
	}
}
