package android.webkit;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Build;

/* The settings of one WebView. The engine of the TV takes only the user agent and JavaScript. */
final class AtlWebSettings extends WebSettings {
	static final String USER_AGENT = "Mozilla/5.0 (Linux; Android 12; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/" + WebView.native_engineVersion() + " Safari/537.36";

	private final WebView view;
	private String userAgent = USER_AGENT;
	private boolean javaScriptEnabled;
	private int forceDark = FORCE_DARK_AUTO;
	private boolean supportZoom = true;
	private boolean mediaPlaybackRequiresUserGesture = true;
	private boolean builtInZoomControls;
	private boolean displayZoomControls = true;
	private boolean allowFileAccess;
	private boolean allowContentAccess = true;
	private boolean loadWithOverviewMode;
	private boolean saveFormData = true;
	private int textZoom;
	private boolean acceptThirdPartyCookies;
	private ZoomDensity defaultZoom = ZoomDensity.MEDIUM;
	private boolean useWideViewPort;
	private boolean supportMultipleWindows;
	private LayoutAlgorithm layoutAlgorithm = LayoutAlgorithm.NARROW_COLUMNS;
	private String standardFontFamily = "sans-serif";
	private String fixedFontFamily = "monospace";
	private String sansSerifFontFamily = "sans-serif";
	private String serifFontFamily = "serif";
	private String cursiveFontFamily = "cursive";
	private String fantasyFontFamily = "fantasy";
	private int minimumFontSize = 8;
	private int minimumLogicalFontSize = 8;
	private int defaultFontSize = 16;
	private int defaultFixedFontSize = 13;
	private boolean loadsImagesAutomatically = true;
	private boolean blockNetworkImage;
	private boolean blockNetworkLoads;
	private boolean allowUniversalAccessFromFileURLs;
	private boolean allowFileAccessFromFileURLs;
	private PluginState pluginState = PluginState.OFF;
	private String databasePath = "";
	private boolean databaseEnabled;
	private boolean domStorageEnabled;
	private boolean javaScriptCanOpenWindowsAutomatically;
	private String defaultTextEncodingName = "UTF-8";
	private int cacheMode = LOAD_DEFAULT;
	private int mixedContentMode;
	private boolean videoOverlayForEmbeddedEncryptedVideoEnabled;
	private boolean offscreenPreRaster;
	private int disabledActionModeMenuItems;

	AtlWebSettings(WebView view, Context context) {
		this.view = view;
		int target = context.getApplicationInfo().targetSdkVersion;
		allowFileAccess = target < Build.VERSION_CODES.R;
		mixedContentMode = target < Build.VERSION_CODES.LOLLIPOP ? MIXED_CONTENT_ALWAYS_ALLOW : MIXED_CONTENT_NEVER_ALLOW;
		textZoom = Math.round(context.getResources().getConfiguration().fontScale * 100);
	}

	@Override
	public void setUserAgentString(String value) {
		userAgent = value == null || value.isEmpty() ? USER_AGENT : value;
		view.settingsChanged();
	}

	@Override
	public String getUserAgentString() {
		return userAgent;
	}

	@Override
	public void setJavaScriptEnabled(boolean value) {
		javaScriptEnabled = value;
		view.settingsChanged();
	}

	@Override
	public boolean getJavaScriptEnabled() {
		return javaScriptEnabled;
	}

	@Override
	public void setForceDark(int value) {
		forceDark = value;
	}

	@Override
	public int getForceDark() {
		return forceDark;
	}

	@Override
	public void setPluginsEnabled(boolean value) {
		pluginState = value ? PluginState.ON : PluginState.OFF;
	}

	@Override
	public boolean getPluginsEnabled() {
		return pluginState == PluginState.ON;
	}

	// The engine has no safe browsing.
	@Override
	public void setSafeBrowsingEnabled(boolean value) {}

	@Override
	public boolean getSafeBrowsingEnabled() {
		return false;
	}

	@Override
	public void setSupportZoom(boolean value) {
		supportZoom = value;
	}

	@Override
	public boolean supportZoom() {
		return supportZoom;
	}

	@Override
	public void setMediaPlaybackRequiresUserGesture(boolean value) {
		mediaPlaybackRequiresUserGesture = value;
	}

	@Override
	public boolean getMediaPlaybackRequiresUserGesture() {
		return mediaPlaybackRequiresUserGesture;
	}

	@Override
	public void setBuiltInZoomControls(boolean value) {
		builtInZoomControls = value;
	}

	@Override
	public boolean getBuiltInZoomControls() {
		return builtInZoomControls;
	}

	@Override
	public void setDisplayZoomControls(boolean value) {
		displayZoomControls = value;
	}

	@Override
	public boolean getDisplayZoomControls() {
		return displayZoomControls;
	}

	@Override
	public void setAllowFileAccess(boolean value) {
		allowFileAccess = value;
	}

	@Override
	public boolean getAllowFileAccess() {
		return allowFileAccess;
	}

	@Override
	public void setAllowContentAccess(boolean value) {
		allowContentAccess = value;
	}

	@Override
	public boolean getAllowContentAccess() {
		return allowContentAccess;
	}

	@Override
	public void setLoadWithOverviewMode(boolean value) {
		loadWithOverviewMode = value;
		view.settingsChanged();
	}

	@Override
	public boolean getLoadWithOverviewMode() {
		return loadWithOverviewMode;
	}

	@Override
	public void setSaveFormData(boolean value) {
		saveFormData = value;
	}

	@Override
	public boolean getSaveFormData() {
		return saveFormData;
	}

	@Override
	public void setTextZoom(int value) {
		textZoom = value;
	}

	@Override
	public int getTextZoom() {
		return textZoom;
	}

	@Override
	public void setAcceptThirdPartyCookies(boolean value) {
		acceptThirdPartyCookies = value;
	}

	@Override
	public boolean getAcceptThirdPartyCookies() {
		return acceptThirdPartyCookies;
	}

	@Override
	public void setDefaultZoom(ZoomDensity value) {
		defaultZoom = value;
	}

	@Override
	public ZoomDensity getDefaultZoom() {
		return defaultZoom;
	}

	@Override
	public void setUseWideViewPort(boolean value) {
		useWideViewPort = value;
		view.settingsChanged();
	}

	@Override
	public boolean getUseWideViewPort() {
		return useWideViewPort;
	}

	@Override
	public void setSupportMultipleWindows(boolean value) {
		supportMultipleWindows = value;
	}

	@Override
	public boolean supportMultipleWindows() {
		return supportMultipleWindows;
	}

	@Override
	public void setLayoutAlgorithm(LayoutAlgorithm value) {
		layoutAlgorithm = value;
	}

	@Override
	public LayoutAlgorithm getLayoutAlgorithm() {
		return layoutAlgorithm;
	}

	@Override
	public void setStandardFontFamily(String value) {
		standardFontFamily = value;
	}

	@Override
	public String getStandardFontFamily() {
		return standardFontFamily;
	}

	@Override
	public void setFixedFontFamily(String value) {
		fixedFontFamily = value;
	}

	@Override
	public String getFixedFontFamily() {
		return fixedFontFamily;
	}

	@Override
	public void setSansSerifFontFamily(String value) {
		sansSerifFontFamily = value;
	}

	@Override
	public String getSansSerifFontFamily() {
		return sansSerifFontFamily;
	}

	@Override
	public void setSerifFontFamily(String value) {
		serifFontFamily = value;
	}

	@Override
	public String getSerifFontFamily() {
		return serifFontFamily;
	}

	@Override
	public void setCursiveFontFamily(String value) {
		cursiveFontFamily = value;
	}

	@Override
	public String getCursiveFontFamily() {
		return cursiveFontFamily;
	}

	@Override
	public void setFantasyFontFamily(String value) {
		fantasyFontFamily = value;
	}

	@Override
	public String getFantasyFontFamily() {
		return fantasyFontFamily;
	}

	@Override
	public void setMinimumFontSize(int value) {
		minimumFontSize = fontSize(value);
	}

	@Override
	public int getMinimumFontSize() {
		return minimumFontSize;
	}

	@Override
	public void setMinimumLogicalFontSize(int value) {
		minimumLogicalFontSize = fontSize(value);
	}

	@Override
	public int getMinimumLogicalFontSize() {
		return minimumLogicalFontSize;
	}

	@Override
	public void setDefaultFontSize(int value) {
		defaultFontSize = fontSize(value);
	}

	@Override
	public int getDefaultFontSize() {
		return defaultFontSize;
	}

	@Override
	public void setDefaultFixedFontSize(int value) {
		defaultFixedFontSize = fontSize(value);
	}

	@Override
	public int getDefaultFixedFontSize() {
		return defaultFixedFontSize;
	}

	@Override
	public void setLoadsImagesAutomatically(boolean value) {
		loadsImagesAutomatically = value;
	}

	@Override
	public boolean getLoadsImagesAutomatically() {
		return loadsImagesAutomatically;
	}

	@Override
	public void setBlockNetworkImage(boolean value) {
		blockNetworkImage = value;
	}

	@Override
	public boolean getBlockNetworkImage() {
		return blockNetworkImage;
	}

	@Override
	public void setBlockNetworkLoads(boolean value) {
		blockNetworkLoads = value;
	}

	@Override
	public boolean getBlockNetworkLoads() {
		return blockNetworkLoads;
	}

	@Override
	public void setAllowUniversalAccessFromFileURLs(boolean value) {
		allowUniversalAccessFromFileURLs = value;
	}

	@Override
	public boolean getAllowUniversalAccessFromFileURLs() {
		return allowUniversalAccessFromFileURLs;
	}

	@Override
	public void setAllowFileAccessFromFileURLs(boolean value) {
		allowFileAccessFromFileURLs = value;
	}

	@Override
	public boolean getAllowFileAccessFromFileURLs() {
		return allowFileAccessFromFileURLs;
	}

	@Override
	public void setPluginState(PluginState value) {
		pluginState = value;
	}

	@Override
	public PluginState getPluginState() {
		return pluginState;
	}

	@Override
	public void setDatabasePath(String value) {
		databasePath = value;
	}

	@Override
	public String getDatabasePath() {
		return databasePath;
	}

	@Override
	public void setGeolocationDatabasePath(String value) {}

	@Override
	public void setAppCacheEnabled(boolean value) {}

	@Override
	public void setAppCachePath(String value) {}

	@Override
	public void setAppCacheMaxSize(long value) {}

	@Override
	public void setDatabaseEnabled(boolean value) {
		databaseEnabled = value;
	}

	@Override
	public boolean getDatabaseEnabled() {
		return databaseEnabled;
	}

	@Override
	public void setDomStorageEnabled(boolean value) {
		domStorageEnabled = value;
	}

	@Override
	public boolean getDomStorageEnabled() {
		return domStorageEnabled;
	}

	@Override
	public void setGeolocationEnabled(boolean value) {}

	@Override
	public void setJavaScriptCanOpenWindowsAutomatically(boolean value) {
		javaScriptCanOpenWindowsAutomatically = value;
	}

	@Override
	public boolean getJavaScriptCanOpenWindowsAutomatically() {
		return javaScriptCanOpenWindowsAutomatically;
	}

	@Override
	public void setDefaultTextEncodingName(String value) {
		defaultTextEncodingName = value;
	}

	@Override
	public String getDefaultTextEncodingName() {
		return defaultTextEncodingName;
	}

	@Override
	public void setNeedInitialFocus(boolean value) {}

	@Override
	public void setRenderPriority(RenderPriority value) {}

	@Override
	public void setCacheMode(int value) {
		cacheMode = value;
	}

	@Override
	public int getCacheMode() {
		return cacheMode;
	}

	@Override
	public void setMixedContentMode(int value) {
		mixedContentMode = value;
	}

	@Override
	public int getMixedContentMode() {
		return mixedContentMode;
	}

	@Override
	public void setVideoOverlayForEmbeddedEncryptedVideoEnabled(boolean value) {
		videoOverlayForEmbeddedEncryptedVideoEnabled = value;
	}

	@Override
	public boolean getVideoOverlayForEmbeddedEncryptedVideoEnabled() {
		return videoOverlayForEmbeddedEncryptedVideoEnabled;
	}

	@Override
	public void setOffscreenPreRaster(boolean value) {
		offscreenPreRaster = value;
	}

	@Override
	public boolean getOffscreenPreRaster() {
		return offscreenPreRaster;
	}

	@Override
	public void setDisabledActionModeMenuItems(int value) {
		disabledActionModeMenuItems = value;
	}

	@Override
	public int getDisabledActionModeMenuItems() {
		return disabledActionModeMenuItems;
	}

	@Override
	public void setNavDump(boolean value) {}

	@Override
	public boolean getNavDump() {
		return false;
	}

	@Override
	public void setSavePassword(boolean value) {}

	@Override
	public boolean getSavePassword() {
		return false;
	}

	@Override
	public void setLightTouchEnabled(boolean value) {}

	@Override
	public boolean getLightTouchEnabled() {
		return false;
	}

	@Override
	public void setUseWebViewBackgroundForOverscrollBackground(boolean value) {}

	@Override
	public boolean getUseWebViewBackgroundForOverscrollBackground() {
		return false;
	}

	@Override
	public void setEnableSmoothTransition(boolean value) {}

	@Override
	public boolean enableSmoothTransition() {
		return false;
	}

	@Override
	public void setUserAgent(int value) {}

	@Override
	public int getUserAgent() {
		return 0;
	}

	private static int fontSize(int value) {
		return Math.max(1, Math.min(value, 72));
	}
}
