package test.junit;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.Intent;
import android.os.Bundle;
import android.test.InstrumentationTestCase;
import android.transition.Fade;
import android.transition.Transition;
import android.view.View;
import android.view.Window;
import android.widget.FrameLayout;

public class SceneTransitionTest extends InstrumentationTestCase {
	private static final String MOVE = "together(ChangeBounds ChangeTransform ChangeClipBounds ChangeImageTransform)";

	private static class Log {
		final EventLog events = new EventLog();
		final EventLog elements = new EventLog();

		void clear() {
			events.clear();
			elements.clear();
		}
	}

	private static final Log list = new Log();
	private static final Log details = new Log();
	private static DetailsActivity opened;

	private abstract static class ElementActivity extends Activity {
		View element;

		abstract Log log();

		void show(int width, int height, int x, int y) {
			FrameLayout root = new FrameLayout(this);
			element = new View(this);
			element.setTransitionName("element");
			root.addView(element, StageActivity.place(width, height, x, y));
			root.addView(new View(this), StageActivity.place(100, 100, 50, 400));
			setContentView(root);
		}

		@Override
		protected void onResume() {
			super.onResume();
			log().events.add("resume");
		}

		@Override
		protected void onStop() {
			super.onStop();
			log().events.add("stop");
		}

		@Override
		protected void onDestroy() {
			super.onDestroy();
			log().events.add("destroy");
		}
	}

	public static class ListActivity extends ElementActivity {
		@Override
		Log log() {
			return list;
		}

		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			show(80, 60, 500, 40);
			setExitSharedElementCallback(new ElementLog(list.elements, "list"));
		}
	}

	public static class DetailsActivity extends ElementActivity {
		@Override
		Log log() {
			return details;
		}

		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			opened = this;
			show(160, 120, 300, 200);
			setEnterSharedElementCallback(new ElementLog(details.elements, "details"));
			Window window = getWindow();
			window.getEnterTransition().addListener(TransitionCase.log(details.events, "enter"));
			window.getSharedElementEnterTransition().addListener(TransitionCase.log(details.events, "shared"));
			window.getReturnTransition().addListener(TransitionCase.log(details.events, "return"));
		}
	}

	private ListActivity activity;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		opened = null;
		Intent intent = new Intent(getInstrumentation().getTargetContext(), ListActivity.class);
		activity = (ListActivity)getInstrumentation().startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
		new Condition() {
			@Override
			boolean met() {
				return activity.hasWindowFocus() && activity.element.isLaidOut();
			}
		}.await();
		list.clear();
		details.clear();
	}

	@Override
	protected void tearDown() throws Exception {
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				activity.finish();
			}
		});
		new Condition() {
			@Override
			boolean met() {
				return activity.isDestroyed();
			}
		}.await();
		activity = null;
		super.tearDown();
	}

	private static void assertFade(Transition transition) {
		assertEquals(Fade.class, transition.getClass());
		assertEquals(Fade.IN | Fade.OUT, ((Fade)transition).getMode());
	}

	private static String names(Transition transition) {
		return TransitionInflaterTest.names(transition);
	}

	public void testTransitionsOfTheMaterialTheme() {
		Window window = activity.getWindow();
		assertFalse(window.hasFeature(Window.FEATURE_CONTENT_TRANSITIONS));
		assertTrue(window.hasFeature(Window.FEATURE_ACTIVITY_TRANSITIONS));
		assertFade(window.getEnterTransition());
		assertFade(window.getReturnTransition());
		assertNull(window.getExitTransition());
		assertNull(window.getReenterTransition());
		assertEquals(MOVE, names(window.getSharedElementEnterTransition()));
		assertEquals(MOVE, names(window.getSharedElementExitTransition()));
		assertEquals(MOVE, names(window.getSharedElementReturnTransition()));
		assertEquals(MOVE, names(window.getSharedElementReenterTransition()));
		assertTrue(window.getAllowEnterTransitionOverlap());
		assertTrue(window.getAllowReturnTransitionOverlap());
		assertTrue(window.getSharedElementsUseOverlay());
		assertEquals(300, window.getTransitionBackgroundFadeDuration());
	}

	private void assertTransitionsOfTheDetailsTheme() {
		Window window = opened.getWindow();
		assertTrue(window.hasFeature(Window.FEATURE_CONTENT_TRANSITIONS));
		assertEquals("Slide", names(window.getEnterTransition()));
		assertEquals(300, window.getEnterTransition().getDuration());
		assertFade(window.getReturnTransition());
		assertEquals("together(ChangeBounds ChangeTransform)", names(window.getSharedElementEnterTransition()));
		assertEquals("together(ChangeBounds ChangeTransform)", names(window.getSharedElementReturnTransition()));
		assertEquals(MOVE, names(window.getSharedElementExitTransition()));
		assertFalse(window.getAllowEnterTransitionOverlap());
		assertEquals(200, window.getTransitionBackgroundFadeDuration());
	}

	private void open() {
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				activity.getWindow().setExitTransition(new Fade().setDuration(300).addListener(TransitionCase.log(list.events, "exit")));
				ActivityOptions options = ActivityOptions.makeSceneTransitionAnimation(activity, activity.element, "element");
				activity.startActivity(new Intent(activity, DetailsActivity.class), options.toBundle());
			}
		});
	}

	public void testElementMovesToTheNextActivityAndBack() {
		open();
		details.events.await("resume,shared.start,shared.pause,shared.resume,enter.start,shared.end,enter.end");
		list.events.await("exit.start,exit.end,stop");
		assertEquals("list.map[element][element],list.arrived[element]", list.elements.toString());
		assertEquals("details.map[element][element],details.arrived[element],details.reject0,"
			+ "details.start[element] at 500 40 580 100,details.end[element] at 300 200 460 320", details.elements.toString());
		assertTransitionsOfTheDetailsTheme();
		new Condition() {
			@Override
			boolean met() {
				return !opened.isActivityTransitionRunning();
			}
		}.await();
		list.clear();
		details.clear();
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				opened.finishAfterTransition();
			}
		});
		details.events.await("return.start,return.pause,return.resume,shared.start,return.end,shared.end,stop,destroy");
		list.events.await("exit.start,exit.end,resume");
		assertEquals("details.map[element][element],details.end[element] at 300 200 460 320,details.start[element] at 500 40 580 100,"
			+ "details.arrived[element]", details.elements.toString());
		assertEquals("list.map[element][element],list.arrived[element],list.reject0,"
			+ "list.start[element] at 500 40 580 100,list.end[element] at 500 40 580 100", list.elements.toString());
		assertEquals(View.VISIBLE, activity.element.getVisibility());
		assertEquals(1f, activity.element.getTransitionAlpha());
		assertEquals(1f, activity.element.getAlpha());
	}
}
