package test.junit;

import android.app.Dialog;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.ListView;
import android.widget.PopupWindow;
import android.widget.Spinner;
import android.widget.TextView;

public class SpinnerDropDownTest extends InputTestCase {
	private Spinner spinner;
	private volatile ListView list;

	private FrameLayout makeHost() {
		String[] items = new String[10];
		for (int i = 0; i < items.length; i++)
			items[i] = "item " + i;
		spinner = new Spinner(activity, Spinner.MODE_DROPDOWN);
		spinner.setAdapter(new ArrayAdapter<String>(activity, android.R.layout.simple_spinner_item, items) {
			@Override
			public View getDropDownView(int position, View convertView, ViewGroup parent) {
				if (parent instanceof ListView)
					list = (ListView)parent;
				TextView row = new TextView(activity);
				row.setText(getItem(position));
				row.setHeight(40);
				return row;
			}
		});
		spinner.setFocusableInTouchMode(true);
		spinner.setSelection(5);
		FrameLayout host = new FrameLayout(activity);
		host.addView(spinner, new FrameLayout.LayoutParams(300, 60));
		return host;
	}

	private void openAndPick() throws Throwable {
		focusSpinner();
		sendKeys(KeyEvent.KEYCODE_DPAD_CENTER);
		waitFor("drop-down list", new Condition() {
			@Override
			public boolean holds() {
				return list != null && list.hasWindowFocus() && list.getChildCount() > 0;
			}
		});
		waitFor("list at the left side of the spinner", new Condition() {
			@Override
			public boolean holds() {
				return onScreen(list).left == onScreen(spinner).left;
			}
		});
		assertPosition();
		assertEquals(5, list.getCheckedItemPosition());
		sendKeys(KeyEvent.KEYCODE_DPAD_DOWN);
		sendKeys(KeyEvent.KEYCODE_DPAD_CENTER);
		waitForFocus(spinner);
		assertEquals(6, spinner.getSelectedItemPosition());
		waitFor("end of the drop-down list", new Condition() {
			@Override
			public boolean holds() {
				return !list.isShown();
			}
		});
	}

	private void focusSpinner() throws Throwable {
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				assertTrue(spinner.requestFocus());
			}
		});
		getInstrumentation().waitForIdleSync();
	}

	private static Rect onScreen(View view) {
		int[] at = new int[2];
		view.getLocationOnScreen(at);
		return new Rect(at[0], at[1], at[0] + view.getWidth(), at[1] + view.getHeight());
	}

	private void assertPosition() {
		Rect rows = onScreen(list);
		Rect frame = new Rect();
		spinner.getWindowVisibleDisplayFrame(frame);
		assertEquals(400, rows.height());
		assertTrue(rows + " is not in " + frame, frame.contains(rows));
		assertNotSame(spinner.getRootView(), list.getRootView());
	}

	public void testDropDownOfASpinnerInAnActivity() throws Throwable {
		add(makeHost());
		openAndPick();
	}

	public void testDropDownOfASpinnerInAPopup() throws Throwable {
		final PopupWindow popup = new PopupWindow(makeHost(), 500, 200, true);
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				popup.showAtLocation(activity.root, Gravity.TOP | Gravity.LEFT, 100, 100);
			}
		});
		waitForFocus(spinner);
		openAndPick();
		assertTrue(popup.isShowing());
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				popup.dismiss();
			}
		});
		waitForFocus(activity.root);
	}

	public void testDropDownOfASpinnerInADialog() throws Throwable {
		Dialog dialog = showDialog(makeHost(), 0);
		openAndPick();
		dismiss(dialog);
	}
}
