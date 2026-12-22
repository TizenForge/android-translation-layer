package test.junit;

import android.animation.LayoutTransition;
import android.app.Activity;
import android.os.SystemClock;
import android.test.ActivityInstrumentationTestCase2;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.List;

public class LayoutTransitionTest extends ActivityInstrumentationTestCase2<LayoutTransitionTest.TestActivity> {
	public static class TestActivity extends Activity {
	}

	private interface Condition {
		boolean met();
	}

	private final List<String> events = new ArrayList<String>();
	private FrameLayout root;
	private LinearLayout box;
	private View child;

	public LayoutTransitionTest() {
		super(TestActivity.class);
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		final Activity activity = getActivity();
		run(new Runnable() {
			@Override
			public void run() {
				root = new FrameLayout(activity);
				activity.setContentView(root);
				box = new LinearLayout(activity);
				root.addView(box, 300, 300);
				child = new View(activity);
			}
		});
	}

	private void run(Runnable action) {
		getInstrumentation().runOnMainSync(action);
		getInstrumentation().waitForIdleSync();
	}

	private void await(final Condition condition) {
		final boolean[] met = new boolean[1];
		long end = SystemClock.uptimeMillis() + 10000;
		while (!met[0] && SystemClock.uptimeMillis() < end) {
			getInstrumentation().runOnMainSync(new Runnable() {
				@Override
				public void run() {
					met[0] = condition.met();
				}
			});
			SystemClock.sleep(10);
		}
		assertTrue(events.toString(), met[0]);
	}

	private void awaitEvent(final String event) {
		await(new Condition() {
			@Override
			public boolean met() {
				return events.contains(event);
			}
		});
	}

	private void addWithTransition() {
		run(new Runnable() {
			@Override
			public void run() {
				box.addView(child, 100, 100);
			}
		});
		await(new Condition() {
			@Override
			public boolean met() {
				return child.isLaidOut();
			}
		});
		run(new Runnable() {
			@Override
			public void run() {
				LayoutTransition transition = new LayoutTransition();
				transition.setDuration(100);
				transition.addTransitionListener(new LayoutTransition.TransitionListener() {
					@Override
					public void startTransition(LayoutTransition transition, ViewGroup container, View view, int type) {
						events.add("start " + type);
					}

					@Override
					public void endTransition(LayoutTransition transition, ViewGroup container, View view, int type) {
						events.add("end " + type);
					}
				});
				box.setLayoutTransition(transition);
			}
		});
	}

	public void testDefaults() {
		LayoutTransition transition = new LayoutTransition();
		StringBuilder text = new StringBuilder();
		for (int type = 0; type <= LayoutTransition.CHANGING; type++)
			text.append(transition.getDuration(type)).append(' ').append(transition.getStartDelay(type)).append(' ').append(transition.isTransitionTypeEnabled(type)).append('\n');
		assertEquals("300 0 true\n300 300 true\n300 300 true\n300 0 true\n300 0 false\n", text.toString());
	}

	public void testAddedChildFadesIn() {
		addWithTransition();
		final View added = new View(getActivity());
		run(new Runnable() {
			@Override
			public void run() {
				box.addView(added, 50, 50);
				assertEquals(0f, added.getAlpha());
			}
		});
		awaitEvent("end 2");
		assertTrue(events.indexOf("start 2") >= 0 && events.indexOf("start 2") < events.indexOf("end 2"));
		assertEquals(1f, added.getAlpha());
	}

	public void testRemovedChildStaysAttachedUntilTheEnd() {
		addWithTransition();
		run(new Runnable() {
			@Override
			public void run() {
				box.removeView(child);
				assertEquals("[start 3]", events.toString());
				assertEquals(0, box.getChildCount());
				assertSame(box, child.getParent());
				assertTrue(child.isAttachedToWindow());
			}
		});
		awaitEvent("end 3");
		assertEquals("[start 3, end 3]", events.toString());
		assertNull(child.getParent());
		assertFalse(child.isAttachedToWindow());
		assertEquals(1f, child.getAlpha());
	}

	public void testRemoveAllLetsTheChildMoveToAnotherParent() {
		addWithTransition();
		run(new Runnable() {
			@Override
			public void run() {
				box.removeAllViews();
				assertEquals(0, box.getChildCount());
				assertTrue(child.isAttachedToWindow());
			}
		});
		awaitEvent("end 3");
		run(new Runnable() {
			@Override
			public void run() {
				FrameLayout other = new FrameLayout(getActivity());
				root.addView(other);
				other.addView(child);
				assertSame(other, child.getParent());
				assertTrue(child.isAttachedToWindow());
			}
		});
	}

	public void testHiddenChildKeepsItsParent() {
		addWithTransition();
		run(new Runnable() {
			@Override
			public void run() {
				child.setVisibility(View.GONE);
				assertEquals("[start 3]", events.toString());
			}
		});
		awaitEvent("end 3");
		assertSame(box, child.getParent());
		assertTrue(child.isAttachedToWindow());
	}

	public void testHideEndsTheRunningShow() {
		addWithTransition();
		run(new Runnable() {
			@Override
			public void run() {
				child.setVisibility(View.INVISIBLE);
			}
		});
		awaitEvent("end 3");
		run(new Runnable() {
			@Override
			public void run() {
				events.clear();
				child.setVisibility(View.VISIBLE);
				child.setVisibility(View.INVISIBLE);
			}
		});
		awaitEvent("end 3");
		assertEquals("[start 2, end 2, start 3, end 3]", events.toString());
	}

	public void testRemovedContainerDetachesTheChildAtOnce() {
		addWithTransition();
		run(new Runnable() {
			@Override
			public void run() {
				box.removeView(child);
				assertTrue(child.isAttachedToWindow());
				root.removeView(box);
				assertFalse(child.isAttachedToWindow());
			}
		});
	}

	public void testOverlayChildIsAttachedLikeTheHost() {
		final View drawn = new View(getActivity());
		run(new Runnable() {
			@Override
			public void run() {
				box.getOverlay().add(drawn);
				assertTrue(drawn.isAttachedToWindow());
				assertSame(box.getRootView(), drawn.getRootView());
				assertSame(box.getWindowToken(), drawn.getWindowToken());
				assertSame(box.getViewTreeObserver(), drawn.getViewTreeObserver());
				assertEquals(0, box.getChildCount());
				box.getOverlay().remove(drawn);
				assertFalse(drawn.isAttachedToWindow());
				assertNull(drawn.getWindowToken());
			}
		});
	}
}
