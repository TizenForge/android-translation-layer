package test.junit;

import android.webkit.WebView;
import android.webkit.WebViewClient;

public class WebViewCrashTest extends MainLoopCase {
	private static final RuntimeException ERROR = new IllegalStateException("broken");

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		launch();
	}

	public void testErrorInOnPageFinishedEndsTheMainLoop() {
		final WebView[] view = new WebView[1];
		Throwable error = errorOfTheMainLoop(new Runnable() {
			@Override
			public void run() {
				view[0] = new WebView(activity);
				view[0].setWebViewClient(new WebViewClient() {
					@Override
					public void onPageFinished(WebView view, String url) {
						throw ERROR;
					}
				});
				activity.setContentView(view[0]);
				view[0].loadDataWithBaseURL("https://conf.test/", "<!DOCTYPE html><html><body>x</body></html>", "text/html", "UTF-8", null);
			}
		});
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				view[0].destroy();
			}
		});
		assertSame(ERROR, error);
	}
}
