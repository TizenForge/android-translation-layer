package test.junit;

import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;

public class PopupWindowTest extends WindowCase {
	private ScrollView scroll;
	private View anchor;
	private PopupWindow popup;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		onMain(new Runnable() {
			@Override
			public void run() {
				scroll = new ScrollView(activity);
				LinearLayout column = new LinearLayout(activity);
				column.setOrientation(LinearLayout.VERTICAL);
				column.addView(new View(activity), 100, 100);
				anchor = new View(activity);
				column.addView(anchor, 100, 40);
				column.addView(new View(activity), 100, 3000);
				scroll.addView(column);
				activity.setContentView(scroll);
			}
		});
		awaitLayout(anchor);
	}

	private void showBelowTheAnchor(final boolean focusable) {
		onMain(new Runnable() {
			@Override
			public void run() {
				popup = new PopupWindow(new View(activity), 50, 50, focusable);
				popup.showAsDropDown(anchor);
			}
		});
		awaitLayout(popup.getContentView());
	}

	private boolean isBelowTheAnchor() {
		int[] content = location(popup.getContentView());
		int[] above = location(anchor);
		return content[0] == above[0] && content[1] == above[1] + anchor.getHeight();
	}

	public void testPopupFollowsItsAnchor() {
		showBelowTheAnchor(false);
		assertTrue(isBelowTheAnchor());
		final int before = location(anchor)[1];
		onMain(new Runnable() {
			@Override
			public void run() {
				scroll.scrollBy(0, 30);
			}
		});
		new Condition() {
			@Override
			boolean met() {
				return location(anchor)[1] == before - 30 && isBelowTheAnchor();
			}
		}.await();
		onMain(new Runnable() {
			@Override
			public void run() {
				popup.dismiss();
			}
		});
	}

	public void testBackClosesThePopupOnly() {
		showBelowTheAnchor(true);
		awaitFocus(popup.getContentView());
		getInstrumentation().sendKeySync(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK));
		idle();
		assertTrue(popup.isShowing());
		getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
		new Condition() {
			@Override
			boolean met() {
				return !popup.isShowing();
			}
		}.await();
		awaitFocus(anchor);
		assertEquals(0, activity.backs);
	}
}
