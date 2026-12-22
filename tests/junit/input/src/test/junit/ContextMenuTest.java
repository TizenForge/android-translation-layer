package test.junit;

import android.app.Dialog;
import android.app.Fragment;
import android.view.ContextMenu;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ExpandableListView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SimpleExpandableListAdapter;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public class ContextMenuTest extends InputTestCase {
	public static class MenuActivity extends TestActivity {
		final StringBuffer events = new StringBuffer();
		ContextMenu menu;
		ContextMenu.ContextMenuInfo info;
		View header;

		@Override
		public void onCreateContextMenu(ContextMenu menu, View view, ContextMenu.ContextMenuInfo info) {
			events.append("create ").append(view.getTag()).append(";");
			this.menu = menu;
			this.info = info;
			if (header != null)
				menu.setHeaderView(header);
			menu.add(0, 1, 0, "One");
			menu.add(0, 2, 0, "Two");
			menu.add(0, 3, 0, "Three");
		}

		@Override
		public boolean onContextItemSelected(MenuItem item) {
			events.append("select ").append(item.getItemId()).append(";");
			return true;
		}

		@Override
		public void onContextMenuClosed(Menu menu) {
			events.append("close;");
		}
	}

	private static class CoordinateRecorder extends FrameLayout {
		final StringBuffer calls = new StringBuffer();

		CoordinateRecorder(TestActivity activity) {
			super(activity);
		}

		@Override
		public boolean showContextMenuForChild(View child) {
			calls.append("key;");
			return super.showContextMenuForChild(child);
		}

		@Override
		public boolean showContextMenuForChild(View child, float x, float y) {
			calls.append(Math.round(x)).append(",").append(Math.round(y)).append(";");
			return super.showContextMenuForChild(child, x, y);
		}
	}

	private MenuActivity menuActivity;

	@Override
	Class<? extends TestActivity> activityClass() {
		return MenuActivity.class;
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		menuActivity = (MenuActivity)activity;
	}

	private Button addButton(String tag) throws Throwable {
		final Button button = new Button(activity);
		button.setTag(tag);
		button.setFocusableInTouchMode(true);
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				activity.registerForContextMenu(button);
			}
		});
		add(button);
		focus(button);
		return button;
	}

	private void waitForMenu() {
		waitFor("menu", new Condition() {
			@Override
			public boolean holds() {
				return menuActivity.menu != null && !activity.root.hasWindowFocus();
			}
		});
	}

	private void holdCenter() {
		key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0, 0);
		waitForMenu();
		key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0, 0);
	}

	private void closeMenu() throws Throwable {
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				activity.closeContextMenu();
			}
		});
		waitForFocus(activity.root);
	}

	private boolean showMenu(final View view) throws Throwable {
		final boolean[] shown = new boolean[1];
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				shown[0] = view.showContextMenu();
			}
		});
		return shown[0];
	}

	private boolean longClick(final View view) throws Throwable {
		final boolean[] handled = new boolean[1];
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				handled[0] = view.performLongClick(10, 10);
			}
		});
		return handled[0];
	}

	private static ListView findList(View view) {
		if (view instanceof ListView)
			return (ListView)view;
		if (view instanceof ViewGroup) {
			ViewGroup group = (ViewGroup)view;
			for (int i = 0; i < group.getChildCount(); i++) {
				ListView list = findList(group.getChildAt(i));
				if (list != null)
					return list;
			}
		}
		return null;
	}

	public void testHeldCenterKeyOpensTheMenu() throws Throwable {
		addButton("button");
		holdCenter();
		assertEquals("create button;", menuActivity.events.toString());
		assertEquals(3, menuActivity.menu.size());
		assertNull(menuActivity.info);
		sendKeys(KeyEvent.KEYCODE_DPAD_DOWN);
		sendKeys(KeyEvent.KEYCODE_DPAD_CENTER);
		waitForFocus(activity.root);
		assertEquals("create button;select 2;close;", menuActivity.events.toString());
	}

	public void testBackClosesTheMenuOnly() throws Throwable {
		addButton("button");
		holdCenter();
		sendKeys(KeyEvent.KEYCODE_BACK);
		waitForFocus(activity.root);
		assertEquals("create button;close;", menuActivity.events.toString());
		assertFalse(activity.isFinishing());
	}

	public void testMenuWithAHeaderViewIsADialog() throws Throwable {
		final TextView header = new TextView(activity);
		menuActivity.header = header;
		Button button = addButton("button");
		assertTrue(showMenu(button));
		waitForFocus(header);
		assertNotSame(button.getRootView(), header.getRootView());
		assertEquals(3, findList(header.getRootView()).getCount());
		sendKeys(KeyEvent.KEYCODE_DPAD_DOWN);
		sendKeys(KeyEvent.KEYCODE_DPAD_DOWN);
		sendKeys(KeyEvent.KEYCODE_DPAD_CENTER);
		waitForFocus(activity.root);
		assertFalse(header.isAttachedToWindow());
		assertEquals("create button;select 3;close;close;", menuActivity.events.toString());
	}

	public void testLongClickListenerDecidesAboutTheMenu() throws Throwable {
		final boolean[] consumes = {true};
		Button button = addButton("button");
		button.setOnLongClickListener(new View.OnLongClickListener() {
			@Override
			public boolean onLongClick(View view) {
				menuActivity.events.append("long;");
				return consumes[0];
			}
		});
		assertTrue(longClick(button));
		assertEquals("long;", menuActivity.events.toString());
		consumes[0] = false;
		assertTrue(longClick(button));
		assertEquals("long;long;create button;", menuActivity.events.toString());
		waitForMenu();
		closeMenu();
		assertEquals("long;long;create button;close;", menuActivity.events.toString());
	}

	public void testUnregisteredViewHasNoMenu() throws Throwable {
		final Button button = addButton("button");
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				activity.unregisterForContextMenu(button);
			}
		});
		assertTrue(button.isLongClickable());
		assertFalse(showMenu(button));
		assertEquals("", menuActivity.events.toString());
	}

	public void testFragmentMenuComesFromTheActivity() throws Throwable {
		final Button button = new Button(activity);
		button.setTag("fragment");
		add(button);
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				Fragment fragment = new Fragment();
				activity.getFragmentManager().beginTransaction().add(fragment, "fragment").commitNow();
				fragment.registerForContextMenu(button);
				activity.openContextMenu(button);
			}
		});
		waitForMenu();
		assertEquals("create fragment;", menuActivity.events.toString());
		closeMenu();
		assertEquals("create fragment;close;close;", menuActivity.events.toString());
	}

	public void testDialogMakesItsOwnMenu() throws Throwable {
		final StringBuffer events = new StringBuffer();
		final Button button = new Button(activity);
		final Dialog[] dialog = new Dialog[1];
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				dialog[0] = new Dialog(activity) {
					@Override
					public void onCreateContextMenu(ContextMenu menu, View view, ContextMenu.ContextMenuInfo info) {
						events.append("create;");
						menu.add(0, 5, 0, "Five").setOnMenuItemClickListener(new MenuItem.OnMenuItemClickListener() {
							@Override
							public boolean onMenuItemClick(MenuItem item) {
								events.append("click ").append(item.getItemId()).append(";");
								return true;
							}
						});
					}
				};
				button.setFocusableInTouchMode(true);
				dialog[0].setContentView(button);
				dialog[0].registerForContextMenu(button);
				dialog[0].show();
				button.requestFocus();
			}
		});
		waitForFocus(button);
		key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0, 0);
		waitFor("menu of the dialog", new Condition() {
			@Override
			public boolean holds() {
				return events.length() > 0 && !button.hasWindowFocus();
			}
		});
		key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0, 0);
		sendKeys(KeyEvent.KEYCODE_DPAD_DOWN);
		sendKeys(KeyEvent.KEYCODE_DPAD_CENTER);
		waitForFocus(button);
		assertEquals("create;click 5;", events.toString());
		assertEquals("", menuActivity.events.toString());
		assertTrue(dialog[0].isShowing());
		dismiss(dialog[0]);
	}

	private ListView addList(final CoordinateRecorder recorder) throws Throwable {
		final ListView list = new ListView(activity);
		list.setTag("list");
		list.setAdapter(new ArrayAdapter<String>(activity, android.R.layout.simple_list_item_1, new String[] {"a", "b", "c"}));
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				activity.registerForContextMenu(list);
				recorder.addView(list);
				activity.root.addView(recorder, new LinearLayout.LayoutParams(400, 500));
				list.requestFocus();
			}
		});
		waitForLayout(list.getChildAt(0) == null ? list : list.getChildAt(0));
		return list;
	}

	private void assertListInfo(ListView list, int position) {
		AdapterView.AdapterContextMenuInfo info = (AdapterView.AdapterContextMenuInfo)menuActivity.info;
		assertEquals(position, info.position);
		assertEquals(position, info.id);
		assertSame(list.getChildAt(position), info.targetView);
	}

	public void testHeldCenterKeyOpensTheMenuOfTheSelectedRow() throws Throwable {
		CoordinateRecorder recorder = new CoordinateRecorder(activity);
		final ListView list = addList(recorder);
		sendKeys(KeyEvent.KEYCODE_DPAD_DOWN);
		waitFor("selected row", new Condition() {
			@Override
			public boolean holds() {
				return list.getSelectedItemPosition() >= 0;
			}
		});
		int selected = list.getSelectedItemPosition();
		holdCenter();
		assertEquals("key;", recorder.calls.toString());
		assertListInfo(list, selected);
		closeMenu();
	}

	public void testLongTouchOpensTheMenuOfTheRow() throws Throwable {
		CoordinateRecorder recorder = new CoordinateRecorder(activity);
		ListView list = addList(recorder);
		View row = list.getChildAt(2);
		int y = row.getTop() + row.getHeight() / 2;
		int[] at = new int[2];
		list.getLocationOnScreen(at);
		pointer(MotionEvent.ACTION_DOWN, at[0] + 50, at[1] + y);
		waitForMenu();
		pointer(MotionEvent.ACTION_UP, at[0] + 50, at[1] + y);
		assertEquals("50," + y + ";key;", recorder.calls.toString());
		assertListInfo(list, 2);
		closeMenu();
	}

	private ExpandableListView addExpandableList() throws Throwable {
		final ExpandableListView list = new ExpandableListView(activity);
		Map<String, String> row = Collections.singletonMap("text", "row");
		List<Map<String, String>> rows = new ArrayList<Map<String, String>>(Collections.nCopies(2, row));
		String[] from = {"text"};
		int[] to = {android.R.id.text1};
		list.setAdapter(new SimpleExpandableListAdapter(activity, rows, android.R.layout.simple_expandable_list_item_1, from, to,
			Collections.nCopies(2, rows), android.R.layout.simple_expandable_list_item_1, from, to));
		list.expandGroup(0);
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				activity.registerForContextMenu(list);
				activity.root.addView(list, new LinearLayout.LayoutParams(400, 800));
			}
		});
		waitForLayout(list);
		return list;
	}

	private void assertExpandableInfo(final ExpandableListView list, final int row, int type, int group, int child) throws Throwable {
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				list.showContextMenuForChild(list.getChildAt(row));
			}
		});
		ExpandableListView.ExpandableListContextMenuInfo info = (ExpandableListView.ExpandableListContextMenuInfo)menuActivity.info;
		assertEquals(type, ExpandableListView.getPackedPositionType(info.packedPosition));
		assertEquals(group, ExpandableListView.getPackedPositionGroup(info.packedPosition));
		assertEquals(child, ExpandableListView.getPackedPositionChild(info.packedPosition));
		assertSame(list.getChildAt(row), info.targetView);
		waitForMenu();
		closeMenu();
	}

	public void testMenuInfoOfAnExpandableList() throws Throwable {
		ExpandableListView list = addExpandableList();
		assertExpandableInfo(list, 2, ExpandableListView.PACKED_POSITION_TYPE_CHILD, 0, 1);
		assertExpandableInfo(list, 3, ExpandableListView.PACKED_POSITION_TYPE_GROUP, 1, -1);
	}
}
