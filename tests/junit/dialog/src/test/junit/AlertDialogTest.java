package test.junit;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Rect;
import android.view.ContextThemeWrapper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewParent;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class AlertDialogTest extends WindowCase {
	private static final String[] SHORT = {"OK", "No", "Later"};
	private static final String[] LONG = {"Positive button with a long label", "Negative button with a long label", "Neutral button with a long label"};
	private AlertDialog dialog;

	@Override
	protected void tearDown() throws Exception {
		dismiss();
		super.tearDown();
	}

	private void dismiss() {
		onMain(new Runnable() {
			@Override
			public void run() {
				if (dialog != null)
					dialog.dismiss();
				dialog = null;
			}
		});
	}

	private void show(final AlertDialog.Builder builder, final String message, final String[] labels) {
		dismiss();
		onMain(new Runnable() {
			@Override
			public void run() {
				builder.setTitle("Title").setMessage(message).setPositiveButton(labels[0], null).setNegativeButton(labels[1], null);
				if (labels.length > 2)
					builder.setNeutralButton(labels[2], null);
				dialog = builder.show();
			}
		});
		awaitFocus(dialog.getWindow().getDecorView());
		idle();
	}

	private static String longMessage() {
		StringBuilder lines = new StringBuilder("Line 0");
		for (int i = 1; i < 60; i++)
			lines.append("\nLine ").append(i);
		return lines.toString();
	}

	private AlertDialog.Builder themed(int theme) {
		return new AlertDialog.Builder(new ContextThemeWrapper(activity, theme));
	}

	private Button positive() {
		return dialog.getButton(DialogInterface.BUTTON_POSITIVE);
	}

	private String order() {
		Button[] all = {positive(), dialog.getButton(DialogInterface.BUTTON_NEGATIVE), dialog.getButton(DialogInterface.BUTTON_NEUTRAL)};
		List<Button> buttons = new ArrayList<Button>();
		Collections.addAll(buttons, all);
		final int axis = location(all[0])[1] == location(all[1])[1] ? 0 : 1;
		Collections.sort(buttons, new Comparator<Button>() {
			@Override
			public int compare(Button left, Button right) {
				return location(left)[axis] - location(right)[axis];
			}
		});
		StringBuilder order = new StringBuilder(axis == 0 ? "row" : "column");
		for (Button button : buttons) {
			order.append(' ').append(button == all[0] ? "positive" : button == all[1] ? "negative" : "neutral");
			if (axis == 1)
				assertEquals(right(all[0]), right(button));
		}
		return order.toString();
	}

	private static int right(View view) {
		return location(view)[0] + view.getWidth();
	}

	private static ScrollView scrollParent(View view) {
		ViewParent parent = view.getParent();
		while (!(parent instanceof ScrollView))
			parent = parent.getParent();
		return (ScrollView)parent;
	}

	private void assertInsideTheWindow(View view) {
		Rect window = new Rect();
		Rect visible = new Rect();
		assertTrue(dialog.getWindow().getDecorView().getGlobalVisibleRect(window));
		assertTrue(view.getGlobalVisibleRect(visible));
		assertTrue(window + " " + visible, window.contains(visible));
	}

	public void testMaterialThemeHasThePositiveButtonLast() {
		int[] themes = {android.R.style.Theme_Material, android.R.style.Theme_Material_Light, android.R.style.Theme_Material_NoActionBar};
		for (int theme : themes) {
			show(themed(theme), "message", SHORT);
			assertEquals("row neutral negative positive", order());
			show(themed(theme), "message", LONG);
			assertEquals("column positive negative neutral", order());
		}
	}

	public void testLeanbackThemeHasThePositiveButtonFirst() {
		int theme = activity.getResources().getIdentifier("Theme.Leanback.Dialog.Alert", "style", "android");
		show(new AlertDialog.Builder(activity, theme), "message", SHORT);
		assertEquals("row positive negative neutral", order());
		show(new AlertDialog.Builder(activity, theme), "message", LONG);
		assertEquals("column neutral negative positive", order());
	}

	public void testTelevisionUsesTheLeanbackTheme() {
		show(new AlertDialog.Builder(activity, android.R.style.Theme_Material_Dialog_Alert), "message", SHORT);
		assertEquals("row positive negative neutral", order());
		show(themed(android.R.style.Theme_DeviceDefault), "message", SHORT);
		assertEquals("row positive negative neutral", order());
	}

	public void testLongMessageLeavesSpaceForTheButtons() {
		show(themed(android.R.style.Theme_Material), longMessage(), LONG);
		assertInsideTheWindow(positive());
		assertInsideTheWindow(dialog.getButton(DialogInterface.BUTTON_NEGATIVE));
		assertInsideTheWindow(dialog.findViewById(android.R.id.message));
	}

	public void testDownKeyScrollsTheLongMessage() {
		show(themed(android.R.style.Theme_Material), longMessage(), new String[] {"OK", "No"});
		TextView message = (TextView)dialog.findViewById(android.R.id.message);
		final ScrollView scroll = scrollParent(message);
		assertSame(positive(), dialog.getCurrentFocus());
		assertTrue(message.getHeight() > scroll.getHeight());
		assertInsideTheWindow(scroll);
		assertEquals(0, scroll.getScrollY());
		new Condition() {
			@Override
			boolean met() {
				getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);
				return !scroll.canScrollVertically(1);
			}
		}.await();
		assertTrue(scroll.getScrollY() > 0);
		assertSame(positive(), dialog.getCurrentFocus());
	}
}
