package test.junit;

import android.animation.Animator;
import android.animation.AnimatorSet;
import android.animation.ValueAnimator;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.os.Handler;
import android.transition.ArcMotion;
import android.transition.ChangeBounds;
import android.transition.ChangeClipBounds;
import android.transition.ChangeTransform;
import android.transition.Explode;
import android.transition.Fade;
import android.transition.Scene;
import android.transition.Slide;
import android.transition.Transition;
import android.transition.TransitionListenerAdapter;
import android.transition.TransitionManager;
import android.transition.TransitionValues;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import java.util.HashMap;
import java.util.Map;

public class TransitionAnimatorTest extends TransitionCase {
	private abstract class Sample {
		abstract String get();
	}

	private final Map<View, Animator> animators = new HashMap<View, Animator>();
	private View second;
	private boolean paused;

	private final Sample alpha = new Sample() {
		@Override
		String get() {
			return number(box.getTransitionAlpha());
		}
	};

	private final Sample translation = new Sample() {
		@Override
		String get() {
			String text = number(box.getTranslationX()) + " " + number(box.getTranslationY());
			return second == null ? text : text + " " + number(second.getTranslationX()) + " " + number(second.getTranslationY());
		}
	};

	private Animator keep(Animator animator, TransitionValues start, TransitionValues end) {
		if (animator != null)
			animators.put(end != null ? end.view : start.view, animator);
		return animator;
	}

	private class FadeProbe extends Fade {
		@Override
		public Animator createAnimator(ViewGroup root, TransitionValues start, TransitionValues end) {
			return keep(super.createAnimator(root, start, end), start, end);
		}
	}

	private class SlideProbe extends Slide {
		SlideProbe(int edge) {
			super(edge);
		}

		@Override
		public Animator createAnimator(ViewGroup root, TransitionValues start, TransitionValues end) {
			return keep(super.createAnimator(root, start, end), start, end);
		}
	}

	private class ExplodeProbe extends Explode {
		@Override
		public Animator createAnimator(ViewGroup root, TransitionValues start, TransitionValues end) {
			return keep(super.createAnimator(root, start, end), start, end);
		}
	}

	private class BoundsProbe extends ChangeBounds {
		@Override
		public Animator createAnimator(ViewGroup root, TransitionValues start, TransitionValues end) {
			return keep(super.createAnimator(root, start, end), start, end);
		}
	}

	private class TransformProbe extends ChangeTransform {
		@Override
		public Animator createAnimator(ViewGroup root, TransitionValues start, TransitionValues end) {
			return keep(super.createAnimator(root, start, end), start, end);
		}
	}

	private class ClipProbe extends ChangeClipBounds {
		@Override
		public Animator createAnimator(ViewGroup root, TransitionValues start, TransitionValues end) {
			return keep(super.createAnimator(root, start, end), start, end);
		}
	}

	private void prepare(Transition transition) {
		transition.setDuration(300);
		transition.addListener(log(events, "transition"));
		transition.addListener(new TransitionListenerAdapter() {
			@Override
			public void onTransitionStart(Transition started) {
				new Handler().post(new Runnable() {
					@Override
					public void run() {
						for (Animator animator : animators.values())
							animator.pause();
						paused = true;
					}
				});
			}
		});
	}

	private void awaitPause(int count) {
		new Condition() {
			@Override
			boolean met() {
				return paused;
			}
		}.await();
		assertEquals(count, animators.size());
		for (Animator animator : animators.values())
			assertEquals(300, animator.getDuration());
	}

	private void start(final Transition transition, final Runnable change) {
		final int count = second == null ? 1 : 2;
		onMain(new Runnable() {
			@Override
			public void run() {
				prepare(transition);
				TransitionManager.beginDelayedTransition(stage, transition);
				change.run();
			}
		});
		awaitPause(count);
	}

	private void assertSteps(final Sample sample, final String first, final String middle, final String late, final String last) {
		onMain(new Runnable() {
			@Override
			public void run() {
				assertEquals(first, at(sample, 0));
				assertEquals(middle, at(sample, 150));
				assertEquals(late, at(sample, 240));
				for (Animator animator : animators.values())
					animator.end();
				assertEquals(last, sample.get());
				assertEquals("transition.start,transition.end", events.toString());
			}
		});
	}

	private String at(Sample sample, long time) {
		for (Animator animator : animators.values()) {
			if (animator instanceof ValueAnimator)
				((ValueAnimator)animator).setCurrentPlayTime(time);
			else
				((AnimatorSet)animator).setCurrentPlayTime(time);
		}
		return sample.get();
	}

	private Runnable show(final int visibility) {
		return new Runnable() {
			@Override
			public void run() {
				box.setVisibility(visibility);
				if (second != null)
					second.setVisibility(visibility);
			}
		};
	}

	private final Runnable resize = new Runnable() {
		@Override
		public void run() {
			box.setLayoutParams(StageActivity.place(150, 80, 220, 140));
		}
	};

	private void addHiddenBoxes(final int visibility) {
		addBox();
		onMain(new Runnable() {
			@Override
			public void run() {
				second = activity.addBox(60, 60, 250, 180);
				show(visibility).run();
			}
		});
		awaitLayout();
	}

	public void testFadeIn() {
		addBox();
		onMain(show(View.GONE));
		awaitLayout();
		start(new FadeProbe(), show(View.VISIBLE));
		assertSteps(alpha, "0.00", "0.50", "0.90", "1.00");
		assertEquals(1f, box.getAlpha());
	}

	public void testFadeOut() {
		addBox();
		start(new FadeProbe(), show(View.INVISIBLE));
		assertSteps(alpha, "1.00", "0.50", "0.10", "1.00");
		assertEquals(View.INVISIBLE, box.getVisibility());
	}

	public void testRemovedViewFadesInTheOverlay() {
		addBox();
		start(new FadeProbe(), new Runnable() {
			@Override
			public void run() {
				stage.removeView(box);
			}
		});
		assertEquals(0, stage.getChildCount());
		assertNotNull(box.getParent());
		assertNotSame(stage, box.getParent());
		assertEquals("50 50 150 150", bounds(box));
		assertSteps(alpha, "1.00", "0.50", "0.10", "1.00");
	}

	public void testSlideStartsWithTheViewAtTheFarSide() {
		addHiddenBoxes(View.GONE);
		start(new SlideProbe(Gravity.LEFT), show(View.VISIBLE));
		assertEquals(43, animators.get(box).getStartDelay());
		assertEquals(0, animators.get(second).getStartDelay());
		assertSteps(translation, "-400.00 0.00 -400.00 0.00", "-100.00 0.00 -100.00 0.00", "-16.00 0.00 -16.00 0.00", "0.00 0.00 0.00 0.00");
	}

	public void testSlideOut() {
		addBox();
		start(new SlideProbe(Gravity.BOTTOM), show(View.INVISIBLE));
		assertSteps(translation, "0.00 0.00", "0.00 75.00", "0.00 192.00", "0.00 0.00");
	}

	public void testExplodeComesFromTheEdges() {
		addHiddenBoxes(View.INVISIBLE);
		start(new ExplodeProbe(), show(View.VISIBLE));
		assertEquals(2, animators.get(box).getStartDelay() + animators.get(second).getStartDelay());
		assertSteps(translation, "-224.00 -112.00 200.00 150.00", "-56.00 -28.00 50.00 37.50", "-8.96 -4.48 8.00 6.00", "0.00 0.00 0.00 0.00");
	}

	public void testExplodeMovesAwayFromTheEpicenter() {
		addBox();
		Explode explode = new ExplodeProbe();
		explode.setEpicenterCallback(new Transition.EpicenterCallback() {
			@Override
			public Rect onGetEpicenter(Transition transition) {
				return new Rect(300, 200, 320, 220);
			}
		});
		start(explode, show(View.INVISIBLE));
		assertSteps(translation, "0.00 0.00", "-83.00 -43.50", "-212.48 -111.36", "0.00 0.00");
	}

	public void testBoundsMoveOnAnArc() {
		addBox();
		ChangeBounds change = new BoundsProbe();
		change.setPathMotion(new ArcMotion());
		start(change, resize);
		assertSteps(new Sample() {
			@Override
			String get() {
				return bounds(box);
			}
		}, "50 50 150 150", "126 112 256 198", "201 138 348 219", "220 140 370 220");
	}

	public void testBoundsChangeWithAClip() {
		addBox();
		ChangeBounds change = new BoundsProbe();
		change.setResizeClip(true);
		start(change, resize);
		assertSteps(new Sample() {
			@Override
			String get() {
				return bounds(box) + ", " + text(box.getClipBounds());
			}
		}, "50 50 200 150, 0 0 100 100", "135 95 285 195, 0 0 125 90", "204 131 354 231, 0 0 145 82", "220 140 370 220, none");
	}

	public void testClipBounds() {
		addBox();
		start(new ClipProbe(), new Runnable() {
			@Override
			public void run() {
				box.setClipBounds(new Rect(10, 10, 70, 60));
			}
		});
		assertSteps(new Sample() {
			@Override
			String get() {
				return text(box.getClipBounds());
			}
		}, "0 0 100 100", "5 5 85 80", "9 9 73 64", "10 10 70 60");
	}

	public void testTransformUsesTheAnimationMatrix() {
		addBox();
		start(new TransformProbe(), new Runnable() {
			@Override
			public void run() {
				box.setRotation(45);
				box.setScaleX(1.5f);
				box.setTranslationX(30);
			}
		});
		assertEquals(45f, box.getRotation());
		assertSteps(new Sample() {
			@Override
			String get() {
				Matrix matrix = box.getAnimationMatrix();
				if (matrix == null)
					return "none";
				float[] values = new float[9];
				matrix.getValues(values);
				StringBuilder text = new StringBuilder();
				for (int i = 0; i < 6; i++)
					text.append(number(values[i])).append(i < 5 ? " " : "");
				return text.toString();
			}
		}, "1.00 0.00 0.00 0.00 1.00 0.00", "1.03 -0.35 31.16 0.53 0.85 -19.19", "1.05 -0.64 56.37 0.96 0.74 -34.72", "none");
	}

	private Scene scene(String name) {
		return Scene.getSceneForLayout(stage, activity.getResources().getIdentifier(name, "layout", activity.getPackageName()), activity);
	}

	public void testSceneChange() {
		final int[] entered = new int[1];
		onMain(new Runnable() {
			@Override
			public void run() {
				Scene first = scene("scene_a");
				first.setEnterAction(new Runnable() {
					@Override
					public void run() {
						entered[0]++;
					}
				});
				TransitionManager.go(first, null);
				assertEquals(1, stage.getChildCount());
				assertNotNull(stage.findViewById(android.R.id.custom));
			}
		});
		awaitLayout();
		assertEquals(1, entered[0]);
		onMain(new Runnable() {
			@Override
			public void run() {
				Transition change = new BoundsProbe();
				prepare(change);
				TransitionManager.go(scene("scene_b"), change);
				box = stage.findViewById(android.R.id.icon);
				assertNull(stage.findViewById(android.R.id.custom));
			}
		});
		awaitPause(1);
		assertSteps(new Sample() {
			@Override
			String get() {
				return bounds(box);
			}
		}, "20 20 120 120", "110 85 240 175", "183 138 337 219", "200 150 360 230");
	}
}
