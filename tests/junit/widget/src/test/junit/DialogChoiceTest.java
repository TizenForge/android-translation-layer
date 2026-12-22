package test.junit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.test.InstrumentationTestCase;
import android.widget.ListView;

public class DialogChoiceTest extends InstrumentationTestCase {
	public static class TestActivity extends Activity {}

	private TestActivity activity;
	private AlertDialog dialog;
	private final StringBuilder calls = new StringBuilder();

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		activity = launchActivity(getInstrumentation().getTargetContext().getPackageName(), TestActivity.class, null);
	}

	@Override
	protected void tearDown() throws Exception {
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				if (dialog != null)
					dialog.dismiss();
				activity.finish();
			}
		});
		super.tearDown();
	}

	private void click(final int position) {
		getInstrumentation().waitForIdleSync();
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				ListView list = dialog.getListView();
				list.performItemClick(list.getChildAt(position), position, list.getItemIdAtPosition(position));
			}
		});
	}

	public void testMultiChoiceKeepsTheArrayAndTellsTheListener() {
		final boolean[] checked = {true, false, false};
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				dialog = new AlertDialog.Builder(activity).setMultiChoiceItems(new CharSequence[] {"a", "b", "c"}, checked, new DialogInterface.OnMultiChoiceClickListener() {
					@Override
					public void onClick(DialogInterface d, int which, boolean isChecked) {
						calls.append(which).append(isChecked).append(' ');
					}
				}).show();
			}
		});
		click(2);
		click(0);
		assertEquals("2true 0false ", calls.toString());
		assertFalse(checked[0]);
		assertTrue(checked[2]);
		assertTrue(dialog.isShowing());
		assertEquals(ListView.CHOICE_MODE_MULTIPLE, dialog.getListView().getChoiceMode());
	}

	public void testSingleChoiceKeepsTheDialogOpen() {
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				dialog = new AlertDialog.Builder(activity).setSingleChoiceItems(new CharSequence[] {"a", "b", "c"}, 1, new DialogInterface.OnClickListener() {
					@Override
					public void onClick(DialogInterface d, int which) {
						calls.append(which).append(' ');
					}
				}).show();
			}
		});
		getInstrumentation().waitForIdleSync();
		assertEquals(1, dialog.getListView().getCheckedItemPosition());
		click(2);
		assertEquals("2 ", calls.toString());
		assertEquals(2, dialog.getListView().getCheckedItemPosition());
		assertTrue(dialog.isShowing());
	}
}
