package test.junit;

import android.animation.AnimatorInflater;
import android.animation.ValueAnimator;
import android.content.Context;
import android.test.InstrumentationTestCase;
import android.test.UiThreadTest;

public class AnimatorResourceTest extends InstrumentationTestCase {
	// aapt2 moves android:fraction to the animator-v22 folder.
	@UiThreadTest
	public void testKeyframeFractionComesFromTheNewestResource() {
		Context context = getInstrumentation().getTargetContext();
		int id = context.getResources().getIdentifier("keyframes", "animator", context.getPackageName());
		ValueAnimator animator = (ValueAnimator) AnimatorInflater.loadAnimator(context, id);
		animator.setCurrentPlayTime(250);
		assertEquals(80f, ((Number) animator.getAnimatedValue("b")).floatValue(), 0.01f);
		animator.setCurrentPlayTime(625);
		assertEquals(90f, ((Number) animator.getAnimatedValue("b")).floatValue(), 0.01f);
	}
}
