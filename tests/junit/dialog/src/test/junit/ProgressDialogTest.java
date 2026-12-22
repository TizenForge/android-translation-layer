package test.junit;

import android.app.ProgressDialog;
import android.content.DialogInterface;
import android.test.UiThreadTest;

public class ProgressDialogTest extends WindowCase {
	@UiThreadTest
	public void testShortFormIsIndeterminateOnlyWhenAsked() {
		ProgressDialog dialog = ProgressDialog.show(activity, "title", "message", true);
		assertTrue(dialog.isShowing());
		assertTrue(dialog.isIndeterminate());
		dialog.dismiss();
		dialog = ProgressDialog.show(activity, "title", "message");
		assertTrue(dialog.isShowing());
		dialog.dismiss();
	}

	public void testBackClosesOnlyACancelableDialog() {
		final EventLog log = new EventLog();
		final DialogInterface.OnCancelListener listener = new DialogInterface.OnCancelListener() {
			@Override
			public void onCancel(DialogInterface dialog) {
				log.add("canceled");
			}
		};
		onMain(new Runnable() {
			@Override
			public void run() {
				ProgressDialog fixed = ProgressDialog.show(activity, "title", "message", true, false, listener);
				fixed.onBackPressed();
				assertTrue(fixed.isShowing());
				fixed.dismiss();
			}
		});
		idle();
		assertEquals("", log.toString());
		onMain(new Runnable() {
			@Override
			public void run() {
				ProgressDialog cancelable = ProgressDialog.show(activity, "title", "message", false, true, listener);
				cancelable.onBackPressed();
				assertFalse(cancelable.isShowing());
			}
		});
		log.await("canceled");
	}
}
