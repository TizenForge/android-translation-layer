package test.junit;

import android.view.SurfaceHolder;
import android.view.SurfaceView;

public class SurfaceCrashTest extends MainLoopCase {
	private boolean called;

	public void testErrorInSurfaceCreatedLeavesTheAppRunning() {
		launch();
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				SurfaceView view = new SurfaceView(activity);
				view.getHolder().addCallback(new SurfaceHolder.Callback() {
					@Override
					public void surfaceCreated(SurfaceHolder holder) {
						called = true;
						throw new IllegalStateException("broken");
					}

					@Override
					public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}

					@Override
					public void surfaceDestroyed(SurfaceHolder holder) {}
				});
				activity.setContentView(view);
			}
		});
		new Condition() {
			@Override
			boolean met() {
				return called;
			}
		}.await();
		getInstrumentation().waitForIdleSync();
	}
}
