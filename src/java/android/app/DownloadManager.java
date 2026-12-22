package android.app;

import android.content.Context;
import android.content.Intent;
import android.content.ContentUris;
import android.database.Cursor;
import android.database.CursorWrapper;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.text.TextUtils;
import android.webkit.MimeTypeMap;
import android.util.Pair;
import android.util.Slog;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.ProtocolException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class DownloadManager {
	private static final String TAG = "DownloadManager";

	public final static String COLUMN_ID = "_id";
	public final static String COLUMN_TITLE = "title";
	public final static String COLUMN_DESCRIPTION = "description";
	public final static String COLUMN_URI = "uri";
	public final static String COLUMN_MEDIA_TYPE = "media_type";
	public final static String COLUMN_TOTAL_SIZE_BYTES = "total_size";
	public final static String COLUMN_LOCAL_URI = "local_uri";
	public final static String COLUMN_LOCAL_FILENAME = "local_filename";
	public final static String COLUMN_STATUS = "status";
	public final static String COLUMN_FILE_NAME_HINT = "hint";
	public final static String COLUMN_REASON = "reason";
	public final static String COLUMN_BYTES_DOWNLOADED_SO_FAR = "bytes_so_far";
	public final static String COLUMN_LAST_MODIFIED_TIMESTAMP = "last_modified_timestamp";
	public static final String COLUMN_MEDIAPROVIDER_URI = "mediaprovider_uri";
	public static final String COLUMN_DESTINATION = "destination";
	public static final String COLUMN_MEDIASTORE_URI = "mediastore_uri";
	public final static String COLUMN_ALLOW_WRITE = "allow_write";

	public final static int STATUS_PENDING = 1 << 0;
	public final static int STATUS_RUNNING = 1 << 1;
	public final static int STATUS_PAUSED = 1 << 2;
	public final static int STATUS_SUCCESSFUL = 1 << 3;
	public final static int STATUS_FAILED = 1 << 4;

	public final static int ERROR_UNKNOWN = 1000;
	public final static int ERROR_FILE_ERROR = 1001;
	public final static int ERROR_UNHANDLED_HTTP_CODE = 1002;
	public final static int ERROR_HTTP_DATA_ERROR = 1004;
	public final static int ERROR_TOO_MANY_REDIRECTS = 1005;
	public final static int ERROR_INSUFFICIENT_SPACE = 1006;
	public final static int ERROR_DEVICE_NOT_FOUND = 1007;
	public final static int ERROR_CANNOT_RESUME = 1008;
	public final static int ERROR_FILE_ALREADY_EXISTS = 1009;
	public final static int ERROR_BLOCKED = 1010;

	public final static int PAUSED_WAITING_TO_RETRY = 1;
	public final static int PAUSED_WAITING_FOR_NETWORK = 2;
	public final static int PAUSED_QUEUED_FOR_WIFI = 3;
	public final static int PAUSED_UNKNOWN = 4;

	public final static String ACTION_DOWNLOAD_COMPLETE = "android.intent.action.DOWNLOAD_COMPLETE";
	public final static String ACTION_NOTIFICATION_CLICKED = "android.intent.action.DOWNLOAD_NOTIFICATION_CLICKED";
	public final static String ACTION_VIEW_DOWNLOADS = "android.intent.action.VIEW_DOWNLOADS";
	public static final String EXTRA_DOWNLOAD_ID = "extra_download_id";
	public static final String EXTRA_NOTIFICATION_CLICK_DOWNLOAD_IDS = "extra_click_download_ids";

	public static final String[] UNDERLYING_COLUMNS = new String[] {
	    COLUMN_ID,
	    COLUMN_LOCAL_FILENAME,
	    COLUMN_MEDIAPROVIDER_URI,
	    COLUMN_DESTINATION,
	    COLUMN_TITLE,
	    COLUMN_DESCRIPTION,
	    COLUMN_URI,
	    COLUMN_STATUS,
	    COLUMN_FILE_NAME_HINT,
	    COLUMN_MEDIA_TYPE,
	    COLUMN_TOTAL_SIZE_BYTES,
	    COLUMN_LAST_MODIFIED_TIMESTAMP,
	    COLUMN_BYTES_DOWNLOADED_SO_FAR,
	    COLUMN_ALLOW_WRITE,
	    COLUMN_LOCAL_URI,
	    COLUMN_REASON};

	private static final int DESTINATION_CACHE_PARTITION_PURGEABLE = 2;
	private static final int DESTINATION_FILE_URI = 4;
	private static final int DESTINATION_NON_DOWNLOADMANAGER_DOWNLOAD = 6;
	private static final String NON_DOWNLOADMANAGER_DOWNLOAD = "non-dwnldmngr-download-dont-retry2download";

	private static final List<Download> downloads = new ArrayList<>();
	private static long nextId = 1;
	private static final Random random = new Random();
	private static boolean cacheCleaned;
	private static final Pattern CONTENT_DISPOSITION_PATTERN = Pattern.compile("attachment;\\s*filename\\s*=\\s*\"([^\"]*)\"");

	private static final Uri ALL_DOWNLOADS_CONTENT_URI = Uri.parse("content://downloads/all_downloads");

	private final Context context;
	private boolean mAccessFilename;

	public DownloadManager(Context context) {
		this.context = context;
		synchronized (downloads) {
			if (!cacheCleaned) {
				cacheCleaned = true;
				File[] orphans = downloadsDir(context).listFiles();
				if (orphans != null) {
					for (File orphan : orphans)
						orphan.delete();
				}
			}
		}
		mAccessFilename = context.getApplicationInfo().targetSdkVersion < Build.VERSION_CODES.N;
	}

	public void setAccessFilename(boolean accessFilename) {
		mAccessFilename = accessFilename;
	}

	public static class Request {
		public static final int NETWORK_MOBILE = 1 << 0;
		public static final int NETWORK_WIFI = 1 << 1;
		public static final int VISIBILITY_VISIBLE = 0;
		public static final int VISIBILITY_VISIBLE_NOTIFY_COMPLETED = 1;
		public static final int VISIBILITY_HIDDEN = 2;
		public static final int VISIBILITY_VISIBLE_NOTIFY_ONLY_COMPLETION = 3;

		private Uri mUri;
		private Uri mDestinationUri;
		private List<Pair<String, String>> mRequestHeaders = new ArrayList<Pair<String, String>>();
		private CharSequence mTitle;
		private CharSequence mDescription;
		private String mMimeType;
		private int mNotificationVisibility = VISIBILITY_VISIBLE;

		public Request(Uri uri) {
			if (uri == null) {
				throw new NullPointerException();
			}
			String scheme = uri.getScheme();
			if (scheme == null || (!scheme.equals("http") && !scheme.equals("https"))) {
				throw new IllegalArgumentException("Can only download HTTP/HTTPS URIs: " + uri);
			}
			mUri = uri;
		}

		Request(String uri) {
			mUri = Uri.parse(uri);
		}

		public Request setDestinationUri(Uri uri) {
			mDestinationUri = uri;
			return this;
		}

		public Request setDestinationInExternalFilesDir(Context context, String dirType, String subPath) {
			final File file = context.getExternalFilesDir(dirType);
			if (file == null) {
				throw new IllegalStateException("Failed to get external storage files directory");
			} else if (file.exists()) {
				if (!file.isDirectory()) {
					throw new IllegalStateException(file.getAbsolutePath() + " already exists and is not a directory");
				}
			} else if (!file.mkdirs()) {
				throw new IllegalStateException("Unable to create directory: " + file.getAbsolutePath());
			}
			setDestinationFromBase(file, subPath);
			return this;
		}

		public Request setDestinationInExternalPublicDir(String dirType, String subPath) {
			File file = Environment.getExternalStoragePublicDirectory(dirType);
			if (file == null) {
				throw new IllegalStateException("Failed to get external storage public directory");
			}
			if (file.exists()) {
				if (!file.isDirectory()) {
					throw new IllegalStateException(file.getAbsolutePath() + " already exists and is not a directory");
				}
			} else if (!file.mkdirs()) {
				throw new IllegalStateException("Unable to create directory: " + file.getAbsolutePath());
			}
			setDestinationFromBase(file, subPath);
			return this;
		}

		private void setDestinationFromBase(File base, String subPath) {
			if (subPath == null) {
				throw new NullPointerException("subPath cannot be null");
			}
			mDestinationUri = Uri.withAppendedPath(Uri.fromFile(base), subPath);
		}

		public void allowScanningByMediaScanner() {}

		public Request addRequestHeader(String header, String value) {
			if (header == null) {
				throw new NullPointerException("header cannot be null");
			}
			if (header.contains(":")) {
				throw new IllegalArgumentException("header may not contain ':'");
			}
			if (value == null) {
				value = "";
			}
			mRequestHeaders.add(Pair.create(header, value));
			return this;
		}

		public Request setTitle(CharSequence title) {
			mTitle = title;
			return this;
		}

		public Request setDescription(CharSequence description) {
			mDescription = description;
			return this;
		}

		public Request setMimeType(String mimeType) {
			mMimeType = mimeType;
			return this;
		}

		public Request setShowRunningNotification(boolean show) { return this; }

		public Request setNotificationVisibility(int visibility) {
			mNotificationVisibility = visibility;
			return this;
		}

		public Request setAllowedNetworkTypes(int flags) { return this; }

		public Request setAllowedOverRoaming(boolean allowed) { return this; }

		public Request setAllowedOverMetered(boolean allow) { return this; }

		public Request setRequiresCharging(boolean requiresCharging) { return this; }

		public Request setRequiresDeviceIdle(boolean requiresDeviceIdle) { return this; }

		public Request setVisibleInDownloadsUi(boolean isVisible) { return this; }
	}

	public static class Query {
		private long[] mIds = null;
		private Integer mStatusFlags = null;

		public Query setFilterById(long... ids) {
			mIds = ids;
			return this;
		}

		public Query setFilterByStatus(int flags) {
			mStatusFlags = flags;
			return this;
		}

		public Query setOnlyIncludeVisibleInDownloadsUi(boolean value) {
			return this;
		}

		boolean matches(Download d) {
			if (mStatusFlags != null && (translateStatus(d.status) & mStatusFlags) == 0)
				return false;
			if (mIds == null)
				return true;
			for (long id : mIds) {
				if (id == d.id)
					return true;
			}
			return false;
		}
	}

	private static final class Download {
		long id;
		Request request;
		File hintFile;
		File file;
		int destination;
		String mediaType;
		String hint;
		String title;
		String description;
		String packageName;
		int status = P_STATUS_PENDING;
		int numFailed;
		long retryAfter;
		String errorMsg;
		boolean madeProgress;
		URL url;
		String eTag;
		long totalBytes = -1;
		long currentBytes;
		long lastModified;
		Uri mediaStoreUri;
		boolean deleted;
		boolean allowWrite;
	}

	public long enqueue(Request request) {
		final Download d = new Download();
		d.request = request;
		d.mediaType = request.mMimeType;
		d.title = request.mTitle != null ? request.mTitle.toString() : "";
		d.description = request.mDescription != null ? request.mDescription.toString() : "";
		d.packageName = context.getPackageName();
		d.lastModified = System.currentTimeMillis();
		if (request.mDestinationUri != null) {
			d.hintFile = checkFileUriDestination(context, request.mDestinationUri);
			d.hint = Uri.fromFile(d.hintFile).toString();
			d.destination = DESTINATION_FILE_URI;
		} else {
			d.destination = DESTINATION_CACHE_PARTITION_PURGEABLE;
		}
		synchronized (downloads) {
			d.id = nextId++;
			downloads.add(d);
		}
		final Context appContext = context.getApplicationContext() != null ? context.getApplicationContext() : context;
		new Thread(new Runnable() {
			@Override
			public void run() {
				runDownload(appContext, d);
			}
		}, "DownloadManager-" + d.id).start();
		return d.id;
	}

	private static File checkFileUriDestination(Context context, Uri uri) {
		String scheme = uri.getScheme();
		if (scheme == null || !scheme.equals("file")) {
			throw new IllegalArgumentException("Not a file URI: " + uri);
		}
		String path = uri.getPath();
		if (path == null || ("/" + path + "/").contains("/../")) {
			throw new IllegalArgumentException("Invalid file URI: " + uri);
		}
		File file;
		try {
			file = new File(path).getCanonicalFile();
		} catch (IOException e) {
			throw new SecurityException(e);
		}
		// The data folder of an ATL app holds both Android/data/<pkg> and the public folders of AOSP
		if (contains(context.getDataDir(), file) && (!isInternal(context, file) || contains(new File(context.getDataDir(), "Android"), new File(path))))
			return file;
		throw new SecurityException("Unsupported path " + file);
	}

	private static boolean isInternal(Context context, File file) {
		File dataDir = context.getDataDir();
		for (String name : new String[] {"files", "cache", "code_cache", "databases", "no_backup", "shared_prefs"}) {
			if (contains(new File(dataDir, name), file))
				return true;
		}
		return contains(downloadsDir(context), file);
	}

	private static boolean contains(File dir, File file) {
		String dirPath;
		try {
			dirPath = dir.getCanonicalPath();
		} catch (IOException e) {
			return false;
		}
		String filePath = file.getPath();
		return filePath.equals(dirPath) || filePath.startsWith(dirPath.endsWith("/") ? dirPath : dirPath + "/");
	}

	private static final int P_STATUS_BAD_REQUEST = 400;
	private static final int P_STATUS_PENDING = 190;
	private static final int P_STATUS_RUNNING = 192;
	private static final int P_STATUS_PAUSED_BY_APP = 193;
	private static final int P_STATUS_WAITING_TO_RETRY = 194;
	private static final int P_STATUS_WAITING_FOR_NETWORK = 195;
	private static final int P_STATUS_QUEUED_FOR_WIFI = 196;
	private static final int P_STATUS_SUCCESS = 200;
	private static final int P_MIN_ARTIFICIAL_ERROR_STATUS = 488;
	private static final int P_STATUS_FILE_ALREADY_EXISTS_ERROR = 488;
	private static final int P_STATUS_CANNOT_RESUME = 489;
	private static final int P_STATUS_UNKNOWN_ERROR = 491;
	private static final int P_STATUS_FILE_ERROR = 492;
	private static final int P_STATUS_UNHANDLED_REDIRECT = 493;
	private static final int P_STATUS_UNHANDLED_HTTP_CODE = 494;
	private static final int P_STATUS_HTTP_DATA_ERROR = 495;
	private static final int P_STATUS_TOO_MANY_REDIRECTS = 497;
	private static final int P_STATUS_INSUFFICIENT_SPACE_ERROR = 498;
	private static final int P_STATUS_DEVICE_NOT_FOUND_ERROR = 499;
	private static final int HTTP_TEMP_REDIRECT = 307;
	private static final int HTTP_REQUESTED_RANGE_NOT_SATISFIABLE = 416;
	private static final int TIMEOUT_MS = 20 * 1000;
	private static final int MAX_REDIRECTS = 5;
	private static final int MAX_RETRIES = 5;
	private static final long RETRY_FIRST_DELAY_MS = 30 * 1000;
	private static final int MIN_RETRY_AFTER = 30;
	private static final int MAX_RETRY_AFTER = 24 * 60 * 60;

	private static final class StopRequest extends Exception {
		final int finalStatus;

		StopRequest(int finalStatus, String message, Throwable cause) {
			super(message, cause);
			this.finalStatus = finalStatus;
		}
	}

	private static boolean isStatusError(int status) {
		return status >= 400 && status < 600;
	}

	private static boolean isStatusRetryable(int status) {
		switch (status) {
			case P_STATUS_HTTP_DATA_ERROR:
			case HttpURLConnection.HTTP_UNAVAILABLE:
			case HttpURLConnection.HTTP_INTERNAL_ERROR:
			case P_STATUS_FILE_ERROR:
				return true;
			default:
				return false;
		}
	}

	private static int translateStatus(int status) {
		switch (status) {
			case P_STATUS_PENDING:
				return STATUS_PENDING;
			case P_STATUS_RUNNING:
				return STATUS_RUNNING;
			case P_STATUS_PAUSED_BY_APP:
			case P_STATUS_WAITING_TO_RETRY:
			case P_STATUS_WAITING_FOR_NETWORK:
			case P_STATUS_QUEUED_FOR_WIFI:
				return STATUS_PAUSED;
			case P_STATUS_SUCCESS:
				return STATUS_SUCCESSFUL;
			default:
				return STATUS_FAILED;
		}
	}

	private static int getReason(int status) {
		switch (translateStatus(status)) {
			case STATUS_FAILED:
				return getErrorCode(status);
			case STATUS_PAUSED:
				switch (status) {
					case P_STATUS_WAITING_TO_RETRY:
						return PAUSED_WAITING_TO_RETRY;
					case P_STATUS_WAITING_FOR_NETWORK:
						return PAUSED_WAITING_FOR_NETWORK;
					case P_STATUS_QUEUED_FOR_WIFI:
						return PAUSED_QUEUED_FOR_WIFI;
					default:
						return PAUSED_UNKNOWN;
				}
			default:
				return 0;
		}
	}

	private static int getErrorCode(int status) {
		if ((400 <= status && status < P_MIN_ARTIFICIAL_ERROR_STATUS) || (500 <= status && status < 600))
			return status;
		switch (status) {
			case P_STATUS_FILE_ERROR:
				return ERROR_FILE_ERROR;
			case P_STATUS_UNHANDLED_HTTP_CODE:
			case P_STATUS_UNHANDLED_REDIRECT:
				return ERROR_UNHANDLED_HTTP_CODE;
			case P_STATUS_HTTP_DATA_ERROR:
				return ERROR_HTTP_DATA_ERROR;
			case P_STATUS_TOO_MANY_REDIRECTS:
				return ERROR_TOO_MANY_REDIRECTS;
			case P_STATUS_INSUFFICIENT_SPACE_ERROR:
				return ERROR_INSUFFICIENT_SPACE;
			case P_STATUS_DEVICE_NOT_FOUND_ERROR:
				return ERROR_DEVICE_NOT_FOUND;
			case P_STATUS_CANNOT_RESUME:
				return ERROR_CANNOT_RESUME;
			case P_STATUS_FILE_ALREADY_EXISTS_ERROR:
				return ERROR_FILE_ALREADY_EXISTS;
			default:
				return ERROR_UNKNOWN;
		}
	}

	private static long fuzzDelay(long delay) {
		return delay + random.nextInt((int)(delay / 2));
	}

	private static void runDownload(Context context, Download d) {
		while (true) {
			synchronized (downloads) {
				if (d.deleted)
					return;
				d.status = P_STATUS_RUNNING;
				d.madeProgress = false;
			}
			int status;
			try {
				executeDownload(context, d);
				d.mediaStoreUri = scan(context, d.file);
				status = P_STATUS_SUCCESS;
			} catch (StopRequest e) {
				Slog.w(TAG, "download " + d.id + " stopped with status " + e.finalStatus, e);
				status = e.finalStatus;
				d.errorMsg = e.getMessage();
				if (isStatusRetryable(status)) {
					d.numFailed = d.madeProgress ? 1 : d.numFailed + 1;
					if (d.numFailed < MAX_RETRIES) {
						status = d.eTag == null && d.madeProgress ? P_STATUS_CANNOT_RESUME : P_STATUS_WAITING_TO_RETRY;
					}
				}
			} catch (RuntimeException e) {
				Slog.w(TAG, "download " + d.id + " failed", e);
				status = P_STATUS_UNKNOWN_ERROR;
				d.errorMsg = e.toString();
			}
			synchronized (downloads) {
				if (d.deleted) {
					if (d.file != null)
						d.file.delete();
					return;
				}
				if (isStatusError(status) && d.file != null) {
					truncate(d.file);
					d.totalBytes = d.file.length();
					d.file.delete();
					d.file = null;
				}
				if (status == P_STATUS_SUCCESS && d.totalBytes == -1)
					d.totalBytes = d.currentBytes;
				d.status = status;
				d.lastModified = System.currentTimeMillis();
				if (status != P_STATUS_WAITING_TO_RETRY)
					break;
				long delay = fuzzDelay(d.retryAfter > 0 ? d.retryAfter : RETRY_FIRST_DELAY_MS * (1 << (d.numFailed - 1)));
				long end = System.currentTimeMillis() + delay;
				long left;
				while (!d.deleted && (left = end - System.currentTimeMillis()) > 0) {
					try {
						downloads.wait(left);
					} catch (InterruptedException e) {
						return;
					}
				}
			}
		}
		sendComplete(context, d);
	}

	/** Adds a file outside the directories of the app to the media store. */
	private static Uri scan(Context context, File file) {
		String root = Environment.getExternalStorageDirectory().getPath() + "/";
		if (file == null || !file.getPath().startsWith(root) || file.getPath().startsWith(root + "Android/"))
			return null;
		try {
			return android.provider.MediaStore.scanFile(context.getContentResolver(), file);
		} catch (RuntimeException e) {
			Slog.w(TAG, "cannot add " + file + " to the media store", e);
			return null;
		}
	}

	private static void sendComplete(Context context, Download d) {
		Intent intent = new Intent(ACTION_DOWNLOAD_COMPLETE);
		intent.setPackage(context.getPackageName());
		intent.putExtra(EXTRA_DOWNLOAD_ID, d.id);
		context.sendBroadcast(intent);
	}

	private static String userAgent() {
		StringBuilder builder = new StringBuilder("AndroidDownloadManager");
		boolean validRelease = !TextUtils.isEmpty(Build.VERSION.RELEASE);
		boolean validId = !TextUtils.isEmpty(Build.ID);
		boolean includeModel = "REL".equals(Build.VERSION.CODENAME) && !TextUtils.isEmpty(Build.MODEL);
		if (validRelease)
			builder.append("/").append(Build.VERSION.RELEASE);
		builder.append(" (Linux; U; Android");
		if (validRelease)
			builder.append(" ").append(Build.VERSION.RELEASE);
		if (includeModel || validId)
			builder.append(";");
		if (includeModel)
			builder.append(" ").append(Build.MODEL);
		if (validId)
			builder.append(" Build/").append(Build.ID);
		return builder.append(")").toString();
	}

	private static void addRequestHeaders(Download d, HttpURLConnection conn) {
		for (Pair<String, String> header : d.request.mRequestHeaders)
			conn.addRequestProperty(header.first, header.second);
		if (conn.getRequestProperty("User-Agent") == null)
			conn.addRequestProperty("User-Agent", userAgent());
		conn.setRequestProperty("Accept-Encoding", "identity");
		conn.setRequestProperty("Connection", "close");
		if (d.currentBytes != 0) {
			if (d.eTag != null)
				conn.addRequestProperty("If-Match", d.eTag);
			conn.addRequestProperty("Range", "bytes=" + d.currentBytes + "-");
		}
	}

	private static void executeDownload(Context context, Download d) throws StopRequest {
		final boolean resuming = d.currentBytes != 0;
		URL url;
		try {
			url = d.url != null ? d.url : new URL(d.request.mUri.toString());
		} catch (MalformedURLException e) {
			throw new StopRequest(P_STATUS_BAD_REQUEST, e.getMessage(), e);
		}
		for (int redirects = 0; redirects < MAX_REDIRECTS; redirects++) {
			HttpURLConnection conn = null;
			try {
				conn = (HttpURLConnection) url.openConnection();
				conn.setInstanceFollowRedirects(false);
				conn.setConnectTimeout(TIMEOUT_MS);
				conn.setReadTimeout(TIMEOUT_MS);
				addRequestHeaders(d, conn);
				int code = conn.getResponseCode();
				switch (code) {
					case HttpURLConnection.HTTP_OK:
						if (resuming)
							throw new StopRequest(P_STATUS_CANNOT_RESUME, "Expected partial, but received OK", null);
						parseOkHeaders(context, d, conn);
						transferData(d, conn);
						return;
					case HttpURLConnection.HTTP_PARTIAL:
						if (!resuming)
							throw new StopRequest(P_STATUS_CANNOT_RESUME, "Expected OK, but received partial", null);
						transferData(d, conn);
						return;
					case HttpURLConnection.HTTP_MOVED_PERM:
					case HttpURLConnection.HTTP_MOVED_TEMP:
					case HttpURLConnection.HTTP_SEE_OTHER:
					case HTTP_TEMP_REDIRECT:
						url = new URL(url, conn.getHeaderField("Location"));
						if (code == HttpURLConnection.HTTP_MOVED_PERM)
							d.url = url;
						continue;
					case HttpURLConnection.HTTP_PRECON_FAILED:
						throw new StopRequest(P_STATUS_CANNOT_RESUME, "Precondition failed", null);
					case HTTP_REQUESTED_RANGE_NOT_SATISFIABLE:
						throw new StopRequest(P_STATUS_CANNOT_RESUME, "Requested range not satisfiable", null);
					case HttpURLConnection.HTTP_UNAVAILABLE:
						long retryAfter = conn.getHeaderFieldInt("Retry-After", -1);
						retryAfter = Math.max(MIN_RETRY_AFTER, Math.min(MAX_RETRY_AFTER, retryAfter));
						d.retryAfter = retryAfter * 1000;
						throw new StopRequest(code, conn.getResponseMessage(), null);
					case HttpURLConnection.HTTP_INTERNAL_ERROR:
						throw new StopRequest(code, conn.getResponseMessage(), null);
					default:
						String error = "Unhandled HTTP response: " + code + " " + conn.getResponseMessage();
						if (code >= 400 && code < 600)
							throw new StopRequest(code, error, null);
						else if (code >= 300 && code < 400)
							throw new StopRequest(P_STATUS_UNHANDLED_REDIRECT, error, null);
						else
							throw new StopRequest(P_STATUS_UNHANDLED_HTTP_CODE, error, null);
				}
			} catch (IOException e) {
				if (e instanceof ProtocolException && e.getMessage() != null && e.getMessage().startsWith("Unexpected status line"))
					throw new StopRequest(P_STATUS_UNHANDLED_HTTP_CODE, e.getMessage(), e);
				throw new StopRequest(P_STATUS_HTTP_DATA_ERROR, e.getMessage(), e);
			} finally {
				if (conn != null)
					conn.disconnect();
			}
		}
		throw new StopRequest(P_STATUS_TOO_MANY_REDIRECTS, "Too many redirects", null);
	}

	private static void parseOkHeaders(Context context, Download d, HttpURLConnection conn) throws StopRequest {
		if (d.file == null) {
			File file;
			try {
				file = generateSaveFile(context, d, conn.getHeaderField("Content-Disposition"), conn.getHeaderField("Content-Location"));
			} catch (IOException e) {
				throw new StopRequest(P_STATUS_FILE_ERROR, "Failed to generate filename: " + e, e);
			}
			synchronized (downloads) {
				d.file = file;
				if (d.title == null || d.title.isEmpty())
					d.title = file.getName();
			}
		}
		synchronized (downloads) {
			if (d.mediaType == null)
				d.mediaType = Intent.normalizeMimeType(conn.getContentType());
			d.totalBytes = conn.getHeaderField("Transfer-Encoding") == null ? headerLong(conn, "Content-Length") : -1;
			d.eTag = conn.getHeaderField("ETag");
		}
	}

	private static long headerLong(HttpURLConnection conn, String field) {
		try {
			return Long.parseLong(conn.getHeaderField(field));
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	private static void transferData(Download d, HttpURLConnection conn) throws StopRequest {
		boolean hasLength = d.totalBytes != -1;
		boolean isConnectionClose = "close".equalsIgnoreCase(conn.getHeaderField("Connection"));
		boolean isEncodingChunked = "chunked".equalsIgnoreCase(conn.getHeaderField("Transfer-Encoding"));
		if (!hasLength && !isConnectionClose && !isEncodingChunked)
			throw new StopRequest(P_STATUS_CANNOT_RESUME, "can't know size of download, giving up", null);
		InputStream in = null;
		OutputStream out = null;
		try {
			try {
				in = conn.getInputStream();
			} catch (IOException e) {
				throw new StopRequest(P_STATUS_HTTP_DATA_ERROR, e.getMessage(), e);
			}
			try {
				out = new FileOutputStream(d.file, d.currentBytes != 0);
			} catch (IOException e) {
				throw new StopRequest(P_STATUS_FILE_ERROR, e.getMessage(), e);
			}
			byte[] buffer = new byte[8192];
			while (true) {
				synchronized (downloads) {
					if (d.deleted)
						throw new StopRequest(P_STATUS_HTTP_DATA_ERROR, "Local halt requested", null);
				}
				int len;
				try {
					len = in.read(buffer);
				} catch (IOException e) {
					throw new StopRequest(P_STATUS_HTTP_DATA_ERROR, "Failed reading response: " + e, e);
				}
				if (len == -1)
					break;
				try {
					out.write(buffer, 0, len);
				} catch (IOException e) {
					throw new StopRequest(P_STATUS_FILE_ERROR, e.getMessage(), e);
				}
				synchronized (downloads) {
					d.madeProgress = true;
					d.currentBytes += len;
					d.lastModified = System.currentTimeMillis();
				}
			}
			if (d.totalBytes != -1 && d.currentBytes != d.totalBytes)
				throw new StopRequest(P_STATUS_HTTP_DATA_ERROR, "Content length mismatch; found " + d.currentBytes + " instead of " + d.totalBytes, null);
		} finally {
			try {
				if (in != null)
					in.close();
			} catch (IOException e) {
			}
			try {
				if (out != null)
					out.close();
			} catch (IOException e) {
			}
		}
	}

	private static void truncate(File file) {
		try {
			new FileOutputStream(file).close();
		} catch (IOException e) {
			Slog.w(TAG, "cannot truncate " + file, e);
		}
	}

	private static File downloadsDir(Context context) {
		return new File(context.getNoBackupFilesDir(), ".atl/downloads");
	}

	private static File generateSaveFile(Context context, Download d, String contentDisposition, String contentLocation) throws IOException {
		File parent;
		String name;
		if (d.destination == DESTINATION_FILE_URI) {
			parent = d.hintFile.getParentFile();
			name = d.hintFile.getName();
		} else {
			parent = downloadsDir(context);
			name = chooseFilename(d.request.mUri.toString(), contentDisposition, contentLocation);
		}
		if (!(parent.isDirectory() || parent.mkdirs()))
			throw new IOException("Failed to create parent for " + parent);
		String mimeType = d.request.mMimeType;
		int dotIndex = name.lastIndexOf('.');
		boolean missingExtension = dotIndex < 0;
		String prefix;
		String suffix;
		if (d.destination == DESTINATION_FILE_URI) {
			prefix = missingExtension ? name : name.substring(0, dotIndex);
			suffix = missingExtension ? "" : name.substring(dotIndex);
		} else if (missingExtension) {
			prefix = name;
			suffix = chooseExtensionFromMimeType(mimeType, true);
		} else {
			prefix = name.substring(0, dotIndex);
			suffix = chooseExtensionFromFilename(mimeType, name, dotIndex);
		}
		synchronized (downloads) {
			File file = new File(parent, generateAvailableFilenameLocked(parent, prefix, suffix));
			file.createNewFile();
			return file;
		}
	}

	private static String chooseFilename(String url, String contentDisposition, String contentLocation) {
		String filename = null;
		if (contentDisposition != null) {
			filename = parseContentDisposition(contentDisposition);
			if (filename != null) {
				int index = filename.lastIndexOf('/') + 1;
				if (index > 0)
					filename = filename.substring(index);
			}
		}
		if (filename == null && contentLocation != null) {
			String decodedContentLocation = Uri.decode(contentLocation);
			if (decodedContentLocation != null && !decodedContentLocation.endsWith("/") && decodedContentLocation.indexOf('?') < 0) {
				int index = decodedContentLocation.lastIndexOf('/') + 1;
				filename = index > 0 ? decodedContentLocation.substring(index) : decodedContentLocation;
			}
		}
		if (filename == null) {
			String decodedUrl = Uri.decode(url);
			if (decodedUrl != null && !decodedUrl.endsWith("/") && decodedUrl.indexOf('?') < 0) {
				int index = decodedUrl.lastIndexOf('/') + 1;
				if (index > 0)
					filename = decodedUrl.substring(index);
			}
		}
		if (filename == null)
			filename = "downloadfile";
		return buildValidFatFilename(filename);
	}

	private static String parseContentDisposition(String contentDisposition) {
		Matcher m = CONTENT_DISPOSITION_PATTERN.matcher(contentDisposition);
		return m.find() ? m.group(1) : null;
	}

	private static String buildValidFatFilename(String name) {
		if (name.isEmpty() || ".".equals(name) || "..".equals(name))
			return "(invalid)";
		StringBuilder res = new StringBuilder(name.length());
		for (int i = 0; i < name.length(); i++) {
			char c = name.charAt(i);
			res.append(c <= 0x1f || "\"*/:<>?\\|\u007f".indexOf(c) >= 0 ? '_' : c);
		}
		byte[] raw = res.toString().getBytes(StandardCharsets.UTF_8);
		if (raw.length > 255) {
			int maxBytes = 255 - 3;
			while (raw.length > maxBytes) {
				res.deleteCharAt(res.length() / 2);
				raw = res.toString().getBytes(StandardCharsets.UTF_8);
			}
			res.insert(res.length() / 2, "...");
		}
		return res.toString();
	}

	private static String chooseExtensionFromMimeType(String mimeType, boolean useDefaults) {
		String extension = null;
		if (mimeType != null) {
			extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType);
			if (extension != null)
				extension = "." + extension;
		}
		if (extension == null) {
			if (mimeType != null && mimeType.toLowerCase().startsWith("text/")) {
				if (mimeType.equalsIgnoreCase("text/html"))
					extension = ".html";
				else if (useDefaults)
					extension = ".txt";
			} else if (useDefaults) {
				extension = ".bin";
			}
		}
		return extension;
	}

	private static String chooseExtensionFromFilename(String mimeType, String filename, int lastDotIndex) {
		String extension = null;
		if (mimeType != null) {
			String typeFromExt = MimeTypeMap.getSingleton().getMimeTypeFromExtension(filename.substring(lastDotIndex + 1));
			if (typeFromExt == null || !typeFromExt.equalsIgnoreCase(mimeType))
				extension = chooseExtensionFromMimeType(mimeType, false);
		}
		if (extension == null)
			extension = filename.substring(lastDotIndex);
		return extension;
	}

	private static boolean isFilenameAvailableLocked(File parent, String name) {
		return !"recovery".equalsIgnoreCase(name) && !new File(parent, name).exists();
	}

	private static String generateAvailableFilenameLocked(File parent, String prefix, String suffix) throws IOException {
		String name = prefix + suffix;
		if (isFilenameAvailableLocked(parent, name))
			return name;
		int sequence = 1;
		for (int magnitude = 1; magnitude < 1000000000; magnitude *= 10) {
			for (int iteration = 0; iteration < 9; ++iteration) {
				name = prefix + "-" + sequence + suffix;
				if (isFilenameAvailableLocked(parent, name))
					return name;
				sequence += random.nextInt(magnitude) + 1;
			}
		}
		throw new IOException("Failed to generate an available filename");
	}

	public ParcelFileDescriptor openDownloadedFile(long id) throws FileNotFoundException {
		return context.getContentResolver().openFileDescriptor(ContentUris.withAppendedId(ALL_DOWNLOADS_CONTENT_URI, id), "r");
	}

	// Android reads these limits from Settings.Global, where no value means no limit.
	public static Long getMaxBytesOverMobile(Context context) {
		return null;
	}

	public static Long getRecommendedMaxBytesOverMobile(Context context) {
		return null;
	}

	@Deprecated
	public long addCompletedDownload(String title, String description, boolean isMediaScannerScannable, String mimeType, String path, long length, boolean showNotification) {
		return addCompletedDownload(title, description, isMediaScannerScannable, mimeType, path, length, showNotification, false, null, null);
	}

	@Deprecated
	public long addCompletedDownload(String title, String description, boolean isMediaScannerScannable, String mimeType, String path, long length, boolean showNotification, Uri uri, Uri referer) {
		return addCompletedDownload(title, description, isMediaScannerScannable, mimeType, path, length, showNotification, false, uri, referer);
	}

	public long addCompletedDownload(String title, String description, boolean isMediaScannerScannable, String mimeType, String path, long length, boolean showNotification, boolean allowWrite) {
		return addCompletedDownload(title, description, isMediaScannerScannable, mimeType, path, length, showNotification, allowWrite, null, null);
	}

	public long addCompletedDownload(String title, String description, boolean isMediaScannerScannable, String mimeType, String path, long length, boolean showNotification, boolean allowWrite, Uri uri, Uri referer) {
		requireText("title", title);
		requireText("description", description);
		requireText("path", path);
		requireText("mimeType", mimeType);
		if (length < 0)
			throw new IllegalArgumentException(" invalid value for param: totalBytes");
		Download d = new Download();
		d.file = checkFileUriDestination(context, Uri.fromFile(new File(path)));
		if (!d.file.exists())
			throw new IllegalArgumentException("File doesn't exist: " + path);
		d.request = uri != null ? new Request(uri) : new Request(NON_DOWNLOADMANAGER_DOWNLOAD);
		d.request.mNotificationVisibility = showNotification ? Request.VISIBILITY_VISIBLE_NOTIFY_ONLY_COMPLETION : Request.VISIBILITY_HIDDEN;
		d.title = title;
		d.description = description;
		d.mediaType = mimeType;
		d.packageName = context.getPackageName();
		d.destination = DESTINATION_NON_DOWNLOADMANAGER_DOWNLOAD;
		d.status = P_STATUS_SUCCESS;
		d.totalBytes = length;
		d.currentBytes = length;
		d.lastModified = System.currentTimeMillis();
		d.allowWrite = allowWrite;
		synchronized (downloads) {
			d.id = nextId++;
			downloads.add(d);
		}
		if (isMediaScannerScannable)
			d.mediaStoreUri = android.provider.MediaStore.scanFile(context.getContentResolver(), d.file);
		return d.id;
	}

	private static void requireText(String name, String value) {
		if (TextUtils.isEmpty(value))
			throw new IllegalArgumentException(name + " can't be null");
	}

	public int remove(long... ids) {
		if (ids == null || ids.length == 0) {
			throw new IllegalArgumentException("input param 'ids' can't be null");
		}
		int count = 0;
		synchronized (downloads) {
			for (long id : ids) {
				for (int i = 0; i < downloads.size(); i++) {
					Download d = downloads.get(i);
					if (d.id != id)
						continue;
					downloads.remove(i);
					d.deleted = true;
					if (d.status != P_STATUS_RUNNING && d.file != null) {
						d.file.delete();
						if (d.mediaStoreUri != null)
							scan(context, d.file);
					}
					if (d.status != P_STATUS_SUCCESS && !isStatusError(d.status))
						sendComplete(context, d);
					count++;
					break;
				}
			}
			downloads.notifyAll();
		}
		return count;
	}

	public Cursor query(Query query) {
		MatrixCursor cursor = new MatrixCursor(UNDERLYING_COLUMNS);
		synchronized (downloads) {
			for (int i = downloads.size() - 1; i >= 0; i--) {
				Download d = downloads.get(i);
				if (!query.matches(d))
					continue;
				String path = d.file != null ? d.file.getAbsolutePath() : null;
				cursor.addRow(new Object[] {
				    d.id,
				    path,
				    null,
				    d.destination,
				    d.title,
				    d.description,
				    d.request.mUri.toString(),
				    translateStatus(d.status),
				    d.hint,
				    d.mediaType,
				    d.totalBytes,
				    d.lastModified,
				    d.currentBytes,
				    d.allowWrite ? 1 : 0,
				    d.destination != DESTINATION_CACHE_PARTITION_PURGEABLE ? (d.file != null ? Uri.fromFile(d.file).toString() : null)
				        : ContentUris.withAppendedId(ALL_DOWNLOADS_CONTENT_URI, d.id).toString(),
				    getReason(d.status)});
			}
		}
		return new CursorTranslator(cursor, mAccessFilename);
	}

	public Uri getUriForDownloadedFile(long id) {
		synchronized (downloads) {
			for (Download d : downloads) {
				if (d.id == id && d.status == P_STATUS_SUCCESS)
					return ContentUris.withAppendedId(ALL_DOWNLOADS_CONTENT_URI, id);
			}
		}
		return null;
	}

	private static final String[] PROVIDER_COLUMNS = {
	    "last_modified_timestamp", "is_visible_in_downloads_ui", "bytes_so_far", "description", "current_bytes",
	    "cookiedata", "no_integrity", "notificationclass", "notificationpackage", "destination", "mimetype",
	    "notificationextras", "entity", "local_uri", "otheruid", "method", "allowed_network_types", "reason",
	    "status", "total_size", "_display_name", "total_bytes", "bypass_recommended_size_limit", "is_public_api",
	    "lastmod", "_id", "uid", "uri", "etag", "hint", "local_filename", "_data", "_size", "flags", "title",
	    "allow_metered", "useragent", "allow_roaming", "control", "referer", "mediastore_uri", "allow_write",
	    "errorMsg", "mediaprovider_uri", "deleted", "numfailed", "scanned", "media_type", "visibility"};

	private static Download findLocked(long id) {
		for (Download d : downloads) {
			if (d.id == id)
				return d;
		}
		return null;
	}

	private static Object providerValue(Download d, String column) {
		String path = d.file != null ? d.file.getAbsolutePath() : null;
		switch (column) {
			case "last_modified_timestamp":
			case "lastmod":
				return d.lastModified;
			case "method":
				return (int)d.retryAfter;
			case "errorMsg":
				return d.errorMsg;
			case "is_visible_in_downloads_ui":
			case "bypass_recommended_size_limit":
			case "flags":
			case "deleted":
				return 0;
			case "allow_write":
				return d.allowWrite ? 1 : 0;
			case "numfailed":
				return d.numFailed;
			case "bytes_so_far":
			case "current_bytes":
				return d.currentBytes;
			case "description":
				return d.description;
			case "notificationpackage":
				return d.packageName;
			case "destination":
				return d.destination;
			case "mimetype":
			case "media_type":
				return d.mediaType;
			case "local_uri":
			case "reason":
				return "placeholder";
			case "allowed_network_types":
				return -1;
			case "status":
				return d.status;
			case "total_size":
			case "total_bytes":
			case "_size":
				return d.totalBytes;
			case "_display_name":
			case "title":
				return d.title;
			case "is_public_api":
			case "allow_metered":
			case "allow_roaming":
				return 1;
			case "_id":
				return d.id;
			case "uid":
				return Process.myUid();
			case "uri":
				return d.request.mUri.toString();
			case "hint":
				return d.hint;
			case "local_filename":
			case "_data":
				return path;
			case "mediastore_uri":
			case "mediaprovider_uri":
				return d.mediaStoreUri != null ? d.mediaStoreUri.toString() : null;
			case "scanned":
				return d.mediaStoreUri != null ? 1 : 2;
			case "visibility":
				return d.request.mNotificationVisibility;
			default:
				return null;
		}
	}

	public static Cursor atl_query_download(long id, String[] projection) {
		if (projection == null)
			projection = PROVIDER_COLUMNS.clone();
		List<String> allowed = java.util.Arrays.asList(PROVIDER_COLUMNS);
		for (String column : projection) {
			if (!allowed.contains(column))
				throw new IllegalArgumentException("column " + column + " is not allowed in queries");
		}
		MatrixCursor cursor = new MatrixCursor(projection);
		synchronized (downloads) {
			Download d = findLocked(id);
			if (d != null) {
				Object[] row = new Object[projection.length];
				for (int i = 0; i < projection.length; i++)
					row[i] = providerValue(d, projection[i]);
				cursor.addRow(row);
			}
		}
		return cursor;
	}

	public static String atl_get_type(long id) {
		synchronized (downloads) {
			Download d = findLocked(id);
			if (d == null)
				return null;
			return d.mediaType == null || d.mediaType.isEmpty() ? "vnd.android.cursor.item/download" : d.mediaType;
		}
	}

	public static File atl_get_file(long id) {
		synchronized (downloads) {
			Download d = findLocked(id);
			return d != null ? d.file : null;
		}
	}

	private static class CursorTranslator extends CursorWrapper {
		private final boolean mAccessFilename;

		public CursorTranslator(Cursor cursor, boolean accessFilename) {
			super(cursor);
			mAccessFilename = accessFilename;
		}

		@Override
		public String getString(int columnIndex) {
			if (COLUMN_LOCAL_FILENAME.equals(getColumnName(columnIndex)) && !mAccessFilename) {
				throw new SecurityException("COLUMN_LOCAL_FILENAME is deprecated;"
				                            + " use ContentResolver.openFileDescriptor() instead");
			}
			return super.getString(columnIndex);
		}
	}

	public String getMimeTypeForDownloadedFile(long id) {
		synchronized (downloads) {
			for (Download d : downloads) {
				if (d.id == id)
					return d.mediaType;
			}
		}
		return null;
	}
}
