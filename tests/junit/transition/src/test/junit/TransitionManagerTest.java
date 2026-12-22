package test.junit;

import android.transition.ChangeBounds;
import android.transition.Fade;
import android.transition.Transition;
import android.transition.TransitionListenerAdapter;
import android.transition.TransitionManager;
import android.transition.TransitionSet;
import android.view.Choreographer;
import android.view.View;

public class TransitionManagerTest extends TransitionCase {
	private int framesBetween;
	private boolean backwards;

	private void watchFrames(final View faded) {
		Choreographer.getInstance().postFrameCallback(new Choreographer.FrameCallback() {
			private float alpha;
			private int left;

			@Override
			public void doFrame(long time) {
				if (events.toString().endsWith("set.end"))
					return;
				backwards |= faded.getTransitionAlpha() < alpha || box.getLeft() < left;
				alpha = faded.getTransitionAlpha();
				left = box.getLeft();
				if (alpha > 0.05f && alpha < 0.95f && left > 55 && left < 195)
					framesBetween++;
				Choreographer.getInstance().postFrameCallback(this);
			}
		});
	}

	public void testTransitionsOfASetRunTogether() {
		addBox();
		final View[] faded = new View[1];
		onMain(new Runnable() {
			@Override
			public void run() {
				faded[0] = activity.addBox(80, 80, 250, 20);
				faded[0].setVisibility(View.GONE);
			}
		});
		awaitLayout();
		onMain(new Runnable() {
			@Override
			public void run() {
				Transition fade = new Fade(Fade.IN).addTarget(faded[0]).addListener(log(events, "fade"));
				Transition move = new ChangeBounds().addTarget(box).addListener(log(events, "bounds"));
				TransitionSet set = new TransitionSet().addTransition(fade).addTransition(move).setDuration(300).addListener(log(events, "set"));
				set.addListener(new TransitionListenerAdapter() {
					@Override
					public void onTransitionStart(Transition transition) {
						watchFrames(faded[0]);
					}
				});
				TransitionManager.beginDelayedTransition(stage, set);
				box.setLayoutParams(StageActivity.place(160, 80, 200, 150));
				faded[0].setVisibility(View.VISIBLE);
			}
		});
		events.await("fade.start,set.start,bounds.start,fade.end,bounds.end,set.end");
		getInstrumentation().waitForIdleSync();
		assertFalse(backwards);
		assertTrue(framesBetween + " frames", framesBetween >= 2);
		assertEquals(1f, faded[0].getTransitionAlpha());
		assertEquals("200 150 360 230", bounds(box));
	}

	public void testEndTransitionsGoesToTheLastFrame() {
		addBox();
		onMain(new Runnable() {
			@Override
			public void run() {
				TransitionManager.beginDelayedTransition(stage, new Fade().setDuration(5000).addListener(log(events, "fade")));
				box.setVisibility(View.INVISIBLE);
			}
		});
		events.await("fade.start");
		onMain(new Runnable() {
			@Override
			public void run() {
				TransitionManager.endTransitions(stage);
				assertEquals("fade.start,fade.end", events.toString());
			}
		});
		assertEquals(1f, box.getTransitionAlpha());
		assertEquals(View.INVISIBLE, box.getVisibility());
	}
}
