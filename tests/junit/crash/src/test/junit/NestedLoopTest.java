package test.junit;

import android.os.Handler;
import android.view.Choreographer;
import android.view.KeyEvent;
import android.view.View;

public class NestedLoopTest extends MainLoopCase {
	private final Runnable quit = new Runnable() {
		@Override
		public void run() {
			throw new Quit();
		}
	};

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		launch();
	}

	private void assertQuits(Runnable first) {
		Throwable error = errorOfTheMainLoop(first);
		assertEquals(String.valueOf(error), Quit.class, error.getClass());
	}

	public void testNestedLoopDrawsAndRunsFrames() {
		final int draws = activity.content.draws;
		assertQuits(new Runnable() {
			@Override
			public void run() {
				activity.content.invalidate();
				Choreographer.getInstance().postFrameCallback(new Choreographer.FrameCallback() {
					@Override
					public void doFrame(long time) {
						new Handler().post(quit);
					}
				});
			}
		});
		assertEquals(draws + 1, activity.content.draws);
	}

	private void quitOnKey() {
		activity.content.keyAction = new Runnable() {
			@Override
			public void run() {
				new Handler().post(quit);
			}
		};
		pressKey(KeyEvent.KEYCODE_A);
	}

	public void testNestedLoopInAClickGetsKeys() {
		final Throwable[] error = new Throwable[1];
		activity.content.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View view) {
				error[0] = loopUntilError(new Runnable() {
					@Override
					public void run() {
						quitOnKey();
					}
				});
			}
		});
		getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
		new Condition() {
			@Override
			boolean met() {
				return error[0] != null;
			}
		}.await();
		assertEquals(Quit.class, error[0].getClass());
		assertEquals(1, activity.content.keys);
	}

	public void testBusyLoopGetsKeys() {
		assertQuits(new Runnable() {
			private boolean pressed;

			@Override
			public void run() {
				if (activity.content.keys > 0)
					throw new Quit();
				if (!pressed)
					pressKey(KeyEvent.KEYCODE_A);
				pressed = true;
				new Handler().post(this);
			}
		});
	}

	public void testBusyLoopDraws() {
		final int draws = activity.content.draws;
		assertQuits(new Runnable() {
			@Override
			public void run() {
				if (activity.content.draws > draws)
					throw new Quit();
				activity.content.invalidate();
				new Handler().post(this);
			}
		});
	}
}
