package test.junit;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import android.webkit.ValueCallback;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.List;

public abstract class WebTestCase extends InstrumentationTestCase {
	static final int WIDTH = 640;
	static final int HEIGHT = 360;

	private static long limit = 20000;

	TestActivity activity;
	private final List<WebView> views = new ArrayList<WebView>();

	public static class TestActivity extends Activity {
		LinearLayout root;

		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			root = new LinearLayout(this);
			root.setOrientation(LinearLayout.VERTICAL);
			setContentView(root);
		}
	}

	interface Condition {
		boolean done();
	}

	static class Client extends WebViewClient {
		final StringBuffer events = new StringBuffer();
		volatile int finished;

		@Override
		public void onPageStarted(WebView view, String url, Bitmap favicon) {
			events.append("started;");
		}

		@Override
		public void onPageFinished(WebView view, String url) {
			events.append("finished;");
			finished++;
		}
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		activity = launchActivity(getInstrumentation().getTargetContext().getPackageName(), TestActivity.class, null);
	}

	@Override
	protected void tearDown() throws Exception {
		onMain(new Runnable() {
			@Override
			public void run() {
				for (WebView view : views)
					view.destroy();
				activity.finish();
			}
		});
		super.tearDown();
	}

	void onMain(Runnable code) {
		getInstrumentation().runOnMainSync(code);
	}

	static void waitFor(String what, Condition condition) {
		long end = SystemClock.uptimeMillis() + limit;
		while (!condition.done()) {
			if (SystemClock.uptimeMillis() > end) {
				// a desktop build without a web engine answers nothing, so the later tests fail fast
				limit = 200;
				fail("timeout: " + what);
			}
			SystemClock.sleep(10);
		}
	}

	WebView newView(final WebViewClient client) {
		final WebView[] view = new WebView[1];
		onMain(new Runnable() {
			@Override
			public void run() {
				view[0] = new WebView(activity);
				view[0].getSettings().setJavaScriptEnabled(true);
				view[0].setWebViewClient(client);
				activity.root.addView(view[0], new LinearLayout.LayoutParams(WIDTH, HEIGHT));
			}
		});
		views.add(view[0]);
		return view[0];
	}

	void load(final WebView view, final String html) {
		onMain(new Runnable() {
			@Override
			public void run() {
				view.loadDataWithBaseURL("https://conf.test/", html, "text/html", "UTF-8", null);
			}
		});
	}

	static String page(String body) {
		return "<!DOCTYPE html><html><head><title>t</title></head><body>" + body + "</body></html>";
	}

	WebView loaded(String body) {
		Client client = new Client();
		WebView view = newView(client);
		load(view, page(body));
		waitForPages(client, 1);
		return view;
	}

	static void waitForPages(final Client client, final int pages) {
		waitFor("page " + pages, new Condition() {
			@Override
			public boolean done() {
				return client.finished >= pages;
			}
		});
	}

	String evaluate(final WebView view, final String script) {
		final String[] result = {"no answer"};
		onMain(new Runnable() {
			@Override
			public void run() {
				view.evaluateJavascript(script, new ValueCallback<String>() {
					@Override
					public void onReceiveValue(String value) {
						synchronized (result) {
							result[0] = value;
						}
					}
				});
			}
		});
		waitFor("the result of " + script, new Condition() {
			@Override
			public boolean done() {
				synchronized (result) {
					return !"no answer".equals(result[0]);
				}
			}
		});
		return result[0];
	}
}
