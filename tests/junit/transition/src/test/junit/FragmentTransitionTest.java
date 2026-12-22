package test.junit;

import android.app.Fragment;
import android.app.FragmentTransaction;
import android.os.Bundle;
import android.transition.ChangeBounds;
import android.transition.Fade;
import android.transition.Slide;
import android.transition.Transition;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

public class FragmentTransitionTest extends TransitionCase {
	public static class Page extends Fragment {
		private View shared;
		private boolean postponed;

		static Page of(String name, int x) {
			Page page = new Page();
			page.setArguments(new Bundle());
			page.getArguments().putString("name", name);
			page.getArguments().putInt("x", x);
			return page;
		}

		@Override
		public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle state) {
			FrameLayout root = new FrameLayout(getActivity());
			shared = new View(getActivity());
			shared.setTransitionName(getArguments().getString("name"));
			root.addView(shared, StageActivity.place(60, 40, getArguments().getInt("x"), 20));
			if (postponed)
				postponeEnterTransition();
			return root;
		}
	}

	private final Page first = Page.of("first", 20);
	private final Page second = Page.of("second", 300);

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		onMain(new Runnable() {
			@Override
			public void run() {
				begin().add(stage.getId(), first).commit();
			}
		});
		awaitLayout();
	}

	private FragmentTransaction begin() {
		return activity.getFragmentManager().beginTransaction();
	}

	private Transition logged(Transition transition, String name) {
		return transition.setDuration(300).addListener(log(events, name));
	}

	private void popBackStack() {
		events.clear();
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.getFragmentManager().popBackStack();
			}
		});
	}

	public void testReplacedFragmentLeavesWhileTheNextEnters() {
		onMain(new Runnable() {
			@Override
			public void run() {
				Transition enter = logged(new Fade(), "enter");
				Transition exit = logged(new Slide(Gravity.LEFT), "exit");
				second.setEnterTransition(enter);
				first.setExitTransition(exit);
				assertSame(enter, second.getReturnTransition());
				assertSame(exit, first.getReenterTransition());
				assertTrue(second.getAllowEnterTransitionOverlap());
				begin().replace(stage.getId(), second).addToBackStack(null).setReorderingAllowed(false).commit();
			}
		});
		events.await("enter.start,exit.start,enter.end,exit.end");
		getInstrumentation().waitForIdleSync();
		assertEquals(1, stage.getChildCount());
		assertNull(first.getView());
		assertFalse(first.isAdded());
		assertEquals(1f, second.getView().getTransitionAlpha());
		popBackStack();
		events.await("exit.start,enter.start,exit.end,enter.end");
		getInstrumentation().waitForIdleSync();
		assertEquals(1, stage.getChildCount());
		assertTrue(first.isAdded());
		assertFalse(second.isAdded());
		assertEquals(0f, first.getView().getTranslationX());
	}

	public void testSharedElementMovesBetweenFragments() {
		onMain(new Runnable() {
			@Override
			public void run() {
				second.setSharedElementEnterTransition(logged(new ChangeBounds(), "shared"));
				second.setEnterSharedElementCallback(new ElementLog(events, "second"));
				first.setExitSharedElementCallback(new ElementLog(events, "first"));
				begin().replace(stage.getId(), second).addSharedElement(first.shared, "second").addToBackStack(null).setReorderingAllowed(true).commit();
			}
		});
		events.await("first.map[first][first],second.map[second][second],second.start[first] at 20 20 80 60,second.end[second] at 300 20 360 60,shared.start,shared.end");
		assertEquals("300 20 360 60", bounds(second.shared));
		getInstrumentation().waitForIdleSync();
		popBackStack();
		events.await("second.map[second][second],first.map[first][first],second.start[second] at 300 20 360 60,second.end[first] at 20 20 80 60,shared.start,shared.end");
		assertEquals("20 20 80 60", bounds(first.shared));
	}

	public void testPostponedFragmentEntersLater() {
		second.postponed = true;
		onMain(new Runnable() {
			@Override
			public void run() {
				second.setEnterTransition(logged(new Fade(), "enter"));
				begin().replace(stage.getId(), second).setReorderingAllowed(true).commit();
			}
		});
		getInstrumentation().waitForIdleSync();
		awaitLayout();
		assertEquals("", events.toString());
		assertEquals(2, stage.getChildCount());
		assertTrue(first.isAdded());
		assertEquals(1f, first.getView().getTransitionAlpha());
		assertFalse(second.isAdded());
		assertEquals(0f, second.getView().getTransitionAlpha());
		onMain(new Runnable() {
			@Override
			public void run() {
				second.startPostponedEnterTransition();
			}
		});
		events.await("enter.start,enter.end");
		getInstrumentation().waitForIdleSync();
		assertEquals(1, stage.getChildCount());
		assertFalse(first.isAdded());
		assertEquals(1f, second.getView().getTransitionAlpha());
	}
}
