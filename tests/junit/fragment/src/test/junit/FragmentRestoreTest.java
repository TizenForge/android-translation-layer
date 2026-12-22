package test.junit;

import android.app.Fragment;
import android.app.FragmentManager;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

public class FragmentRestoreTest extends FragmentCase {
	public static class CheckFragment extends PageFragment {
		@Override
		public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle state) {
			LinearLayout root = new LinearLayout(getActivity());
			CheckBox check = new CheckBox(getActivity());
			check.setId(android.R.id.checkbox);
			root.addView(check);
			FrameLayout child = new FrameLayout(getActivity());
			child.setId(android.R.id.candidatesArea);
			root.addView(child);
			return root;
		}
	}

	private static CheckBox check(Fragment fragment) {
		return (CheckBox)fragment.getView().findViewById(android.R.id.checkbox);
	}

	private void openTree() {
		CheckFragment page = new CheckFragment();
		page.setLabel("alpha");
		PageFragment hidden = PageFragment.of("hidden");
		PageFragment headless = PageFragment.of("headless");
		headless.setTargetFragment(page, 7);
		PageFragment detached = PageFragment.of("detached");
		begin().add(android.R.id.widget_frame, page, "page").add(android.R.id.widget_frame, hidden, "hidden").hide(hidden).add(headless, "headless").add(android.R.id.widget_frame, detached, "detached").commit();
		flush();
		begin().detach(detached).commit();
		flush();
		check(page).setChecked(true);
		page.getChildFragmentManager().beginTransaction().add(android.R.id.candidatesArea, PageFragment.of("child"), "child").commit();
		page.getChildFragmentManager().executePendingTransactions();
	}

	private void checkTree(int saves, Fragment old) {
		CheckFragment page = (CheckFragment)manager.findFragmentByTag("page");
		assertNotSame(old, page);
		assertEquals("page,hidden,headless", added());
		assertEquals("alpha", page.label());
		assertEquals(saves, page.saves);
		assertEquals(String.valueOf(saves), page.restoredState());
		assertTrue(page.isResumed());
		assertTrue(check(page).isChecked());
		assertSame(activity.findViewById(android.R.id.widget_frame), page.getView().getParent());
		Fragment hidden = manager.findFragmentByTag("hidden");
		assertTrue(hidden.isHidden());
		assertEquals(View.GONE, hidden.getView().getVisibility());
		Fragment headless = manager.findFragmentByTag("headless");
		assertSame(page, headless.getTargetFragment());
		assertEquals(7, headless.getTargetRequestCode());
		Fragment detached = manager.findFragmentByTag("detached");
		assertTrue(detached.isDetached());
		assertFalse(detached.isAdded());
		assertNull(detached.getView());
		Fragment child = page.getChildFragmentManager().findFragmentByTag("child");
		assertSame(page, child.getParentFragment());
		assertEquals(android.R.id.candidatesArea, child.getId());
		assertEquals(saves, ((PageFragment)child).saves);
	}

	public void testFragmentsComeBackAfterEachRecreate() {
		onMain(new Runnable() {
			@Override
			public void run() {
				openTree();
			}
		});
		for (int i = 1; i <= 2; i++) {
			final int saves = i;
			final Fragment old = manager.findFragmentByTag("page");
			recreate();
			onMain(new Runnable() {
				@Override
				public void run() {
					checkTree(saves, old);
				}
			});
		}
	}

	private void openStack() {
		addPage("base");
		assertEquals(0, replacePage("one", "e1"));
		assertEquals(1, replacePage("two", "e2"));
		assertEquals(2, begin().add(new Fragment(), "headless").addToBackStack(null).commit());
		flush();
	}

	private void checkStack() {
		assertEquals("0=e1,1=e2,2=null", entries());
		assertEquals("two", shown());
		assertEquals("two,headless", added());
		assertFalse(manager.findFragmentByTag("one").isAdded());
		manager.popBackStackImmediate();
		assertNull(manager.findFragmentByTag("headless"));
		manager.popBackStackImmediate();
		assertEquals("one", added());
		assertNull(manager.findFragmentByTag("two"));
		assertEquals("1", ((PageFragment)manager.findFragmentByTag("one")).restoredState());
		assertEquals(1, replacePage("four", "e4"));
		assertEquals("0=e1,1=e4", entries());
		assertTrue(manager.popBackStackImmediate("e1", FragmentManager.POP_BACK_STACK_INCLUSIVE));
		assertEquals("base", shown());
		assertEquals("base", added());
		assertEquals(0, replacePage("five", "e5"));
	}

	public void testBackStackComesBackAfterARecreate() {
		onMain(new Runnable() {
			@Override
			public void run() {
				openStack();
			}
		});
		recreate();
		onMain(new Runnable() {
			@Override
			public void run() {
				checkStack();
			}
		});
	}

	private void openReplacedStack() {
		addPage("a");
		replacePage("b", "1");
		begin().replace(android.R.id.widget_frame, PageFragment.of("c"), "c").commit();
		flush();
		assertEquals("c", added());
		assertNotNull(manager.findFragmentByTag("b"));
	}

	private void checkReplacedStack() {
		assertEquals("0=1", entries());
		assertEquals("c", added());
		assertNotNull(manager.findFragmentByTag("b"));
		manager.popBackStackImmediate();
		assertEquals("c,a", added());
		assertEquals("c,a", shown());
	}

	public void testReplaceOutsideTheStackStaysAfterAPop() {
		onMain(new Runnable() {
			@Override
			public void run() {
				openReplacedStack();
			}
		});
		recreate();
		onMain(new Runnable() {
			@Override
			public void run() {
				checkReplacedStack();
			}
		});
	}

	public void testRestoredEntryKeepsItsOrder() {
		onMain(new Runnable() {
			@Override
			public void run() {
				addPage("X");
				begin().replace(android.R.id.widget_frame, PageFragment.of("Y")).setReorderingAllowed(false).addToBackStack("1").commit();
				flush();
			}
		});
		recreate();
		PageFragment.events.clear();
		onMain(new Runnable() {
			@Override
			public void run() {
				manager.popBackStackImmediate();
			}
		});
		assertEvents("X.create," + prefix("Y", CLOSED) + ",X.view,X.start,X.resume");
	}
}
