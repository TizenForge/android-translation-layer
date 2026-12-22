package android.webkit;

import android.net.Uri;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class URLUtil {

	static final String ASSET_BASE = "file:///android_asset/";
	static final String RESOURCE_BASE = "file:///android_res/";
	static final String FILE_BASE = "file:";
	static final String PROXY_BASE = "file:///cookieless_proxy/";
	static final String CONTENT_BASE = "content:";

	private static final Pattern CONTENT_DISPOSITION_PATTERN =
	    Pattern.compile("attachment;\\s*filename\\s*=\\s*(\"?)([^\"]*)\\1\\s*$",
	                    Pattern.CASE_INSENSITIVE);

	public static boolean isAssetUrl(String url) {
		return (null != url) && url.startsWith(ASSET_BASE);
	}

	public static boolean isResourceUrl(String url) {
		return (null != url) && url.startsWith(RESOURCE_BASE);
	}

	@Deprecated
	public static boolean isCookielessProxyUrl(String url) {
		return (null != url) && url.startsWith(PROXY_BASE);
	}

	public static boolean isFileUrl(String url) {
		return (null != url)
		    && (url.startsWith(FILE_BASE)
		        && !url.startsWith(ASSET_BASE)
		        && !url.startsWith(PROXY_BASE));
	}

	public static boolean isAboutUrl(String url) {
		return (null != url) && url.startsWith("about:");
	}

	public static boolean isDataUrl(String url) {
		return (null != url) && url.startsWith("data:");
	}

	public static boolean isJavaScriptUrl(String url) {
		return (null != url) && url.startsWith("javascript:");
	}

	public static boolean isHttpUrl(String url) {
		return (null != url)
		    && (url.length() > 6)
		    && url.substring(0, 7).equalsIgnoreCase("http://");
	}

	public static boolean isHttpsUrl(String url) {
		return (null != url)
		    && (url.length() > 7)
		    && url.substring(0, 8).equalsIgnoreCase("https://");
	}

	public static boolean isNetworkUrl(String url) {
		if (url == null || url.length() == 0) {
			return false;
		}
		return isHttpUrl(url) || isHttpsUrl(url);
	}

	public static boolean isContentUrl(String url) {
		return (null != url) && url.startsWith(CONTENT_BASE);
	}

	public static boolean isValidUrl(String url) {
		if (url == null || url.length() == 0) {
			return false;
		}

		return (isAssetUrl(url)
		        || isResourceUrl(url)
		        || isFileUrl(url)
		        || isAboutUrl(url)
		        || isHttpUrl(url)
		        || isHttpsUrl(url)
		        || isJavaScriptUrl(url)
		        || isContentUrl(url));
	}

	public static String stripAnchor(String url) {
		int anchorIndex = url.indexOf('#');
		if (anchorIndex != -1) {
			return url.substring(0, anchorIndex);
		}
		return url;
	}

	public static String guessFileName(String url, String contentDisposition, String mimeType) {
		String filename = null;
		String extension = null;

		if (contentDisposition != null) {
			filename = parseContentDisposition(contentDisposition);
			if (filename != null) {
				int index = filename.lastIndexOf('/') + 1;
				if (index > 0) {
					filename = filename.substring(index);
				}
			}
		}

		if (filename == null) {
			String decodedUrl = Uri.decode(url);
			if (decodedUrl != null) {
				int queryIndex = decodedUrl.indexOf('?');
				if (queryIndex > 0) {
					decodedUrl = decodedUrl.substring(0, queryIndex);
				}
				if (!decodedUrl.endsWith("/")) {
					int index = decodedUrl.lastIndexOf('/') + 1;
					if (index > 0) {
						filename = decodedUrl.substring(index);
					}
				}
			}
		}

		if (filename == null) {
			filename = "downloadfile";
		}

		int dotIndex = filename.indexOf('.');
		if (dotIndex < 0) {
			if (mimeType != null) {
				extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType);
				if (extension != null) {
					extension = "." + extension;
				}
			}
			if (extension == null) {
				if (mimeType != null && mimeType.toLowerCase(Locale.ROOT).startsWith("text/")) {
					if (mimeType.equalsIgnoreCase("text/html")) {
						extension = ".html";
					} else {
						extension = ".txt";
					}
				} else {
					extension = ".bin";
				}
			}
		} else {
			if (mimeType != null) {
				int lastDotIndex = filename.lastIndexOf('.');
				String typeFromExt = MimeTypeMap.getSingleton().getMimeTypeFromExtension(
				    filename.substring(lastDotIndex + 1));
				if (typeFromExt != null && !typeFromExt.equalsIgnoreCase(mimeType)) {
					extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType);
					if (extension != null) {
						extension = "." + extension;
					}
				}
			}
			if (extension == null) {
				extension = filename.substring(dotIndex);
			}
			filename = filename.substring(0, dotIndex);
		}

		return filename + extension;
	}

	static String parseContentDisposition(String contentDisposition) {
		try {
			Matcher m = CONTENT_DISPOSITION_PATTERN.matcher(contentDisposition);
			if (m.find()) {
				return m.group(2);
			}
		} catch (IllegalStateException ex) {
		}
		return null;
	}
}
