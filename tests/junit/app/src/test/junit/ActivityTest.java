package test.junit;

import android.app.Fragment;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.PopupMenu;

public class ActivityTest extends ActivityCase {
	public static class InputActivity extends LogActivity {
		@Override
		protected void onTitleChanged(CharSequence title, int color) {
			super.onTitleChanged(title, color);
			if (name != null)
				add("title:" + title);
		}

		@Override
		public void onUserInteraction() {
			add("interaction");
		}

		@Override
		public boolean dispatchKeyEvent(KeyEvent event) {
			add("key:" + event.getAction() + ":" + event.getKeyCode() + ":" + (event.getSource() == InputDevice.SOURCE_KEYBOARD));
			return super.dispatchKeyEvent(event);
		}

		@Override
		public boolean onContextItemSelected(MenuItem item) {
			add("contextItem");
			return false;
		}

		@Override
		public void onContextMenuClosed(Menu menu) {
			add("contextClosed");
		}
	}

	public static class MenuFragment extends Fragment {
		private void add(String event) {
			((LogActivity)getActivity()).add("f." + event);
		}

		@Override
		public void onCreate(Bundle state) {
			super.onCreate(state);
			setHasOptionsMenu(true);
		}

		@Override
		public void onCreateOptionsMenu(Menu menu, MenuInflater inflater) {
			add("create");
			menu.add(0, 1, 0, "x");
		}

		@Override
		public void onPrepareOptionsMenu(Menu menu) {
			add("prepare");
		}

		@Override
		public boolean onOptionsItemSelected(MenuItem item) {
			add("optionsItem");
			return true;
		}

		@Override
		public boolean onContextItemSelected(MenuItem item) {
			add("contextItem");
			return true;
		}

		@Override
		public void onOptionsMenuClosed(Menu menu) {
			add("optionsClosed");
		}
	}

	private LogActivity activity;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		activity = (LogActivity)getInstrumentation().startActivitySync(LogActivity.intent(context, InputActivity.class, "a").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
		getInstrumentation().waitForIdleSync();
		clearLog("a");
	}

	private void layout(final Runnable change) {
		onMain(change);
		getInstrumentation().waitForIdleSync();
	}

	public void testContentOfALayoutGetsFrameParams() {
		layout(new Runnable() {
			@Override
			public void run() {
				activity.setContentView(android.R.layout.simple_list_item_1);
			}
		});
		ViewGroup.LayoutParams params = ((ViewGroup)activity.findViewById(android.R.id.content)).getChildAt(0).getLayoutParams();
		assertEquals(FrameLayout.LayoutParams.class, params.getClass());
		assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, params.width);
		assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT, params.height);
	}

	public void testContentAndAddedViewKeepTheirSize() {
		final View content = new View(activity);
		final View added = new View(activity);
		layout(new Runnable() {
			@Override
			public void run() {
				activity.setContentView(content, new ViewGroup.LayoutParams(100, 50));
				activity.addContentView(added, new ViewGroup.MarginLayoutParams(30, 20));
			}
		});
		assertEquals(FrameLayout.LayoutParams.class, content.getLayoutParams().getClass());
		assertEquals(100, content.getWidth());
		assertEquals(50, content.getHeight());
		assertEquals(30, added.getWidth());
		assertEquals(20, added.getHeight());
		assertSame(content.getParent(), added.getParent());
	}

	public void testSetTitleCallsOnTitleChanged() {
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.setTitle("T2");
			}
		});
		awaitLog("a", "title:T2");
		assertEquals("T2", activity.getTitle().toString());
	}

	public void testTouchIsAnInteraction() {
		final View view = new View(activity);
		view.setOnTouchListener(new View.OnTouchListener() {
			@Override
			public boolean onTouch(View touched, MotionEvent event) {
				activity.add("touch:" + event.getActionMasked());
				return true;
			}
		});
		layout(new Runnable() {
			@Override
			public void run() {
				activity.setContentView(view);
			}
		});
		onMain(new Runnable() {
			@Override
			public void run() {
				int[] at = new int[2];
				view.getLocationInWindow(at);
				MotionEvent down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, at[0] + 5, at[1] + 5, 0);
				assertTrue(activity.dispatchTouchEvent(down));
				down.recycle();
			}
		});
		awaitLog("a", "interaction,touch:0");
	}

	public void testKeyReachesTheActivityAsAKeyboardKey() {
		sendKeys(KeyEvent.KEYCODE_DPAD_CENTER);
		awaitLog("a", "key:0:23:true,interaction,key:1:23:true,interaction");
	}

	public void testPanelEventsGoToTheFragments() {
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.getFragmentManager().beginTransaction().add(new MenuFragment(), "menu").commit();
				activity.getFragmentManager().executePendingTransactions();
				Menu menu = new PopupMenu(activity, new View(activity)).getMenu();
				assertTrue(activity.onCreatePanelMenu(Window.FEATURE_OPTIONS_PANEL, menu));
				assertEquals(1, menu.size());
				assertTrue(activity.onPreparePanel(Window.FEATURE_OPTIONS_PANEL, null, menu));
				assertTrue(activity.onMenuItemSelected(Window.FEATURE_OPTIONS_PANEL, menu.getItem(0)));
				assertTrue(activity.onMenuItemSelected(Window.FEATURE_CONTEXT_MENU, menu.getItem(0)));
				activity.onPanelClosed(Window.FEATURE_OPTIONS_PANEL, menu);
				activity.onPanelClosed(Window.FEATURE_CONTEXT_MENU, menu);
			}
		});
		awaitLog("a", "f.create,f.prepare,f.optionsItem,contextItem,f.contextItem,f.optionsClosed,contextClosed");
	}

	public void testReferrerOfAnActivityOfTheSamePackage() {
		startFrom(activity, LogActivity.intent(context, LogActivity.class, "child"));
		LogActivity child = awaitCreated("child");
		assertEquals(Uri.parse("android-app://" + context.getPackageName()), child.getReferrer());
		child.setIntent(new Intent(child.getIntent()).putExtra(Intent.EXTRA_REFERRER_NAME, "android-app://a.b"));
		assertEquals(Uri.parse("android-app://a.b"), child.getReferrer());
	}

	public void testImplicitStartKeepsTheIntentOfTheCaller() {
		final Intent intent = new Intent("test.junit.PICK").putExtra("name", "child");
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.startActivity(intent);
				intent.putExtra("late", 1);
			}
		});
		LogActivity child = awaitCreated("child");
		assertNull(intent.getComponent());
		assertNotSame(intent, child.getIntent());
		assertEquals(PickActivity.class.getName(), child.getIntent().getComponent().getClassName());
		assertFalse(child.getIntent().hasExtra("late"));
	}

	public static class PickActivity extends LogActivity {
	}

	public static class NotDefaultActivity extends LogActivity {
	}

	public static class CategoryActivity extends LogActivity {
	}

	public static class DataActivity extends LogActivity {
	}

	private String startedBy(Intent intent, String name) {
		startFrom(activity, intent.putExtra("name", name));
		LogActivity child = awaitCreated(name);
		return child.getClass().getSimpleName() + ":" + child.getIntent().getDataString();
	}

	public void testImplicitStartNeedsTheDefaultCategory() {
		assertEquals("PickActivity:null", startedBy(new Intent("test.junit.PICK"), "child1"));
		assertEquals("CategoryActivity:null", startedBy(new Intent("test.junit.PICK2").addCategory("test.junit.CATEGORY"), "child2"));
	}

	public void testImplicitStartByTheSchemeOfTheData() {
		assertEquals("DataActivity:confr4://any", startedBy(new Intent(Intent.ACTION_VIEW, Uri.parse("confr4://any")), "child3"));
		assertEquals("DataActivity:confr4://own", startedBy(new Intent(Intent.ACTION_VIEW, Uri.parse("confr4://own")).setPackage(context.getPackageName()), "child4"));
	}

	public void testDataWithoutASchemeHasNoActivity() {
		final boolean[] thrown = {false};
		onMain(new Runnable() {
			@Override
			public void run() {
				try {
					activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("noscheme")));
				} catch (ActivityNotFoundException e) {
					thrown[0] = true;
				}
			}
		});
		assertTrue(thrown[0]);
	}
}
