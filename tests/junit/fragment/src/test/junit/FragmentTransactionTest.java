package test.junit;

import android.app.Fragment;
import android.app.FragmentTransaction;
import android.os.Bundle;
import android.test.UiThreadTest;
import android.view.View;

public class FragmentTransactionTest extends FragmentCase {
	private FragmentTransaction replace(String label) {
		return begin().replace(android.R.id.widget_frame, PageFragment.of(label), label);
	}

	@UiThreadTest
	public void testReplaceOpensTheNewPageFirst() {
		addPage("X");
		replace("Y").commit();
		flush();
		assertEvents(prefix("Y", OPENED) + "," + prefix("X", CLOSED));
		assertEquals("Y", shown());
	}

	@UiThreadTest
	public void testReplaceInOrderClosesTheOldPageFirst() {
		addPage("X");
		replace("Y").setReorderingAllowed(false).commit();
		flush();
		assertEvents("Y.create," + prefix("X", CLOSED) + ",Y.view,Y.start,Y.resume");
	}

	@UiThreadTest
	public void testBatchSkipsThePageBetween() {
		addPage("X");
		replace("Y").commit();
		replace("Z").commit();
		flush();
		assertEvents(prefix("Z", OPENED) + "," + prefix("X", CLOSED));
	}

	@UiThreadTest
	public void testBatchInOrderOpensThePageBetween() {
		addPage("X");
		replace("Y").setReorderingAllowed(false).commit();
		replace("Z").setReorderingAllowed(false).commit();
		flush();
		assertEvents("Y.create," + prefix("X", CLOSED) + ",Y.view,Y.start,Y.resume,Z.create," + prefix("Y", CLOSED) + ",Z.view,Z.start,Z.resume");
	}

	@UiThreadTest
	public void testAddAndRemoveInOneBatchDoesNothing() {
		PageFragment page = PageFragment.of("X");
		begin().add(android.R.id.widget_frame, page).commit();
		begin().remove(page).commit();
		flush();
		assertEvents("");
	}

	@UiThreadTest
	public void testDetachKeepsTheFragment() {
		PageFragment page = addPage("X");
		begin().detach(page).add(android.R.id.widget_frame, PageFragment.of("Y")).commit();
		flush();
		assertEvents(prefix("Y", OPENED) + ",X.pause,X.stop,X.destroyView");
		PageFragment other = PageFragment.of("Z");
		begin().setReorderingAllowed(false).detach(manager.findFragmentById(android.R.id.widget_frame)).add(android.R.id.widget_frame, other).commit();
		flush();
		assertEvents("Z.create,Y.pause,Y.stop,Y.destroyView,Z.view,Z.start,Z.resume");
	}

	@UiThreadTest
	public void testHideMakesTheViewGone() {
		PageFragment page = addPage("X");
		begin().hide(page).add(android.R.id.widget_frame, PageFragment.of("Y")).commit();
		flush();
		assertEvents("Y.create,Y.view,Y.start,X.hidden:true:gone,Y.resume");
	}

	@UiThreadTest
	public void testHideInOrder() {
		PageFragment page = addPage("X");
		begin().hide(page).add(android.R.id.widget_frame, PageFragment.of("Y")).setReorderingAllowed(false).commit();
		flush();
		assertEvents("Y.create,X.hidden:true:gone,Y.view,Y.start,Y.resume");
	}

	@UiThreadTest
	public void testHideAndShowInOneBatchDoesNothing() {
		PageFragment page = addPage("X");
		begin().hide(page).commit();
		begin().show(page).commit();
		flush();
		assertEvents("");
	}

	@UiThreadTest
	public void testRunOnCommitRunsAfterTheTransaction() {
		begin().add(android.R.id.widget_frame, PageFragment.of("X")).runOnCommit(new Runnable() {
			@Override
			public void run() {
				PageFragment.events.add("run");
			}
		}).commit();
		flush();
		assertEvents(prefix("X", OPENED) + ",run");
	}

	private static final Runnable NOTHING = new Runnable() {
		@Override
		public void run() {
		}
	};

	@UiThreadTest
	public void testTransactionsThatCannotUseTheBackStack() {
		assertEquals("IllegalStateException: This transaction is already being added to the back stack", failure(new Runnable() {
			@Override
			public void run() {
				begin().addToBackStack("x").runOnCommit(NOTHING);
			}
		}));
		assertEquals("IllegalStateException: This transaction is already being added to the back stack", failure(new Runnable() {
			@Override
			public void run() {
				begin().add(PageFragment.of("X"), "X").addToBackStack("x").commitNow();
			}
		}));
		assertEquals("IllegalArgumentException: runnable cannot be null", failure(new Runnable() {
			@Override
			public void run() {
				begin().runOnCommit(null);
			}
		}));
		assertEquals(0, manager.getBackStackEntryCount());
	}

	@UiThreadTest
	public void testDisallowAddToBackStack() {
		final FragmentTransaction transaction = begin();
		assertTrue(transaction.isAddToBackStackAllowed());
		transaction.disallowAddToBackStack();
		assertFalse(transaction.isAddToBackStackAllowed());
		assertEquals("IllegalStateException: This FragmentTransaction is not allowed to be added to the back stack.", failure(new Runnable() {
			@Override
			public void run() {
				transaction.addToBackStack("x");
			}
		}));
	}

	public static class NestingFragment extends PageFragment {
		String pop;
		String commit;

		@Override
		public void onStart() {
			super.onStart();
			pop = failure(new Runnable() {
				@Override
				public void run() {
					getFragmentManager().popBackStackImmediate();
				}
			});
			commit = failure(new Runnable() {
				@Override
				public void run() {
					getFragmentManager().beginTransaction().add(PageFragment.of("Z"), "Z").commitNow();
				}
			});
		}
	}

	@UiThreadTest
	public void testNestedExecutionThrows() {
		NestingFragment page = new NestingFragment();
		page.setLabel("X");
		begin().add(android.R.id.widget_frame, page).commit();
		flush();
		assertEquals("IllegalStateException: FragmentManager is already executing transactions", page.pop);
		assertEquals("IllegalStateException: FragmentManager is already executing transactions", page.commit);
		assertNull(manager.findFragmentByTag("Z"));
	}

	static String state(Fragment fragment) {
		StringBuilder state = new StringBuilder();
		if (fragment.getActivity() != null && fragment.getContext() != null && fragment.getFragmentManager() != null)
			state.append("attached ");
		if (fragment.isAdded())
			state.append("added ");
		if (fragment.isHidden())
			state.append("hidden ");
		if (fragment.isDetached())
			state.append("detached ");
		if (fragment.getId() != 0)
			state.append("id ");
		return state.append(fragment.getTag()).toString();
	}

	@UiThreadTest
	public void testRemovedFragmentIsReset() {
		PageFragment page = addPage("X");
		begin().hide(page).commit();
		flush();
		assertEquals("attached added hidden id X", state(page));
		begin().remove(page).commit();
		flush();
		assertEquals("null", state(page));
		begin().add(android.R.id.custom, page, "again").commit();
		flush();
		assertEquals("attached added id again", state(page));
		assertEquals(android.R.id.custom, page.getId());
		assertNotNull(page.getView().getParent());
	}

	@UiThreadTest
	public void testRemovedDetachedFragmentIsReset() {
		PageFragment page = addPage("X");
		begin().detach(page).commit();
		flush();
		assertEquals("attached detached id X", state(page));
		begin().remove(page).commit();
		flush();
		assertEquals("null", state(page));
		begin().add(android.R.id.widget_frame, page, "X").commit();
		flush();
		assertEquals("attached added id X", state(page));
	}

	@UiThreadTest
	public void testPrimaryNavigationFragment() {
		PageFragment page = addPage("X");
		assertNull(manager.getPrimaryNavigationFragment());
		begin().setPrimaryNavigationFragment(page).addToBackStack("p").commit();
		flush();
		assertSame(page, manager.getPrimaryNavigationFragment());
		manager.popBackStackImmediate();
		assertNull(manager.getPrimaryNavigationFragment());
		begin().setPrimaryNavigationFragment(page).commit();
		begin().remove(page).commit();
		flush();
		assertNull(manager.getPrimaryNavigationFragment());
	}

	public static class ParentCheckFragment extends PageFragment {
		Object parent;

		@Override
		public void onViewCreated(View view, Bundle state) {
			parent = view.getParent();
		}
	}

	@UiThreadTest
	public void testViewHasItsParentInOnViewCreated() {
		ParentCheckFragment page = new ParentCheckFragment();
		page.setLabel("X");
		begin().add(android.R.id.widget_frame, page).commit();
		flush();
		assertSame(activity.findViewById(android.R.id.widget_frame), page.parent);
		assertFalse(page.getView().isSaveFromParentEnabled());
	}
}
