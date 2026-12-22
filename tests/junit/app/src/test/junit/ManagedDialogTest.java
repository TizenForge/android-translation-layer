package test.junit;

import android.app.AlertDialog;
import android.app.Dialog;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.Bundle;

public class ManagedDialogTest extends ActivityCase {
	public static class DialogActivity extends LogActivity {
		Dialog dialog;

		@Override
		protected Dialog onCreateDialog(int id, Bundle args) {
			if (id != 1)
				return null;
			add("createDialog:" + args.getInt("n"));
			return dialog = new AlertDialog.Builder(this).setMessage("text").create();
		}

		@Override
		protected void onPrepareDialog(int id, Dialog dialog, Bundle args) {
			add("prepareDialog:" + args.getInt("n"));
		}
	}

	private static Bundle args(int n) {
		Bundle args = new Bundle();
		args.putInt("n", n);
		return args;
	}

	public void testDialogIsCreatedOnceAndPreparedEachTime() {
		final DialogActivity activity = (DialogActivity)launch(DialogActivity.class, "root");
		clearLog("root");
		onMain(new Runnable() {
			@Override
			public void run() {
				assertTrue(activity.showDialog(1, args(1)));
				assertTrue(activity.dialog.isShowing());
				activity.dismissDialog(1);
				assertFalse(activity.dialog.isShowing());
				assertTrue(activity.showDialog(1, args(2)));
				activity.removeDialog(1);
				activity.removeDialog(1);
				assertFalse(activity.showDialog(2, args(3)));
				assertTrue(activity.showDialog(1, args(4)));
				activity.removeDialog(1);
				try {
					activity.dismissDialog(1);
					fail();
				} catch (IllegalArgumentException expected) {
				}
			}
		});
		assertEquals("createDialog:1,prepareDialog:1,prepareDialog:2,createDialog:4,prepareDialog:4", LogActivity.log("root").toString());
	}

	public void testManagedCursorClosesWithTheActivity() {
		final LogActivity activity = launch(LogActivity.class, "root");
		final Cursor managed = new MatrixCursor(new String[] {"a"});
		final Cursor stopped = new MatrixCursor(new String[] {"a"});
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.startManagingCursor(managed);
				activity.startManagingCursor(stopped);
				activity.stopManagingCursor(stopped);
			}
		});
		finish(activity);
		awaitLog("root", CREATED + ",pause,stop,destroy");
		assertTrue(managed.isClosed());
		assertFalse(stopped.isClosed());
	}
}
