package test.junit;

import android.content.Context;
import android.test.InstrumentationTestCase;
import android.transition.ArcMotion;
import android.transition.ChangeBounds;
import android.transition.ChangeTransform;
import android.transition.CircularPropagation;
import android.transition.Explode;
import android.transition.Fade;
import android.transition.SidePropagation;
import android.transition.Slide;
import android.transition.Transition;
import android.transition.TransitionInflater;
import android.transition.TransitionSet;
import android.transition.Visibility;
import android.view.Gravity;
import android.view.animation.LinearInterpolator;
import android.widget.TextView;
import java.util.Collections;

public class TransitionInflaterTest extends InstrumentationTestCase {
	private Transition inflate(int id) {
		return TransitionInflater.from(getInstrumentation().getTargetContext()).inflateTransition(id);
	}

	private TransitionSet inflateSet() {
		Context context = getInstrumentation().getTargetContext();
		return (TransitionSet)inflate(context.getResources().getIdentifier("set", "transition", context.getPackageName()));
	}

	static String names(Transition transition) {
		if (!(transition instanceof TransitionSet))
			return transition == null ? "none" : transition.getClass().getSimpleName();
		TransitionSet set = (TransitionSet)transition;
		StringBuilder names = new StringBuilder(set.getOrdering() == TransitionSet.ORDERING_TOGETHER ? "together(" : "sequential(");
		for (int i = 0; i < set.getTransitionCount(); i++)
			names.append(i > 0 ? " " : "").append(names(set.getTransitionAt(i)));
		return names.append(")").toString();
	}

	private static void assertSlide(int edge, Transition transition) {
		Slide slide = (Slide)transition;
		assertEquals(edge, slide.getSlideEdge());
		assertEquals(Visibility.MODE_IN | Visibility.MODE_OUT, slide.getMode());
		assertEquals(SidePropagation.class, slide.getPropagation().getClass());
	}

	public void testSetWithChildren() {
		TransitionSet set = inflateSet();
		String all = "sequential(Fade ChangeBounds Slide Explode ChangeTransform ChangeClipBounds ChangeImageTransform ChangeScroll together(AutoTransition ChangeBounds))";
		assertEquals(all.replace("AutoTransition", "sequential(Fade ChangeBounds Fade)"), names(set));
		assertEquals(250, set.getDuration());
		for (int i = 0; i < 3; i++)
			assertEquals(250, set.getTransitionAt(i).getDuration());
		assertEquals(names(set), names(set.clone()));
		assertNotSame(set.getTransitionAt(0), set.clone().getTransitionAt(0));
	}

	public void testAttributesOfTheChildren() {
		TransitionSet set = inflateSet();
		Fade fade = (Fade)set.getTransitionAt(0);
		assertEquals(Fade.OUT, fade.getMode());
		assertEquals(10, fade.getStartDelay());
		assertEquals(Collections.singletonList(android.R.id.icon), fade.getTargetIds());
		assertEquals(Collections.<Class>singletonList(TextView.class), fade.getTargetTypes());
		ChangeBounds bounds = (ChangeBounds)set.getTransitionAt(1);
		assertTrue(bounds.getResizeClip());
		ArcMotion arc = (ArcMotion)bounds.getPathMotion();
		assertEquals(15f, arc.getMinimumHorizontalAngle(), 0.01f);
		assertEquals(20f, arc.getMinimumVerticalAngle(), 0.01f);
		assertEquals(80f, arc.getMaximumAngle(), 0.01f);
		assertSlide(Gravity.BOTTOM, set.getTransitionAt(2));
		assertEquals(LinearInterpolator.class, set.getTransitionAt(2).getInterpolator().getClass());
		ChangeTransform transform = (ChangeTransform)set.getTransitionAt(4);
		assertFalse(transform.getReparent());
		assertFalse(transform.getReparentWithOverlay());
	}

	public void testTransitionsOfThePlatform() {
		Fade fade = (Fade)inflate(android.R.transition.fade);
		assertEquals(Fade.IN | Fade.OUT, fade.getMode());
		assertEquals(-1, fade.getDuration());
		assertEquals(-1, fade.getStartDelay());
		assertNull(fade.getInterpolator());
		assertEquals(CircularPropagation.class, ((Explode)inflate(android.R.transition.explode)).getPropagation().getClass());
		assertSlide(Gravity.BOTTOM, inflate(android.R.transition.slide_bottom));
		assertSlide(Gravity.LEFT, inflate(android.R.transition.slide_left));
		assertEquals("together(ChangeBounds ChangeTransform ChangeClipBounds ChangeImageTransform)", names(inflate(android.R.transition.move)));
		assertEquals("together()", names(inflate(android.R.transition.no_transition)));
	}
}
