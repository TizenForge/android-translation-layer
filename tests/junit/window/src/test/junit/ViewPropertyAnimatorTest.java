package test.junit;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.view.View;
import android.widget.FrameLayout;

public class ViewPropertyAnimatorTest extends WindowTestCase {
	private View view;
	private final StringBuffer events = new StringBuffer();

	private Runnable event(final String name) {
		return new Runnable() {
			@Override
			public void run() {
				events.append(name);
			}
		};
	}

	private void waitForEnd() {
		waitFor("end of the animation", new Condition() {
			@Override
			public boolean holds() {
				return events.toString().endsWith("E");
			}
		});
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		view = new View(activity);
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				activity.root.addView(view, new FrameLayout.LayoutParams(50, 50));
			}
		});
		waitForLayout(view);
	}

	public void testActionsRunAtTheStartAndTheEnd() throws Throwable {
		final float[] fraction = new float[1];
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				view.animate().alpha(0.5f).translationX(20).scaleX(2).setDuration(60).withStartAction(event("S")).withEndAction(event("E"));
				view.animate().setUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
					@Override
					public void onAnimationUpdate(ValueAnimator animator) {
						fraction[0] = animator.getAnimatedFraction();
					}
				});
				assertEquals(1f, view.getAlpha());
			}
		});
		waitForEnd();
		assertEquals("SE", events.toString());
		assertEquals(1f, fraction[0]);
		assertEquals(0.5f, view.getAlpha());
		assertEquals(20f, view.getTranslationX());
		assertEquals(2f, view.getScaleX());
	}

	public void testCancelSkipsTheEndAction() throws Throwable {
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				view.animate().translationX(100).setDuration(100000).withEndAction(event("X")).setListener(new AnimatorListenerAdapter() {
					@Override
					public void onAnimationCancel(Animator animator) {
						events.append("C");
					}

					@Override
					public void onAnimationEnd(Animator animator) {
						events.append("E");
					}
				});
				view.animate().start();
				view.animate().cancel();
			}
		});
		waitForEnd();
		assertEquals("CE", events.toString());
		assertTrue(view.getTranslationX() < 100);
	}

	public void testCancelForgetsThePendingProperties() throws Throwable {
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				view.animate().translationX(50);
				view.animate().cancel();
				view.animate().alpha(0.5f).setDuration(60).withEndAction(event("E"));
			}
		});
		waitForEnd();
		assertEquals(0f, view.getTranslationX());
		assertEquals(0.5f, view.getAlpha());
	}

	public void testSecondAnimationKeepsTheFirst() throws Throwable {
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				view.animate().alpha(0).setDuration(300).withEndAction(event("E"));
				view.animate().start();
				view.animate().translationX(100).setDuration(60);
			}
		});
		waitForEnd();
		waitFor("second animation", new Condition() {
			@Override
			public boolean holds() {
				return view.getTranslationX() == 100;
			}
		});
		assertEquals(0f, view.getAlpha());
	}
}
