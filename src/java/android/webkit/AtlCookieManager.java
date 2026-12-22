package android.webkit;

import android.util.Log;

/* The engine keeps the cookies of all pages in one store, a file in the data folder of the app. It can clear the store
   and has one policy for all views, but it does not give or take the cookies of a URL. */
final class AtlCookieManager extends CookieManager {
	private static final int ALWAYS = 0;
	private static final int NEVER = 1;
	private static final int NO_THIRD_PARTY = 2;

	private boolean accept = true;
	private boolean fileSchemeCookies;

	/* The policy of the last view counts for all views. */
	synchronized void apply(boolean thirdParty) {
		WebView.native_setCookiePolicy(!accept ? NEVER : thirdParty ? ALWAYS : NO_THIRD_PARTY);
	}

	@Override
	public synchronized void setAcceptCookie(boolean accept) {
		this.accept = accept;
		apply(false);
	}

	@Override
	public synchronized boolean acceptCookie() {
		return accept;
	}

	@Override
	public void setAcceptThirdPartyCookies(WebView view, boolean accept) {
		view.getSettings().setAcceptThirdPartyCookies(accept);
		apply(accept);
	}

	@Override
	public boolean acceptThirdPartyCookies(WebView view) {
		return view.getSettings().getAcceptThirdPartyCookies();
	}

	@Override
	public void setCookie(String url, String value) {
		setCookie(url, value, null);
	}

	@Override
	public void setCookie(String url, String value, ValueCallback<Boolean> callback) {
		Log.w("WebView", "setCookie: the web engine of the TV takes no cookie of the app");
		WebViewFactory.answer(callback, false);
	}

	@Override
	public String getCookie(String url) {
		return null;
	}

	@Override
	public String getCookie(String url, boolean privateBrowsing) {
		return null;
	}

	// The engine clears the session cookies at the end of the app.
	@Override
	public void removeSessionCookie() {}

	@Override
	public void removeSessionCookies(ValueCallback<Boolean> callback) {
		WebViewFactory.answer(callback, false);
	}

	@Override
	public void removeAllCookie() {
		removeAllCookies(null);
	}

	@Override
	public void removeAllCookies(ValueCallback<Boolean> callback) {
		WebView.native_clearCookies();
		WebViewFactory.answer(callback, true);
	}

	@Override
	public boolean hasCookies() {
		return false;
	}

	@Override
	public boolean hasCookies(boolean privateBrowsing) {
		return false;
	}

	@Override
	public void removeExpiredCookie() {}

	// The engine writes the cookies to app_webview/Cookies by itself.
	@Override
	public void flush() {}

	@Override
	protected synchronized boolean allowFileSchemeCookiesImpl() {
		return fileSchemeCookies;
	}

	@Override
	protected synchronized void setAcceptFileSchemeCookiesImpl(boolean accept) {
		fileSchemeCookies = accept;
	}
}
