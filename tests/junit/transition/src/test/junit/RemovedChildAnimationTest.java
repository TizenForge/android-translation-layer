package test.junit;

import android.content.Context;
import android.graphics.Canvas;
import android.view.View;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.widget.FrameLayout;

public class RemovedChildAnimationTest extends TransitionCase {
	static class Child extends View {
		int draws;

		Child(Context context) {
			super(context);
		}

		@Override
		protected void onDraw(Canvas canvas) {
			draws++;
		}
	}

	private final int[] ends = new int[1];
	private FrameLayout parent;
	private FrameLayout other;
	private Child child;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		onMain(new Runnable() {
			@Override
			public void run() {
				parent = new FrameLayout(activity);
				other = new FrameLayout(activity);
				child = new Child(activity);
				parent.addView(child, new FrameLayout.LayoutParams(100, 100));
				stage.addView(parent, new FrameLayout.LayoutParams(200, 200));
				stage.addView(other, new FrameLayout.LayoutParams(200, 200));
			}
		});
		awaitDraw();
	}

	private void awaitDraw() {
		new Condition() {
			@Override
			boolean met() {
				return child.draws > 0;
			}
		}.await();
	}

	private Animation fade(int duration) {
		Animation fade = new AlphaAnimation(1, 0);
		fade.setDuration(duration);
		fade.setAnimationListener(new Animation.AnimationListener() {
			@Override
			public void onAnimationStart(Animation animation) {
			}

			@Override
			public void onAnimationEnd(Animation animation) {
				ends[0]++;
			}

			@Override
			public void onAnimationRepeat(Animation animation) {
			}
		});
		return fade;
	}

	private void startFade(final int duration, final boolean fillAfter) {
		onMain(new Runnable() {
			@Override
			public void run() {
				Animation fade = fade(duration);
				fade.setFillAfter(fillAfter);
				child.startAnimation(fade);
			}
		});
		new Condition() {
			@Override
			boolean met() {
				return child.getAnimation().hasStarted();
			}
		}.await();
	}

	private void awaitEnd() {
		new Condition() {
			@Override
			boolean met() {
				return ends[0] > 0;
			}
		}.await();
		getInstrumentation().waitForIdleSync();
	}

	private void assertStaysUntilTheEnd(final Runnable remove) {
		startFade(1000, false);
		onMain(new Runnable() {
			@Override
			public void run() {
				remove.run();
				assertNull(child.getParent());
				assertTrue(child.isAttachedToWindow());
				assertNotNull(child.getAnimation());
			}
		});
		awaitEnd();
		assertEquals(1, ends[0]);
		assertFalse(child.isAttachedToWindow());
		assertNull(child.getAnimation());
		onMain(new Runnable() {
			@Override
			public void run() {
				parent.addView(child);
			}
		});
		assertSame(parent, child.getParent());
	}

	public void testRemovedChildStaysAttachedUntilItsAnimationEnds() {
		assertStaysUntilTheEnd(new Runnable() {
			@Override
			public void run() {
				parent.removeView(child);
			}
		});
	}

	public void testAllRemovedChildrenStayAttachedUntilTheirAnimationsEnd() {
		assertStaysUntilTheEnd(new Runnable() {
			@Override
			public void run() {
				parent.removeAllViews();
			}
		});
	}

	public void testFilledAnimationEndsWhenItsWindowPartIsRemoved() {
		startFade(50, true);
		awaitEnd();
		assertNotNull(child.getAnimation());
		onMain(new Runnable() {
			@Override
			public void run() {
				stage.removeView(parent);
				assertNull(child.getAnimation());
				stage.addView(parent);
				assertNull(child.getAnimation());
			}
		});
	}

	private void assertMovesTo(final FrameLayout target) {
		startFade(500, false);
		onMain(new Runnable() {
			@Override
			public void run() {
				parent.removeView(child);
				target.addView(child, new FrameLayout.LayoutParams(50, 50));
				assertTrue(child.isAttachedToWindow());
			}
		});
		awaitEnd();
		assertSame(target, child.getParent());
		onMain(new Runnable() {
			@Override
			public void run() {
				target.removeView(child);
			}
		});
		getInstrumentation().waitForIdleSync();
		assertFalse(child.isAttachedToWindow());
	}

	public void testChildCanReturnDuringItsAnimation() {
		assertMovesTo(parent);
	}

	public void testChildCanMoveDuringItsAnimation() {
		assertMovesTo(other);
	}
}
