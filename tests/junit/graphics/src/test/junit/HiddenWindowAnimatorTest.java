package test.junit;

import android.animation.ValueAnimator;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import java.lang.reflect.Method;

// Android 12 does not pause the animators of a hidden app, so the test does nothing on the emulator.
public class HiddenWindowAnimatorTest extends InstrumentationTestCase {
	private static final int WAIT_MILLIS = 20000;

	private interface Condition {
		boolean holds();
	}

	private static Method hostVisibility() {
		try {
			Method method = Class.forName("android.app.ActivityTaskSupervisor").getDeclaredMethod("onHostVisibility", boolean.class);
			method.setAccessible(true);
			return method;
		} catch (ReflectiveOperationException e) {
			return null;
		}
	}

	private void setVisible(final Method method, final boolean visible) throws Exception {
		final Exception[] error = new Exception[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				try {
					method.invoke(null, visible);
				} catch (ReflectiveOperationException e) {
					error[0] = e;
				}
			}
		});
		if (error[0] != null)
			throw error[0];
	}

	private ValueAnimator start(final int repeats, final int millis) {
		final ValueAnimator[] result = new ValueAnimator[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				ValueAnimator animator = ValueAnimator.ofFloat(0, 1).setDuration(millis);
				animator.setRepeatCount(repeats);
				animator.start();
				result[0] = animator;
			}
		});
		return result[0];
	}

	private void waitFor(String message, final Condition condition) {
		final boolean[] done = new boolean[1];
		for (long end = SystemClock.uptimeMillis() + WAIT_MILLIS; !done[0] && SystemClock.uptimeMillis() < end; SystemClock.sleep(20)) {
			getInstrumentation().runOnMainSync(new Runnable() {
				@Override
				public void run() {
					done[0] = condition.holds();
				}
			});
		}
		assertTrue(message, done[0]);
	}

	public void testInfiniteAnimatorsPauseBehindTheHiddenWindow() throws Exception {
		Method method = hostVisibility();
		if (method == null)
			return;
		final ValueAnimator early = start(ValueAnimator.INFINITE, 300);
		final ValueAnimator paused = start(ValueAnimator.INFINITE, 300);
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				paused.pause();
			}
		});
		setVisible(method, false);
		try {
			final ValueAnimator finite = start(0, 3000);
			waitFor("the animator pauses", new Condition() {
				@Override
				public boolean holds() {
					return early.isPaused();
				}
			});
			assertFalse(finite.isPaused());
			final ValueAnimator late = start(ValueAnimator.INFINITE, 300);
			waitFor("a late animator pauses", new Condition() {
				@Override
				public boolean holds() {
					return late.isPaused();
				}
			});
			waitFor("the finite animator ends", new Condition() {
				@Override
				public boolean holds() {
					return !finite.isStarted();
				}
			});
			setVisible(method, true);
			final float[] value = {(Float) early.getAnimatedValue()};
			waitFor("the animator continues", new Condition() {
				@Override
				public boolean holds() {
					return !early.isPaused() && !late.isPaused() && (Float) early.getAnimatedValue() != value[0];
				}
			});
			assertTrue(paused.isPaused());
			late.cancel();
		} finally {
			setVisible(method, true);
			getInstrumentation().runOnMainSync(new Runnable() {
				@Override
				public void run() {
					early.cancel();
					paused.cancel();
				}
			});
		}
	}
}
