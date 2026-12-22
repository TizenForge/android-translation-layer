package test.junit;

import android.net.http.SslCertificate;
import android.net.http.SslError;
import android.webkit.CookieManager;
import android.webkit.ServiceWorkerController;
import android.webkit.ValueCallback;
import android.webkit.WebBackForwardList;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewDatabase;
import java.util.Date;

/** The parts of the WebView that need no page. */
public class WebSettingsTest extends WebTestCase {
	private WebView newPlainView() {
		final WebView[] view = new WebView[1];
		onMain(new Runnable() {
			@Override
			public void run() {
				view[0] = new WebView(activity);
			}
		});
		return view[0];
	}

	public void testSettingsStartWithTheValuesOfAndroid() {
		final String[] values = new String[1];
		final WebView view = newPlainView();
		onMain(new Runnable() {
			@Override
			public void run() {
				WebSettings s = view.getSettings();
				values[0] = "js " + s.getJavaScriptEnabled() + ", dom " + s.getDomStorageEnabled() + ", database " + s.getDatabaseEnabled() +
				    ", zoom " + s.supportZoom() + s.getBuiltInZoomControls() + s.getDisplayZoomControls() + ", content " + s.getAllowContentAccess() +
				    ", gesture " + s.getMediaPlaybackRequiresUserGesture() + ", wide " + s.getUseWideViewPort() + s.getLoadWithOverviewMode() +
				    ", windows " + s.supportMultipleWindows() + s.getJavaScriptCanOpenWindowsAutomatically() + ", font " + s.getDefaultFontSize() + " " +
				    s.getDefaultFixedFontSize() + " " + s.getMinimumFontSize() + " " + s.getMinimumLogicalFontSize() + " " + s.getStandardFontFamily() + " " +
				    s.getFixedFontFamily() + ", images " + s.getLoadsImagesAutomatically() + s.getBlockNetworkImage() + ", cache " + s.getCacheMode() +
				    ", text " + s.getDefaultTextEncodingName() + ", layout " + s.getLayoutAlgorithm() + ", raster " + s.getOffscreenPreRaster();
				view.destroy();
			}
		});
		assertEquals("js false, dom false, database false, zoom truefalsetrue, content true, gesture true, wide falsefalse, windows falsefalse, "
		        + "font 16 13 8 8 sans-serif monospace, images truefalse, cache -1, text UTF-8, layout NARROW_COLUMNS, raster false",
		    values[0]);
	}

	public void testSettingsKeepTheValuesOfTheApp() {
		final boolean[] same = new boolean[6];
		final WebView view = newPlainView();
		onMain(new Runnable() {
			@Override
			public void run() {
				WebSettings s = view.getSettings();
				String agent = s.getUserAgentString();
				s.setUserAgentString("test agent");
				same[0] = "test agent".equals(s.getUserAgentString());
				s.setUserAgentString(null);
				same[1] = agent.equals(s.getUserAgentString()) && agent.startsWith("Mozilla/5.0 (Linux; Android 12;");
				s.setDomStorageEnabled(true);
				same[2] = s.getDomStorageEnabled() && s == view.getSettings();
				s.setTextZoom(150);
				same[3] = s.getTextZoom() == 150;
				s.setDefaultFontSize(100);
				same[4] = s.getDefaultFontSize() == 72;
				s.setCacheMode(WebSettings.LOAD_NO_CACHE);
				same[5] = s.getCacheMode() == WebSettings.LOAD_NO_CACHE;
				view.destroy();
			}
		});
		for (int i = 0; i < same.length; i++)
			assertTrue("value " + i, same[i]);
	}

	public void testNewViewHasAnEmptyHistory() {
		final WebView view = newPlainView();
		final String[] state = new String[1];
		onMain(new Runnable() {
			@Override
			public void run() {
				WebBackForwardList list = view.copyBackForwardList();
				state[0] = list.getSize() + " " + list.getCurrentIndex() + " " + list.getCurrentItem() + " " + view.canGoBack() + view.canGoForward() +
				    view.canGoBackOrForward(1) + " " + view.getUrl() + " " + view.getTitle() + " " + view.getProgress();
				view.goBack();
				view.destroy();
			}
		});
		assertEquals("0 -1 null falsefalsefalse null  100", state[0]);
	}

	public void testGlobalObjectsAnswerOnTheMainThread() {
		final StringBuffer answers = new StringBuffer();
		onMain(new Runnable() {
			@Override
			public void run() {
				CookieManager cookies = CookieManager.getInstance();
				assertSame(cookies, CookieManager.getInstance());
				assertTrue(cookies.acceptCookie());
				cookies.setAcceptCookie(false);
				assertFalse(cookies.acceptCookie());
				cookies.setAcceptCookie(true);
				cookies.removeAllCookies(null);
				assertNull(cookies.getCookie("https://conf.test/"));
				WebStorage.getInstance().getUsageForOrigin("https://conf.test", new ValueCallback<Long>() {
					@Override
					public void onReceiveValue(Long value) {
						answers.append("usage " + value);
					}
				});
				answers.append("later ");
				assertTrue(ServiceWorkerController.getInstance().getServiceWorkerWebSettings().getAllowContentAccess());
			}
		});
		waitFor("the usage", new Condition() {
			@Override
			public boolean done() {
				return answers.indexOf("usage") >= 0;
			}
		});
		assertEquals("later usage 0", answers.toString());
	}

	public void testDatabaseKeepsTheHttpPassword() {
		WebViewDatabase database = WebViewDatabase.getInstance(activity);
		database.clearHttpAuthUsernamePassword();
		database.setHttpAuthUsernamePassword("conf.test", "realm", "user", "word");
		assertEquals("user word", android.text.TextUtils.join(" ", database.getHttpAuthUsernamePassword("conf.test", "realm")));
		assertNull(database.getHttpAuthUsernamePassword("conf.test", "other"));
	}

	public void testCertificateNamesAreSplit() {
		SslCertificate certificate = new SslCertificate("CN=a.test,OU=unit,O=\"First, Second\"", "CN=x\\,y,O=z", new Date(0), new Date(1000));
		assertEquals("a.test|First, Second|unit", certificate.getIssuedTo().getCName() + "|" + certificate.getIssuedTo().getOName() + "|" + certificate.getIssuedTo().getUName());
		assertEquals("x,y|z|", certificate.getIssuedBy().getCName() + "|" + certificate.getIssuedBy().getOName() + "|" + certificate.getIssuedBy().getUName());
		SslError error = new SslError(SslError.SSL_EXPIRED, certificate, "https://a.test/");
		error.addError(SslError.SSL_UNTRUSTED);
		assertEquals(SslError.SSL_UNTRUSTED, error.getPrimaryError());
		assertTrue(error.hasError(SslError.SSL_EXPIRED));
		assertFalse(error.hasError(SslError.SSL_IDMISMATCH));
	}
}
