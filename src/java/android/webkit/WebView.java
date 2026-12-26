package android.webkit;

import android.annotation.IntDef;
import android.graphics.Picture;
import android.graphics.Canvas;
import android.graphics.Bitmap;
import android.atl.annotation.Export;
import android.content.Context;
import android.content.res.AssetManager;
import android.util.AttributeSet;
import android.util.Base64;
import android.util.Log;
import android.content.pm.PackageInfo;
import android.net.http.SslCertificate;
import android.os.Bundle;
import android.os.Message;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewDebug;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.AbsoluteLayout;
import android.net.Uri;
import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;

public class WebView extends AbsoluteLayout
		implements ViewTreeObserver.OnGlobalFocusChangeListener,
		ViewGroup.OnHierarchyChangeListener, ViewDebug.HierarchyHandler {

	private final long widget;
	private Bitmap frame;
	private WebViewClient webViewClient;
	private WebChromeClient webChromeClient;
	private boolean paused;
	private boolean destroyed;
	private volatile JavaBridge javaBridge;
	private final MessageChannels channels = new MessageChannels(this);
	private final AtlWebSettings settings;
	private AtlWebHistory history = new AtlWebHistory(new String[0], -1);
	private FindListener findListener;
	private DownloadListener downloadListener;
	private int progress = 100;
	private String sentTitle;
	private String visitedUrl;

	public static final String SCHEME_TEL = "tel:";
	public static final String SCHEME_MAILTO = "mailto:";
	public static final String SCHEME_GEO = "geo:0,0?q=";

	@IntDef({RENDERER_PRIORITY_WAIVED, RENDERER_PRIORITY_BOUND, RENDERER_PRIORITY_IMPORTANT})
	@Retention(RetentionPolicy.SOURCE)
	public @interface RendererPriority {}

	public static final int RENDERER_PRIORITY_WAIVED = 0;
	public static final int RENDERER_PRIORITY_BOUND = 1;
	public static final int RENDERER_PRIORITY_IMPORTANT = 2;

	public class WebViewTransport {
		private WebView webView;

		public synchronized void setWebView(WebView webView) {
			this.webView = webView;
		}

		public synchronized WebView getWebView() {
			return webView;
		}
	}

	public interface FindListener {
		void onFindResultReceived(int activeMatchOrdinal, int numberOfMatches, boolean isDoneCounting);
	}

	public static class HitTestResult {
		public static final int UNKNOWN_TYPE = 0;
		@Deprecated
		public static final int ANCHOR_TYPE = 1;
		public static final int PHONE_TYPE = 2;
		public static final int GEO_TYPE = 3;
		public static final int EMAIL_TYPE = 4;
		public static final int IMAGE_TYPE = 5;
		@Deprecated
		public static final int IMAGE_ANCHOR_TYPE = 6;
		public static final int SRC_ANCHOR_TYPE = 7;
		public static final int SRC_IMAGE_ANCHOR_TYPE = 8;
		public static final int EDIT_TEXT_TYPE = 9;

		private int type = UNKNOWN_TYPE;
		private String extra;

		/** @hide */
		public HitTestResult() {}

		/** @hide */
		public void setType(int type) {
			this.type = type;
		}

		/** @hide */
		public void setExtra(String extra) {
			this.extra = extra;
		}

		public int getType() {
			return type;
		}

		public String getExtra() {
			return extra;
		}
	}

	public static abstract class VisualStateCallback {
		public abstract void onComplete(long requestId);
	}

	@Deprecated
	public interface PictureListener {
		@Deprecated
		void onNewPicture(WebView view, Picture picture);
	}

	public WebView(Context context) {
		this(context, null);
	}

	public WebView(Context context, AttributeSet attrs) {
		this(context, attrs, 0);
	}

	public WebView(Context context, AttributeSet attrs, int defStyleAttr) {
		this(context, attrs, defStyleAttr, 0);
	}

	@Deprecated
	public WebView(Context context, AttributeSet attrs, int defStyleAttr, boolean privateBrowsing) {
		this(context, attrs, defStyleAttr, 0);
	}

	public WebView(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
		super(context, attrs, defStyleAttr, defStyleRes);
		setFocusable(true);
		setFocusableInTouchMode(true);
		setWillNotDraw(false);
		widget = native_create();
		settings = new AtlWebSettings(this, context);
		settingsChanged();
		WebViewFactory.getProvider().getCookieManager().apply(false);
	}

	void settingsChanged() {
		if (!destroyed)
			native_setSettings(widget, settings.getUserAgentString(), settings.getJavaScriptEnabled(),
			                   settings.getUseWideViewPort() && settings.getLoadWithOverviewMode());
	}

	@Override
	protected void finalize() throws Throwable {
		try {
			destroy();
		} finally {
			super.finalize();
		}
	}

	// The page is drawn natively, so AbsoluteLayout must not measure or place children.
	@Override
	protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
		setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), widthMeasureSpec), getDefaultSize(getSuggestedMinimumHeight(), heightMeasureSpec));
	}

	@Override
	protected void onLayout(boolean changed, int l, int t, int r, int b) {}

	@Override
	public void onChildViewAdded(View parent, View child) {}

	@Override
	public void onChildViewRemoved(View p, View child) {}

	@Override
	public void onGlobalFocusChanged(View oldFocus, View newFocus) {
	}

	@Override
	public void dumpViewHierarchyWithProperties(BufferedWriter out, int level) {}

	@Override
	public View findHierarchyView(String className, int hashCode) {
		return null;
	}

	@Override
	protected void onDetachedFromWindow() {
		super.onDetachedFromWindow();
		native_setFrames(widget, false);
	}

	@Override
	protected void onVisibilityChanged(View changedView, int visibility) {
		super.onVisibilityChanged(changedView, visibility);
		if (!isShown())
			native_setFrames(widget, false);
	}

	@Override
	public void onWindowVisibilityChanged(int visibility) {
		super.onWindowVisibilityChanged(visibility);
		if (visibility != VISIBLE)
			native_setFrames(widget, false);
	}

	@Override
	protected void onDraw(Canvas canvas) {
		if (destroyed)
			return;
		native_setFrames(widget, !paused && isShown());
		long size = native_frameSize(widget, getWidth(), getHeight());
		if (size == 0)
			return;
		int width = (int)(size >> 32), height = (int)size;
		if (frame == null || frame.getWidth() != width || frame.getHeight() != height)
			frame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
		native_copyFrame(widget, frame);
		canvas.drawBitmap(frame, 0, 0, null);
	}

	@Override
	public boolean dispatchKeyEvent(KeyEvent event) {
		switch (event.getKeyCode()) {
			case KeyEvent.KEYCODE_DPAD_UP:
			case KeyEvent.KEYCODE_DPAD_DOWN:
			case KeyEvent.KEYCODE_DPAD_LEFT:
			case KeyEvent.KEYCODE_DPAD_RIGHT:
			case KeyEvent.KEYCODE_DPAD_CENTER:
			case KeyEvent.KEYCODE_ENTER:
			case KeyEvent.KEYCODE_DEL:
			case KeyEvent.KEYCODE_TAB:
				break;
			default:
				if (event.getUnicodeChar() == 0)
					return super.dispatchKeyEvent(event);
		}
		// The page cannot report an unused arrow key without JavaScript, so the key first looks for another view.
		if (!settings.getJavaScriptEnabled() && event.getAction() == KeyEvent.ACTION_DOWN) {
			View next = focusTarget(event.getKeyCode());
			if (next != null && next.requestFocus(direction(event.getKeyCode())))
				return true;
		}
		if (native_sendKey(widget, event.getKeyCode(), event.getAction() == KeyEvent.ACTION_DOWN, event.getUnicodeChar()))
			return true;
		return super.dispatchKeyEvent(event);
	}

	/* The page did not use an arrow key, so the focus leaves the WebView, as in the Chromium WebView. */
	@Export
	void internalUnhandledKey(int keyCode) {
		View next = hasFocus() ? focusTarget(keyCode) : null;
		if (next != null)
			next.requestFocus(direction(keyCode));
	}

	private static int direction(int keyCode) {
		switch (keyCode) {
			case KeyEvent.KEYCODE_DPAD_UP: return FOCUS_UP;
			case KeyEvent.KEYCODE_DPAD_DOWN: return FOCUS_DOWN;
			case KeyEvent.KEYCODE_DPAD_LEFT: return FOCUS_LEFT;
			case KeyEvent.KEYCODE_DPAD_RIGHT: return FOCUS_RIGHT;
			default: return 0;
		}
	}

	private View focusTarget(int keyCode) {
		int direction = direction(keyCode);
		View next = direction == 0 ? null : focusSearch(direction);
		return next == this ? null : next;
	}

	public static PackageInfo getCurrentWebViewPackage() {
		PackageInfo info = new PackageInfo();
		info.packageName = "com.google.android.webview";
		info.versionName = native_engineVersion();
		return info;
	}

	@Override
	public boolean onTouchEvent(MotionEvent event) {
		return true;
	}

	public WebSettings getSettings() {
		return settings;
	}

	public void setDownloadListener(DownloadListener listener) {
		downloadListener = listener;
	}

	/* The engine of the TV gives only the URL of a download. */
	@Export
	void internalDownload(String url) {
		if (downloadListener == null)
			return;
		String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(MimeTypeMap.getFileExtensionFromUrl(url));
		downloadListener.onDownloadStart(url, settings.getUserAgentString(), "", type != null ? type : "application/octet-stream", -1);
	}

	public void setScrollBarStyle(int scrollBarStyle) {}

	public void setWebViewClient(WebViewClient webViewClient) {
		this.webViewClient = webViewClient;
		native_setOverride(widget, webViewClient != null);
		if (webViewClient != null && intercepts(webViewClient)) {
			startInterceptThreads();
			native_setIntercept(widget, true);
		}
	}

	private static boolean intercepts(WebViewClient client) {
		try {
			return client.getClass().getMethod("shouldInterceptRequest", WebView.class, WebResourceRequest.class).getDeclaringClass() != WebViewClient.class ||
			    client.getClass().getMethod("shouldInterceptRequest", WebView.class, String.class).getDeclaringClass() != WebViewClient.class;
		} catch (NoSuchMethodException e) {
			return false;
		}
	}

	private static boolean interceptThreads;

	/* Android calls shouldInterceptRequest on a background thread. The engine thread waits for the answer of one of these threads. */
	private static synchronized void startInterceptThreads() {
		if (interceptThreads)
			return;
		interceptThreads = true;
		for (int i = 0; i < 4; i++) {
			Thread thread = new Thread(new Runnable() {
				@Override
				public void run() {
					while (true) {
						long request = native_nextIntercept();
						if (request == 0)
							return;
						answerIntercept(request);
					}
				}
			}, "WebViewIntercept-" + i);
			thread.setDaemon(true);
			thread.start();
		}
	}

	private static final class Request implements WebResourceRequest {
		private final Uri url;
		private final String method;
		private final boolean mainFrame;
		private final boolean redirect;
		Request(String url, String method, boolean mainFrame) {
			this(url, method, mainFrame, false);
		}
		Request(String url, String method, boolean mainFrame, boolean redirect) {
			this.url = Uri.parse(url);
			this.method = method;
			this.mainFrame = mainFrame;
			this.redirect = redirect;
		}
		public Uri getUrl() { return url; }
		public boolean isForMainFrame() { return mainFrame; }
		public boolean isRedirect() { return redirect; }
		public boolean hasGesture() { return false; }
		public String getMethod() { return method; }
		public Map<String, String> getRequestHeaders() { return new HashMap<String, String>(); }
	}

	private static void answerIntercept(long request) {
		WebView view = native_interceptView(request);
		WebResourceResponse response = null;
		try {
			String url = native_interceptUrl(request);
			if (view != null && view.webViewClient != null)
				response = view.webViewClient.shouldInterceptRequest(view, new Request(url, native_interceptMethod(request), url.equals(view.mainUrl)));
			if (response == null) {
				native_interceptAnswer(request, 0, null, null, null, null);
				return;
			}
			byte[] body = new byte[0];
			InputStream data = response.getData();
			if (data != null) {
				ByteArrayOutputStream out = new ByteArrayOutputStream();
				byte[] buffer = new byte[16384];
				for (int n; (n = data.read(buffer)) > 0;)
					out.write(buffer, 0, n);
				data.close();
				body = out.toByteArray();
			}
			Map<String, String> headers = response.getResponseHeaders();
			String[] pairs = new String[headers == null ? 0 : headers.size() * 2];
			if (headers != null) {
				int i = 0;
				for (Map.Entry<String, String> e : headers.entrySet()) {
					pairs[i++] = e.getKey();
					pairs[i++] = e.getValue();
				}
			}
			String type = response.getMimeType();
			if (type != null && response.getEncoding() != null)
				type += "; charset=" + response.getEncoding();
			/* An answer without a status is a success, as in the engine of Android. */
			boolean hasStatus = response.getStatusCode() != 0;
			native_interceptAnswer(request, hasStatus ? response.getStatusCode() : 200, hasStatus ? response.getReasonPhrase() : "OK", type, pairs, body);
		} catch (Throwable t) {
			Log.w("WebView", "shouldInterceptRequest failed", t);
			if (response == null)
				native_interceptAnswer(request, 0, null, null, null, null);
			else
				native_interceptAnswer(request, 500, "Internal Error", "text/plain", new String[0], new byte[0]);
		}
	}

	private String mainUrl = "";
	private int contentHeight;
	// Android reports the history URL of loadDataWithBaseURL until the page goes to another URL.
	private String historyUrl;
	private String dataBaseUrl;

	/* The engine of the TV reports the document of loadDataWithBaseURL as a data URL, but Android reports the base URL. */
	private String pageUrl(String url) {
		return historyUrl != null && url != null && url.startsWith("data:") ? dataBaseUrl : url;
	}

	// to be used by native code
	@Export
	void internalLoadChanged(int loadState, String url) {
		url = pageUrl(url);
		if (url != null && !url.isEmpty()) {
			if (historyUrl != null && !url.equals(dataBaseUrl))
				historyUrl = null;
			mainUrl = url;
		}
		if (loadState == /*WEBKIT_LOAD_STARTED*/ 0)
			channels.pageStarted();
		if (loadState == /*WEBKIT_LOAD_FINISHED*/ 3)
			native_evaluateJavascript(widget, "document.documentElement?document.documentElement.scrollHeight:0", height -> {
				try {
					contentHeight = (int)Double.parseDouble(height);
				} catch (NumberFormatException e) {
					contentHeight = 0;
				}
			});
		if (loadState == /*WEBKIT_LOAD_STARTED*/ 0 && webViewClient != null) {
			webViewClient.onPageStarted(this, url, null);
		} else if (loadState == /*WEBKIT_LOAD_COMMITTED*/ 2 && webViewClient != null) {
			webViewClient.onPageCommitVisible(this, url);
		} else if (loadState == /*WEBKIT_LOAD_FINISHED*/ 3 && webViewClient != null) {
			webViewClient.onPageFinished(this, url);
		}
	}

	@Export
	void internalProgress(int percent) {
		if (percent == progress)
			return;
		progress = percent;
		if (webChromeClient != null)
			webChromeClient.onProgressChanged(this, percent);
	}

	/* The engine calls this before internalLoadChanged, and for a change of the title or the URL without a load. */
	@Export
	void internalHistoryChanged(String[] pages, int current, boolean reload) {
		history = new AtlWebHistory(pages, current);
		WebHistoryItem item = history.getCurrentItem();
		if (item == null)
			return;
		String url = pageUrl(item.getUrl());
		if (!url.equals(visitedUrl) || reload) {
			visitedUrl = url;
			sentTitle = null;
			if (!url.isEmpty() && !url.equals(dataBaseUrl))
				mainUrl = pages[current * 3];
			if (webViewClient != null)
				webViewClient.doUpdateVisitedHistory(this, url, reload);
		}
		String title = item.getTitle();
		if (!title.isEmpty() && !title.equals(sentTitle)) {
			sentTitle = title;
			if (webChromeClient != null)
				webChromeClient.onReceivedTitle(this, title);
		}
	}

	@Export
	void internalTextFound(int count) {
		if (findListener != null)
			findListener.onFindResultReceived(0, count, true);
	}

	private static final class Error extends WebResourceError {
		private final int code;
		private final String description;
		Error(int code, String description) {
			this.code = code;
			this.description = description;
		}
		public int getErrorCode() { return code; }
		public CharSequence getDescription() { return description; }
	}

	@Export
	void internalReceivedError(int errorCode, String description, String url, boolean started) {
		if (!started)
			internalLoadChanged(0, url);
		if (webViewClient != null)
			webViewClient.onReceivedError(this, new Request(url, "GET", true), new Error(errorCode, description));
		internalLoadChanged(3, url);
	}

	@Export
	boolean internalShouldOverrideUrlLoading(String url, boolean mainFrame, boolean redirect, String method) {
		if (webViewClient != null)
			return webViewClient.shouldOverrideUrlLoading(this, new Request(url, method, mainFrame, redirect));
		else
			return false;
	}

	public void setVerticalScrollBarEnabled(boolean enabled) {}
	public void setVerticalScrollbarOverlay(boolean overlay) {}
	public void setInitialScale(int scaleInPercent) {}

	@Deprecated
	public float getScale() {
		return getResources().getDisplayMetrics().density;
	}

	public void addJavascriptInterface(Object object, String name) {
		if (destroyed || object == null)
			return;
		if (javaBridge == null)
			javaBridge = new JavaBridge(getContext().getApplicationInfo().targetSdkVersion >= 17 ? JavascriptInterface.class : null);
		javaBridge.addNamedObject(object, name);
		startBridgeThread();
		native_setBridgeScript(widget, javaBridge.script());
	}

	public void removeJavascriptInterface(String name) {
		if (destroyed || javaBridge == null)
			return;
		javaBridge.removeNamedObject(name);
		native_setBridgeScript(widget, javaBridge.script());
	}

	private static boolean bridgeThread;

	// As in the Chromium WebView, the interface methods run on one JavaBridge thread while the page waits.
	private static synchronized void startBridgeThread() {
		if (bridgeThread)
			return;
		bridgeThread = true;
		Thread thread = new Thread(new Runnable() {
			@Override
			public void run() {
				while (true) {
					long call = native_nextBridgeCall();
					if (call == 0)
						return;
					answerBridgeCall(call);
				}
			}
		}, "JavaBridge");
		thread.setDaemon(true);
		thread.start();
	}

	private static void answerBridgeCall(long call) {
		String reply = null;
		try {
			WebView view = native_bridgeView(call);
			JavaBridge bridge = view == null ? null : view.javaBridge;
			String message = native_bridgeMessage(call);
			if (bridge != null && message == null)
				bridge.documentAvailable();
			else if (bridge != null)
				reply = bridge.invoke(message);
		} catch (Throwable t) {
			Log.w("WebView", "JavaBridge call failed", t);
		}
		native_bridgeReply(call, reply);
	}

	@Export
	void internalEvaluateJavascriptResult(ValueCallback<String> resultCallback, String result) {
		resultCallback.onReceiveValue(result);
	}

	public void setWebChromeClient(WebChromeClient client) {
		webChromeClient = client;
	}

	public void removeAllViews() {}

	public void destroy() {
		if (destroyed)
			return;
		destroyed = true;
		frame = null;
		native_destroy(widget);
	}

	public void loadDataWithBaseURL(String baseUrl, String data, String mimeType, String encoding, String historyUrl) {
		this.historyUrl = historyUrl != null ? historyUrl : "about:blank";
		dataBaseUrl = baseUrl != null ? baseUrl : "about:blank";
		loadData(baseUrl, data, mimeType, encoding, baseUrl != null && baseUrl.startsWith("data:"));
	}

	private void loadData(String baseUrl, String data, String mimeType, String encoding, boolean dataUrl) {
		if (data == null)
			data = "";
		if ("base64".equals(encoding)) {
			data = new String(Base64.decode(data, 0));
		} else if (dataUrl) {
			int fragment = data.indexOf('#');
			data = Uri.decode(fragment < 0 ? data : data.substring(0, fragment));
		}
		if (mimeType != null && mimeType.contains(";")) {
			mimeType = mimeType.substring(0, mimeType.indexOf(";"));
		}
		if (mimeType == null || mimeType.isEmpty())
			mimeType = "text/html";
		// webkit doesn't allow overwriting the file:// uri scheme. So we replace it with the android-asset:// scheme
		data = data.replace("file:///android_asset/", "android-asset:///assets/");
		native_loadDataWithBaseURL(widget, baseUrl, data, mimeType, encoding);
	}

	public void loadUrl(String url) {
		loadUrl(url, Collections.<String, String>emptyMap());
	}

	public void postUrl(String url, byte[] postData) {
		load(url, "POST", Collections.<String, String>emptyMap(), postData);
	}

	public void loadUrl(String url, Map<String, String> additionalHttpHeaders) {
		if (url.startsWith("javascript:")) {
			evaluateJavascript(url.substring("javascript:".length()), null);
			return;
		}
		// webkit doesn't allow overwriting the file:// uri scheme. So we replace it with the android-asset:// scheme
		url = url.replace("file:///android_asset/", "android-asset:///assets/");
		load(url, "GET", additionalHttpHeaders, null);
	}

	private void load(String url, String method, Map<String, String> headers, byte[] body) {
		mainUrl = url;
		historyUrl = null;
		String[] pairs = new String[headers.size() * 2];
		int i = 0;
		for (Map.Entry<String, String> header : headers.entrySet()) {
			pairs[i++] = header.getKey();
			pairs[i++] = header.getValue();
		}
		native_loadUrl(widget, url, method, pairs, body);
	}

	public void stopLoading() {
		native_stop(widget);
	}

	public void reload() {
		native_reload(widget);
	}

	public boolean canGoBack() {
		return canGoBackOrForward(-1);
	}

	public void goBack() {
		goBackOrForward(-1);
	}

	public boolean canGoForward() {
		return canGoBackOrForward(1);
	}

	public void goForward() {
		goBackOrForward(1);
	}

	public boolean canGoBackOrForward(int steps) {
		int index = history.getCurrentIndex() + steps;
		return index >= 0 && index < history.getSize();
	}

	public void goBackOrForward(int steps) {
		if (steps != 0 && canGoBackOrForward(steps))
			native_go(widget, steps);
	}

	public WebBackForwardList copyBackForwardList() {
		return history;
	}

	public WebBackForwardList saveState(Bundle outState) {
		if (outState == null || history.getSize() == 0)
			return null;
		history.save(outState);
		return history;
	}

	/* The engine cannot take a list of pages, so only the current page loads again. */
	public WebBackForwardList restoreState(Bundle inState) {
		AtlWebHistory saved = inState == null ? null : AtlWebHistory.restore(inState);
		WebHistoryItem item = saved == null ? null : saved.getCurrentItem();
		if (item == null)
			return null;
		loadUrl(item.getUrl());
		return saved;
	}

	public String getTitle() {
		WebHistoryItem item = history.getCurrentItem();
		return item == null ? "" : item.getTitle();
	}

	public String getOriginalUrl() {
		WebHistoryItem item = history.getCurrentItem();
		return historyUrl != null ? historyUrl : item == null ? getUrl() : item.getOriginalUrl();
	}

	/* The height in CSS pixels, or 0 until the page tells it after its load. */
	public int getContentHeight() {
		return contentHeight;
	}

	public int getProgress() {
		return progress;
	}

	public Bitmap getFavicon() {
		return null;
	}

	public SslCertificate getCertificate() {
		return null;
	}

	@Deprecated
	public void setCertificate(SslCertificate certificate) {}

	public void setFindListener(FindListener listener) {
		findListener = listener;
	}

	public void findAllAsync(String find) {
		lastFind = find;
		native_find(widget, find, true);
	}

	private String lastFind = "";

	public void findNext(boolean forward) {
		native_find(widget, lastFind, forward);
	}

	// The remote has no pointer, so no point of the page was touched.
	public HitTestResult getHitTestResult() {
		return new HitTestResult();
	}

	public void requestFocusNodeHref(final Message hrefMsg) {
		if (hrefMsg == null)
			return;
		evaluateJavascript("(function(){var e=document.activeElement,a=e&&e.closest('a'),i=e&&(e.tagName=='IMG'?e:e.querySelector('img'));" +
		    "return [a?a.href:'',a?a.textContent:'',i?i.src:''];})()", new ValueCallback<String>() {
			@Override
			public void onReceiveValue(String value) {
				Bundle data = hrefMsg.getData();
				try {
					JSONArray link = new JSONArray(value);
					data.putString("url", link.getString(0));
					data.putString("title", link.getString(1));
					data.putString("src", link.getString(2));
				} catch (JSONException e) {
					// The page does not answer without JavaScript.
				}
				hrefMsg.sendToTarget();
			}
		});
	}

	public void requestImageRef(final Message msg) {
		evaluateJavascript("(function(){var e=document.activeElement,i=e&&(e.tagName=='IMG'?e:e.querySelector('img'));return i?[i.src]:[];})()", new ValueCallback<String>() {
			@Override
			public void onReceiveValue(String value) {
				String src = null;
				try {
					src = new JSONArray(value).optString(0, null);
				} catch (JSONException e) {
					// The page does not answer without JavaScript.
				}
				msg.getData().putString("url", src);
				msg.sendToTarget();
			}
		});
	}

	public void documentHasImages(final Message response) {
		evaluateJavascript("document.images.length>0", new ValueCallback<String>() {
			@Override
			public void onReceiveValue(String value) {
				response.arg1 = "true".equals(value) ? 1 : 0;
				response.sendToTarget();
			}
		});
	}

	public boolean canZoomIn() {
		return false;
	}

	public boolean canZoomOut() {
		return false;
	}

	public boolean zoomIn() {
		return false;
	}

	public boolean zoomOut() {
		return false;
	}

	public void invokeZoomPicker() {}

	public boolean pageUp(boolean top) {
		return scrollPage(top ? "scrollTo(0,0)" : "scrollBy(0,-innerHeight/2)");
	}

	public boolean pageDown(boolean bottom) {
		return scrollPage(bottom ? "scrollTo(0,document.documentElement.scrollHeight)" : "scrollBy(0,innerHeight/2)");
	}

	private boolean scrollPage(String script) {
		evaluateJavascript(script, null);
		return true;
	}

	public void zoomBy(float zoomFactor) {
		if (zoomFactor < 0.01 || zoomFactor > 100.0)
			throw new IllegalArgumentException("zoomFactor must be between 0.01 and 100.");
	}

	private int rendererPriority = RENDERER_PRIORITY_IMPORTANT;
	private boolean rendererWaived;

	public void setRendererPriorityPolicy(int rendererRequestedPriority, boolean waivedWhenNotVisible) {
		rendererPriority = rendererRequestedPriority;
		rendererWaived = waivedWhenNotVisible;
	}

	public int getRendererRequestedPriority() {
		return rendererPriority;
	}

	public boolean getRendererPriorityWaivedWhenNotVisible() {
		return rendererWaived;
	}

	// The engine gives no access to its render process.
	public WebViewRenderProcess getWebViewRenderProcess() {
		return null;
	}

	private WebViewRenderProcessClient renderProcessClient;

	public void setWebViewRenderProcessClient(java.util.concurrent.Executor executor, WebViewRenderProcessClient client) {
		renderProcessClient = client;
	}

	public void setWebViewRenderProcessClient(WebViewRenderProcessClient client) {
		renderProcessClient = client;
	}

	public WebViewRenderProcessClient getWebViewRenderProcessClient() {
		return renderProcessClient;
	}

	public void setNetworkAvailable(boolean networkUp) {}

	// The timers of all views stop, as in Android.
	public void pauseTimers() {
		native_pauseTimers(true);
	}

	public void freeMemory() {}

	public void setHorizontalScrollbarOverlay(boolean overlay) {}

	public boolean overlayHorizontalScrollbar() {
		return true;
	}

	public boolean overlayVerticalScrollbar() {
		return false;
	}

	@Deprecated
	public void setPictureListener(PictureListener listener) {}

	@Deprecated
	public void setHttpAuthUsernamePassword(String host, String realm, String username, String password) {
		WebViewDatabase.getInstance(getContext()).setHttpAuthUsernamePassword(host, realm, username, password);
	}

	@Deprecated
	public String[] getHttpAuthUsernamePassword(String host, String realm) {
		return WebViewDatabase.getInstance(getContext()).getHttpAuthUsernamePassword(host, realm);
	}

	public static void clearClientCertPreferences(Runnable onCleared) {
		if (onCleared != null)
			new android.os.Handler(android.os.Looper.getMainLooper()).post(onCleared);
	}

	public static void enableSlowWholeDocumentDraw() {}

	public static void disableWebView() {}

	// to be used by native code
	@Export
	AssetManager internalGetAssetManager() {
		return getContext().getResources().getAssets();
	}

	public void onPause() {
		if (paused)
			return;
		paused = true;
		native_setFrames(widget, false);
	}

	public void onResume() {
		if (!paused)
			return;
		paused = false;
		invalidate();
	}

	public boolean isPaused() {
		return paused;
	}

	public void resumeTimers() {
		native_pauseTimers(false);
	}

	public void loadData(String data, String mimeType, String encoding) {
		historyUrl = null;
		loadData("about:blank", data, mimeType, encoding, true);
	}

	public void evaluateJavascript(String script, ValueCallback<String> resultCallback) {
		if (destroyed)
			return;
		native_evaluateJavascript(widget, script, resultCallback);
	}

	public WebMessagePort[] createWebMessageChannel() {
		return channels.create();
	}

	public void postWebMessage(WebMessage message, Uri targetOrigin) {
		channels.post(message, targetOrigin);
	}

	/* The callback runs on the main thread after the next frame of the page that has the changes up to now. */
	public void postVisualStateCallback(long requestId, VisualStateCallback callback) {
		channels.postVisualState(requestId, callback);
	}

	@Export
	void internalPortMessage(String message) {
		channels.fromPage(message);
	}

	public static void setWebContentsDebuggingEnabled(boolean enabled) {}

	public void clearFormData() {
		native_clearFormData();
	}

	public void clearHistory() {
		native_clearHistory(widget);
	}

	public void clearMatches() {
		lastFind = "";
		native_find(widget, "", true);
	}

	public void clearSslPreferences() {}

	// The engine clears its memory and disk cache together.
	public void clearCache(boolean includeDiskFiles) {
		native_clearCache();
	}

	// directly accessed by androidx WebViewGlueCommunicator to get ClassLoader
	private static Object getFactory() {
		return new Object();
	}

	static native String native_engineVersion();
	private native long native_create();
	private native void native_loadDataWithBaseURL(long widget, String baseUrl, String data, String mimeType, String encoding);
	private native void native_loadUrl(long widget, String url, String method, String[] headers, byte[] body);
	private native void native_setSettings(long widget, String userAgent, boolean javaScript, boolean overview);
	private native void native_go(long widget, int steps);
	private native void native_reload(long widget);
	private native void native_stop(long widget);
	private native void native_find(long widget, String text, boolean forward);
	static native void native_setCookiePolicy(int policy);
	static native void native_clearCookies();
	private static native void native_clearCache();
	private static native void native_clearFormData();
	private native void native_clearHistory(long widget);
	private static native void native_pauseTimers(boolean paused);
	private native long native_frameSize(long widget, int width, int height);
	private native void native_copyFrame(long widget, Bitmap frame);
	private native void native_setIntercept(long widget, boolean intercept);
	private native void native_setOverride(long widget, boolean override);
	private static native long native_nextIntercept();
	private static native WebView native_interceptView(long request);
	private static native String native_interceptUrl(long request);
	private static native String native_interceptMethod(long request);
	private static native void native_interceptAnswer(long request, int status, String reason, String type, String[] headers, byte[] body);
	private native boolean native_sendKey(long widget, int keyCode, boolean down, int unicode);
	private native void native_setBridgeScript(long widget, String script);
	private static native long native_nextBridgeCall();
	private static native WebView native_bridgeView(long call);
	private static native String native_bridgeMessage(long call);
	private static native void native_bridgeReply(long call, String reply);
	private native void native_evaluateJavascript(long widget, String script, ValueCallback<String> resultCallback);
	private native void native_setFrames(long widget, boolean frames);
	private native void native_destroy(long widget);

	// ATL has no address finder, so no address is found.
	public static String findAddress(String addr) {
		if (addr == null) {
			throw new NullPointerException("addr is null");
		}
		return null;
	}

	public static android.net.Uri getSafeBrowsingPrivacyPolicyUrl() {
		return null;
	}

	public static ClassLoader getWebViewClassLoader() {
		return null;
	}

	public static void setDataDirectorySuffix(String suffix) {
		if (suffix.indexOf(java.io.File.separatorChar) >= 0) {
			throw new IllegalArgumentException("Suffix " + suffix + " contains a path separator");
		}
	}

	public static void setSafeBrowsingWhitelist(java.util.List<String> hosts, ValueCallback<Boolean> callback) {}

	public static void startSafeBrowsing(android.content.Context context, ValueCallback<Boolean> callback) {}

	// generated stubs
	public java.lang.String getUrl() { return historyUrl != null ? historyUrl : mainUrl.isEmpty() ? null : mainUrl.replace("android-asset:///assets/", "file:///android_asset/"); }
	public android.webkit.WebChromeClient getWebChromeClient() { return webChromeClient; }
	public android.webkit.WebViewClient getWebViewClient() { return webViewClient; }
	public android.os.Looper getWebViewLooper() { return null; }

	@Override
	public CharSequence getAccessibilityClassName() {
		return WebView.class.getName();
	}
}
