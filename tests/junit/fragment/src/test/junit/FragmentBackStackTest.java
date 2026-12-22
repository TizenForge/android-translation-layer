package test.junit;

import android.app.FragmentManager;
import android.test.UiThreadTest;
import android.view.KeyEvent;

public class FragmentBackStackTest extends FragmentCase {
	private static final int INCLUSIVE = FragmentManager.POP_BACK_STACK_INCLUSIVE;
	private static final String REOPENED = "view,start,resume";

	private int openFour() {
		addPage("R");
		int first = replacePage("A", "1");
		replacePage("B", "2");
		replacePage("C", "3");
		assertEquals(3, manager.getBackStackEntryCount());
		return first;
	}

	@UiThreadTest
	public void testPopToAnIdInclusive() {
		assertTrue(manager.popBackStackImmediate(openFour(), INCLUSIVE));
		assertEquals(0, manager.getBackStackEntryCount());
		assertEquals("R", shown());
		assertEquals("R", added());
		assertNull(manager.findFragmentByTag("B"));
	}

	@UiThreadTest
	public void testPopToANameInclusive() {
		openFour();
		assertTrue(manager.popBackStackImmediate("1", INCLUSIVE));
		assertEquals(0, manager.getBackStackEntryCount());
		assertEquals("R", shown());
	}

	@UiThreadTest
	public void testPopToAnIdKeepsTheEntry() {
		assertTrue(manager.popBackStackImmediate(openFour(), 0));
		assertEquals("A", shown());
		assertEquals(1, manager.getBackStackEntryCount());
	}

	@UiThreadTest
	public void testPopToAnUnknownNameDoesNothing() {
		openFour();
		assertFalse(manager.popBackStackImmediate("none", INCLUSIVE));
		assertEquals("C", shown());
	}

	@UiThreadTest
	public void testEventsOfAPopOverManyEntries() {
		openFour();
		manager.popBackStackImmediate("1", INCLUSIVE);
		String events = PageFragment.events.toString();
		for (String expected : new String[] {prefix("R", REOPENED), prefix("B", "destroy,detach"), prefix("A", "destroy,detach"), prefix("C", CLOSED)})
			assertTrue(expected + " in " + events, events.contains(expected));
		assertEquals(12, events.split(",").length);
	}

	@UiThreadTest
	public void testPopReopensTheOldPageFirst() {
		addPage("X");
		replacePage("Y", "1");
		assertTrue(manager.popBackStackImmediate());
		assertEvents(prefix("X", REOPENED) + "," + prefix("Y", CLOSED));
	}

	private void replaceInOrder(String label) {
		begin().replace(android.R.id.widget_frame, PageFragment.of(label)).setReorderingAllowed(false).addToBackStack(label).commit();
		flush();
		PageFragment.events.clear();
	}

	@UiThreadTest
	public void testPopInOrderClosesTheNewPageFirst() {
		addPage("X");
		replaceInOrder("Y");
		assertTrue(manager.popBackStackImmediate());
		assertEvents(prefix("Y", CLOSED) + "," + prefix("X", REOPENED));
	}

	@UiThreadTest
	public void testPopInOrderOverManyEntries() {
		addPage("R");
		replaceInOrder("A");
		replaceInOrder("B");
		replaceInOrder("C");
		manager.popBackStackImmediate("A", INCLUSIVE);
		assertEvents(prefix("C", CLOSED) + "," + prefix("B", "destroy,detach") + "," + prefix("A", "destroy,detach") + "," + prefix("R", REOPENED));
	}

	@UiThreadTest
	public void testTwoQueuedPopsRunTogether() {
		openFour();
		manager.popBackStack();
		manager.popBackStack();
		assertEquals(3, manager.getBackStackEntryCount());
		flush();
		assertEquals(1, manager.getBackStackEntryCount());
		assertEquals("A", shown());
		assertTrue(PageFragment.events.toString(), PageFragment.events.toString().contains(prefix("B", "destroy,detach")));
	}

	@UiThreadTest
	public void testPopOfAddedPagesClosesEach() {
		for (String label : new String[] {"A", "B", "C"})
			begin().add(android.R.id.widget_frame, PageFragment.of(label), label).addToBackStack(label).commit();
		flush();
		assertEquals("A,B,C", shown());
		PageFragment.events.clear();
		assertTrue(manager.popBackStackImmediate("A", INCLUSIVE));
		assertEquals("", shown());
		assertEquals(15, PageFragment.events.toString().split(",").length);
	}

	@UiThreadTest
	public void testPopOfAnAttachDetachesAgain() {
		PageFragment first = addPage("X");
		begin().detach(first).commit();
		flush();
		PageFragment second = addPage("Y");
		begin().remove(second).attach(first).addToBackStack("1").commit();
		flush();
		PageFragment.events.clear();
		manager.popBackStackImmediate();
		assertEvents(prefix("Y", REOPENED) + ",X.pause,X.stop,X.destroyView");
	}

	@UiThreadTest
	public void testPopOfAHideShowsThePage() {
		PageFragment page = addPage("X");
		begin().hide(page).addToBackStack("1").commit();
		flush();
		manager.popBackStackImmediate();
		assertEvents("X.hidden:true:gone,X.hidden:false:visible");
	}

	@UiThreadTest
	public void testReplaceWithAnAddedPageRemovesTheOthers() {
		PageFragment page = addPage("X");
		addPage("Z");
		begin().replace(android.R.id.widget_frame, page).addToBackStack("1").commit();
		flush();
		assertEvents("Z.pause,Z.stop,Z.destroyView");
		manager.popBackStackImmediate();
		assertEvents(prefix("Z", REOPENED));
		assertTrue(page.isAdded());
		assertNotNull(page.getView());
	}

	@UiThreadTest
	public void testQueuedPopKeepsTheOrderOfTheCommits() {
		addPage("base");
		replacePage("one", "e1");
		manager.popBackStack();
		begin().replace(android.R.id.widget_frame, PageFragment.of("two"), "two").addToBackStack("e2").commit();
		flush();
		assertEquals("1=e2", entries());
		assertEquals("two", shown());
		manager.popBackStack("e2", INCLUSIVE);
		begin().replace(android.R.id.widget_frame, PageFragment.of("three"), "three").addToBackStack("e3").commit();
		flush();
		assertEquals("three", added());
		begin().replace(android.R.id.widget_frame, PageFragment.of("four"), "four").addToBackStack("e4").commit();
		manager.popBackStack();
		flush();
		assertEquals("three", shown());
		assertEquals(1, manager.getBackStackEntryCount());
	}

	public void testBackKeyPopsTheStack() {
		onMain(new Runnable() {
			@Override
			public void run() {
				addPage("R");
				replacePage("A", "1");
			}
		});
		sendKeys(KeyEvent.KEYCODE_BACK);
		onMain(new Runnable() {
			@Override
			public void run() {
				assertEquals("R", shown());
				assertFalse(activity.isFinishing());
			}
		});
	}

	@UiThreadTest
	public void testPageRemovedWhileHiddenStaysForTheStack() {
		PageFragment page = addPage("X");
		begin().hide(page).addToBackStack("1").commit();
		begin().remove(page).commit();
		flush();
		assertSame(page, manager.findFragmentByTag("X"));
		assertFalse(page.isAdded());
		assertTrue(page.isRemoving());
		assertTrue(page.isHidden());
		assertFalse(page.isDestroyed());
		manager.popBackStackImmediate();
		assertNull(manager.findFragmentByTag("X"));
		assertTrue(page.isDestroyed());
		assertTrue(page.isDetachedFromActivity());
	}

	@UiThreadTest
	public void testPageRemovedWhileDetachedComesBack() {
		PageFragment page = addPage("X");
		begin().detach(page).addToBackStack("1").commit();
		flush();
		begin().remove(page).commit();
		flush();
		assertSame(page, manager.findFragmentByTag("X"));
		assertFalse(page.isAdded());
		assertTrue(page.isDetached());
		manager.popBackStackImmediate();
		assertTrue(page.isAdded());
		assertTrue(page.isResumed());
		assertFalse(page.isDestroyed());
		assertEquals("X", shown());
	}
}
