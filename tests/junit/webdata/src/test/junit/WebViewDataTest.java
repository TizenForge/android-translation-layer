package test.junit;

import android.app.Activity;
import android.test.InstrumentationTestCase;
import android.webkit.ValueCallback;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class WebViewDataTest extends InstrumentationTestCase {
	private static final int LIMIT_S = 10;
	private static final String HTML = "document.contentType + '|' + document.body.innerHTML.replace(/</g, '[')";
	private static final String TEXT = "document.contentType + '|' + document.body.textContent.replace(/</g, '[')";

	public static class TestActivity extends Activity {
	}

	private Activity activity;
	private WebView view;
	private String answer;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		activity = launchActivity(getInstrumentation().getTargetContext().getPackageName(), TestActivity.class, null);
	}

	@Override
	protected void tearDown() throws Exception {
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				if (view != null)
					view.destroy();
				activity.finish();
			}
		});
		super.tearDown();
	}

	private String load(final String data, final String type, final boolean withBase, final String script) throws Exception {
		final CountDownLatch done = new CountDownLatch(1);
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				view = new WebView(activity);
				view.getSettings().setJavaScriptEnabled(true);
				view.setWebViewClient(new WebViewClient() {
					@Override
					public void onPageFinished(WebView page, String url) {
						page.evaluateJavascript(script, new ValueCallback<String>() {
							@Override
							public void onReceiveValue(String value) {
								answer = value;
								done.countDown();
							}
						});
					}
				});
				activity.setContentView(view);
				if (withBase)
					view.loadDataWithBaseURL("https://conf.test/", data, type, "UTF-8", null);
				else
					view.loadData(data, type, null);
			}
		});
		assertTrue(done.await(LIMIT_S, TimeUnit.SECONDS));
		return answer;
	}

	public void testLoadDataDecodesPercentSigns() throws Exception {
		assertEquals("\"text/html|[b>x[/b>%y\"", load("%3Cb%3Ex%3C%2Fb%3E%25y", "text/html", false, HTML));
	}

	public void testLoadDataShowsPlainText() throws Exception {
		assertEquals("\"text/plain|[b>x[/b>\"", load("<b>x</b>", "text/plain", false, TEXT));
	}

	public void testLoadDataWithoutTypeIsHtml() throws Exception {
		assertEquals("\"text/html|[i>z[/i>!\"", load("<i>z</i>%21", null, false, HTML));
	}

	public void testLoadDataWithBaseUrlDoesNotDecode() throws Exception {
		assertEquals("\"text/plain|a%41\"", load("a%41", "text/plain", true, TEXT));
	}
}
