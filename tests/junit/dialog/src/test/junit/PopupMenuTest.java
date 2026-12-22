package test.junit;

import android.graphics.drawable.ColorDrawable;
import android.view.KeyEvent;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.PopupMenu;

public class PopupMenuTest extends WindowCase {
	private static class Icon extends ColorDrawable {
		@Override
		public int getIntrinsicWidth() {
			return 10;
		}

		@Override
		public int getIntrinsicHeight() {
			return 10;
		}

		View view() {
			return (View)getCallback();
		}
	}

	private final EventLog events = new EventLog();
	private final Icon icon = new Icon();
	private View anchor;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		onMain(new Runnable() {
			@Override
			public void run() {
				anchor = new View(activity);
				activity.root.addView(anchor, 400, 100);
			}
		});
		awaitLayout(anchor);
	}

	private PopupMenu newMenu() {
		PopupMenu menu = new PopupMenu(activity, anchor);
		for (int i = 1; i <= 3; i++)
			menu.getMenu().add(0, i, 0, "item" + i);
		menu.getMenu().getItem(0).setIcon(icon);
		menu.setForceShowIcon(true);
		menu.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
			@Override
			public boolean onMenuItemClick(MenuItem item) {
				events.add("click" + item.getItemId());
				return true;
			}
		});
		menu.setOnDismissListener(new PopupMenu.OnDismissListener() {
			@Override
			public void onDismiss(PopupMenu dismissed) {
				events.add("dismissed");
			}
		});
		return menu;
	}

	private PopupMenu show() {
		final PopupMenu[] menu = new PopupMenu[1];
		onMain(new Runnable() {
			@Override
			public void run() {
				menu[0] = newMenu();
				menu[0].show();
			}
		});
		new Condition() {
			@Override
			boolean met() {
				return icon.view() != null && icon.view().hasWindowFocus() && icon.view().isLaidOut();
			}
		}.await();
		idle();
		return menu[0];
	}

	private static ListView findList(View view) {
		if (view instanceof ListView)
			return (ListView)view;
		if (!(view instanceof ViewGroup))
			return null;
		ViewGroup group = (ViewGroup)view;
		ListView list = null;
		for (int i = 0; i < group.getChildCount() && list == null; i++)
			list = findList(group.getChildAt(i));
		return list;
	}

	private void press(int key) {
		getInstrumentation().sendKeyDownUpSync(key);
		idle();
	}

	public void testMenuOpensBelowTheAnchorWithTheFocus() {
		show();
		View root = icon.view().getRootView();
		final ListView list = findList(root);
		assertNotSame(anchor.getRootView(), root);
		assertFalse(anchor.hasWindowFocus());
		assertSame(list, root.findFocus());
		assertEquals(3, list.getCount());
		new Condition() {
			@Override
			boolean met() {
				int x = location(list)[0] - location(anchor)[0];
				int y = location(list)[1] - location(anchor)[1] - anchor.getHeight();
				return Math.abs(x) < 100 && Math.abs(y) < 100;
			}
		}.await();
		press(KeyEvent.KEYCODE_BACK);
		events.await("dismissed");
		awaitFocus(anchor);
		new Condition() {
			@Override
			boolean met() {
				return !list.isAttachedToWindow();
			}
		}.await();
	}

	public void testKeysSelectAnItem() {
		show();
		final ListView list = findList(icon.view().getRootView());
		press(KeyEvent.KEYCODE_DPAD_DOWN);
		final int first = list.getSelectedItemPosition();
		press(KeyEvent.KEYCODE_DPAD_DOWN);
		assertEquals(first + 1, list.getSelectedItemPosition());
		press(KeyEvent.KEYCODE_DPAD_CENTER);
		events.await("click" + (first + 2) + ",dismissed");
		awaitFocus(anchor);
	}

	public void testEachMenuIsDismissedOnce() {
		onMain(new Runnable() {
			@Override
			public void run() {
				PopupMenu menu = newMenu();
				menu.show();
				menu.getMenu().performIdentifierAction(2, 0);
				assertEquals("click2,dismissed", events.toString());
				events.clear();
				menu = newMenu();
				menu.show();
				menu.dismiss();
				menu.dismiss();
				assertEquals("dismissed", events.toString());
			}
		});
	}
}
