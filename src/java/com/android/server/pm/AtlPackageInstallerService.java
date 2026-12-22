package com.android.server.pm;

import android.Manifest;
import android.atl.AtlLoadedApp;
import android.atl.AtlTizenApps;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.SharedPreferences;
import android.content.pm.Checksum;
import android.content.pm.DataLoaderParamsParcel;
import android.content.pm.IPackageInstaller;
import android.content.pm.IPackageInstallerCallback;
import android.content.pm.IPackageInstallerSession;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageInstaller.SessionInfo;
import android.content.pm.PackageInstaller.SessionParams;
import android.content.pm.PackageManager;
import android.content.pm.PackageParser;
import android.content.pm.ParceledListSlice;
import android.content.pm.VersionedPackage;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.FileUtils;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.ParcelableException;
import android.os.RemoteException;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.Slog;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * PackageInstallerService of Android for the one app of the process. The sessions hold their files in the data folder of the
 * app. The host gives the APK to the installer of the TV, which asks the user and applies the install rules of Android.
 */
public final class AtlPackageInstallerService extends IPackageInstaller.Default {
	private static final String TAG = "PackageInstaller";
	private static final int ICON_SIZE = 512;
	private static final float CLIENT_SHARE = 0.8f;

	/** Gets the end of a job on the main thread. */
	public interface Result {
		void onResult(String packageName, int legacyStatus, String message);
	}

	private static AtlPackageInstallerService instance;

	private final Context context = AtlLoadedApp.getPrimaryApplication().getApplication();
	private final Handler main = new Handler(Looper.getMainLooper());
	private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
		Thread thread = new Thread(runnable, TAG);
		thread.setDaemon(true);
		return thread;
	});
	private final File root = context.getDir("package_sessions", Context.MODE_PRIVATE);
	private final SharedPreferences installed = context.getSharedPreferences("atl_installed_packages", Context.MODE_PRIVATE);
	private final List<IPackageInstallerCallback> callbacks = new CopyOnWriteArrayList<>();
	private final Map<Integer, Session> sessions = new TreeMap<>();
	private final Random random = new Random();
	private volatile Session active;

	private AtlPackageInstallerService() {
		// The process that wrote these sessions ended before their commit.
		File[] old = root.listFiles();
		if (old != null) {
			for (File dir : old)
				delete(dir);
		}
	}

	public static synchronized AtlPackageInstallerService getInstance() {
		if (instance == null)
			instance = new AtlPackageInstallerService();
		return instance;
	}

	private static void delete(File file) {
		File[] files = file.listFiles();
		if (files != null) {
			for (File child : files)
				delete(child);
		}
		file.delete();
	}

	/** Android asks only an app that targets {@code sdk} or later for the permission. */
	private static boolean hasPermission(int sdk, String... names) {
		PackageParser.Package pkg = AtlLoadedApp.getPrimaryApplication().pkg;
		if (pkg.applicationInfo.targetSdkVersion < sdk)
			return true;
		List<String> requested = pkg.requestedPermissions;
		for (String name : names) {
			if (requested.contains(name))
				return true;
		}
		return false;
	}

	public static boolean canInstall() {
		return hasPermission(Build.VERSION_CODES.O, Manifest.permission.REQUEST_INSTALL_PACKAGES, Manifest.permission.INSTALL_PACKAGES);
	}

	public static boolean canDelete() {
		return hasPermission(Build.VERSION_CODES.P, Manifest.permission.REQUEST_DELETE_PACKAGES, Manifest.permission.DELETE_PACKAGES);
	}

	/** This app installed the package. */
	public boolean isInstallerOf(String packageName) {
		return installed.getBoolean(packageName, false);
	}

	private Session session(int id) {
		synchronized (sessions) {
			return sessions.get(id);
		}
	}

	private Session requireSession(int id) {
		Session session = session(id);
		if (session == null)
			throw new SecurityException("Caller has no access to session " + id);
		return session;
	}

	@Override
	public int createSession(SessionParams params, String installerPackageName, String installerAttributionTag, int userId) {
		if (params.isMultiPackage || params.isStaged)
			throw new SecurityException("The TV installs one package in each session");
		if (params.mode != SessionParams.MODE_FULL_INSTALL && params.mode != SessionParams.MODE_INHERIT_EXISTING)
			throw new IllegalArgumentException("Invalid install mode: " + params.mode);
		Session session;
		synchronized (sessions) {
			int id;
			do {
				id = random.nextInt(Integer.MAX_VALUE - 1) + 1;
			} while (sessions.containsKey(id));
			session = new Session(id, params, installerPackageName, installerAttributionTag);
			sessions.put(id, session);
		}
		if (!session.dir.mkdirs())
			throw new ParcelableException(new IOException("Failed to prepare session dir: " + session.dir));
		notifyCallbacks(callback -> callback.onSessionCreated(session.id));
		return session.id;
	}

	@Override
	public void updateSessionAppIcon(int sessionId, Bitmap appIcon) {
		requireSession(sessionId).params.appIcon = appIcon;
		notifyCallbacks(callback -> callback.onSessionBadgingChanged(sessionId));
	}

	@Override
	public void updateSessionAppLabel(int sessionId, String appLabel) {
		requireSession(sessionId).params.appLabel = appLabel;
		notifyCallbacks(callback -> callback.onSessionBadgingChanged(sessionId));
	}

	@Override
	public void abandonSession(int sessionId) {
		requireSession(sessionId).abandon();
	}

	@Override
	public IPackageInstallerSession openSession(int sessionId) {
		Session session = requireSession(sessionId);
		session.open();
		return session;
	}

	@Override
	public SessionInfo getSessionInfo(int sessionId) {
		Session session = session(sessionId);
		return session == null ? null : session.info();
	}

	@Override
	public ParceledListSlice getAllSessions(int userId) {
		List<SessionInfo> result = new ArrayList<>();
		synchronized (sessions) {
			for (Session session : sessions.values())
				result.add(session.info());
		}
		return new ParceledListSlice<>(result);
	}

	@Override
	public ParceledListSlice getMySessions(String installerPackageName, int userId) {
		return getAllSessions(userId);
	}

	@Override
	public ParceledListSlice getStagedSessions() {
		return new ParceledListSlice<>(Collections.<SessionInfo>emptyList());
	}

	@Override
	public void registerCallback(IPackageInstallerCallback callback, int userId) {
		callbacks.add(callback);
	}

	@Override
	public void unregisterCallback(IPackageInstallerCallback callback) {
		callbacks.remove(callback);
	}

	private interface Event {
		void send(IPackageInstallerCallback callback) throws RemoteException;
	}

	private void notifyCallbacks(Event event) {
		for (IPackageInstallerCallback callback : callbacks) {
			try {
				event.send(callback);
			} catch (RemoteException e) {
				throw e.rethrowFromSystemServer();
			}
		}
	}

	private void sendStatus(IntentSender receiver, String packageName, int sessionId, int status, int legacyStatus, String message) {
		Intent intent = new Intent();
		intent.putExtra(PackageInstaller.EXTRA_PACKAGE_NAME, packageName);
		if (sessionId != SessionInfo.INVALID_ID)
			intent.putExtra(PackageInstaller.EXTRA_SESSION_ID, sessionId);
		intent.putExtra(PackageInstaller.EXTRA_STATUS, status);
		intent.putExtra(PackageInstaller.EXTRA_STATUS_MESSAGE, message);
		intent.putExtra(PackageInstaller.EXTRA_LEGACY_STATUS, legacyStatus);
		try {
			receiver.sendIntent(context, 0, intent, null, null);
		} catch (IntentSender.SendIntentException e) {
			Slog.w(TAG, "the receiver of the status is gone", e);
		}
	}

	/** Removes a package after the user confirms it. */
	public void uninstall(String packageName, Result result) {
		if (!canDelete()) {
			main.post(() -> result.onResult(packageName, PackageManager.DELETE_FAILED_ABORTED, "The app does not have the permission " + Manifest.permission.REQUEST_DELETE_PACKAGES));
			return;
		}
		executor.execute(() -> {
			String id = AtlTizenApps.tizenId(packageName);
			String[] failure = id == null ? new String[] {"not-installed", packageName + " is not installed"} : run("remove", id, "", "");
			if (failure == null)
				AtlTizenApps.refreshLater();
			main.post(() -> {
				if (failure == null)
					installed.edit().remove(packageName).apply();
				int status = failure == null ? PackageManager.DELETE_SUCCEEDED : deleteStatus(failure[0]);
				result.onResult(packageName, status, PackageManager.deleteStatusToString(status, failure == null ? null : failure[1]));
			});
		});
	}

	@Override
	public void uninstall(VersionedPackage versionedPackage, String callerPackageName, int flags, IntentSender statusReceiver, int userId) {
		if (AtlTizenApps.tizenId(versionedPackage.getPackageName()) == null)
			throw new IllegalArgumentException("Unknown package: " + versionedPackage.getPackageName());
		uninstall(versionedPackage.getPackageName(), (name, status, message) -> sendStatus(statusReceiver, name, SessionInfo.INVALID_ID, PackageManager.deleteStatusToPublicStatus(status), status, message));
	}

	@Override
	public void uninstallExistingPackage(VersionedPackage versionedPackage, String callerPackageName, IntentSender statusReceiver, int userId) {
		uninstall(versionedPackage, callerPackageName, 0, statusReceiver, userId);
	}

	@Override
	public void installExistingPackage(String packageName, int installFlags, int installReason, IntentSender statusReceiver, int userId, List<String> whiteListedPermissions) {
		int status = AtlTizenApps.tizenId(packageName) != null ? PackageManager.INSTALL_SUCCEEDED : PackageManager.INSTALL_FAILED_INVALID_URI;
		sendStatus(statusReceiver, packageName, SessionInfo.INVALID_ID, PackageManager.installStatusToPublicStatus(status), status, PackageManager.installStatusToString(status));
	}

	/** Runs a job of the host and gives null for a success, or the code and the reason of the failure. */
	private static String[] run(String op, String target, String sha256, String icon) {
		String result = native_run(op, target, sha256, icon);
		if (result.isEmpty())
			return null;
		Slog.w(TAG, op + " " + target + ": " + result.replace('\t', ' '));
		String[] fields = result.split("\t", 2);
		return fields.length == 2 ? fields : new String[] {fields[0], fields[0]};
	}

	private static int installStatus(String code) {
		switch (code) {
			case "cancelled":
				return PackageManager.INSTALL_FAILED_ABORTED;
			case "other-signer":
				return PackageManager.INSTALL_FAILED_UPDATE_INCOMPATIBLE;
			case "downgrade":
				return PackageManager.INSTALL_FAILED_VERSION_DOWNGRADE;
			case "incompatible":
				return PackageManager.INSTALL_FAILED_NO_MATCHING_ABIS;
			case "signature":
				return PackageManager.INSTALL_PARSE_FAILED_NO_CERTIFICATES;
			case "damaged":
				return PackageManager.INSTALL_PARSE_FAILED_NOT_APK;
			case "managed":
				return PackageManager.INSTALL_FAILED_ALREADY_EXISTS;
			case "unsupported":
			case "changed":
			case "icon":
				return PackageManager.INSTALL_FAILED_INVALID_APK;
			case "too-large":
			case "no-space":
				return PackageManager.INSTALL_FAILED_INSUFFICIENT_STORAGE;
			case "denied":
				return PackageManager.INSTALL_FAILED_VERIFICATION_FAILURE;
			default:
				return PackageManager.INSTALL_FAILED_INTERNAL_ERROR;
		}
	}

	private static int deleteStatus(String code) {
		switch (code) {
			case "cancelled":
				return PackageManager.DELETE_FAILED_ABORTED;
			case "denied":
			case "home":
				return PackageManager.DELETE_FAILED_OWNER_BLOCKED;
			default:
				return PackageManager.DELETE_FAILED_INTERNAL_ERROR;
		}
	}

	private static final class Failure extends Exception {
		final int status;

		Failure(int status, String message) {
			super(message);
			this.status = status;
		}
	}

	// Called on the thread of the job.
	private static void onProgress(String phase, int percent) {
		Session session = getInstance().active;
		if (session != null)
			session.onPhase(phase, percent);
	}

	private static native String native_run(String op, String target, String sha256, String icon);
	private static native void native_cancel();

	private final class Session extends IPackageInstallerSession.Default {
		final int id;
		final SessionParams params;
		final File dir;
		private final String installerPackageName;
		private final String installerAttributionTag;
		private final long created = System.currentTimeMillis();
		private long updated = created;
		private float clientProgress;
		private float installProgress;
		private float reportedProgress;
		private int openCount;
		private boolean sealed;
		private boolean destroyed;
		private String packageName;

		Session(int id, SessionParams params, String installerPackageName, String installerAttributionTag) {
			this.id = id;
			this.params = params;
			this.installerPackageName = installerPackageName;
			this.installerAttributionTag = installerAttributionTag;
			packageName = params.appPackageName;
			dir = new File(root, String.valueOf(id));
		}

		synchronized SessionInfo info() {
			SessionInfo info = new SessionInfo();
			info.sessionId = id;
			info.installerPackageName = installerPackageName;
			info.installerAttributionTag = installerAttributionTag;
			info.progress = progress();
			info.sealed = sealed;
			info.isCommitted = sealed;
			info.active = openCount > 0;
			info.mode = params.mode;
			info.installReason = params.installReason;
			info.installScenario = params.installScenario;
			info.sizeBytes = params.sizeBytes;
			info.appPackageName = packageName;
			info.appIcon = params.appIcon;
			info.appLabel = params.appLabel;
			info.installLocation = params.installLocation;
			info.originatingUri = params.originatingUri;
			info.originatingUid = params.originatingUid;
			info.referrerUri = params.referrerUri;
			info.installFlags = params.installFlags;
			info.createdMillis = created;
			info.updatedMillis = updated;
			info.requireUserAction = params.requireUserAction;
			return info;
		}

		private float progress() {
			return Math.min(clientProgress * CLIENT_SHARE + installProgress * (1 - CLIENT_SHARE), 1);
		}

		void open() {
			boolean first;
			synchronized (this) {
				first = openCount++ == 0;
			}
			if (first)
				notifyCallbacks(callback -> callback.onSessionActiveChanged(id, true));
		}

		@Override
		public void close() {
			boolean last;
			synchronized (this) {
				last = openCount > 0 && --openCount == 0;
			}
			if (last)
				notifyCallbacks(callback -> callback.onSessionActiveChanged(id, false));
		}

		private void requireOpen(String operation) {
			if (destroyed || sealed)
				throw new SecurityException(operation + " not allowed after commit");
		}

		private File file(String name) {
			if (name.isEmpty() || name.startsWith(".") || name.contains("/") || name.indexOf('\0') >= 0 || name.indexOf('\n') >= 0)
				throw new IllegalArgumentException("Invalid name: " + name);
			return new File(dir, name);
		}

		private void reportProgress() {
			float progress;
			synchronized (this) {
				progress = progress();
				if (Math.abs(progress - reportedProgress) < 0.01f)
					return;
				reportedProgress = progress;
			}
			notifyCallbacks(callback -> callback.onSessionProgressChanged(id, progress));
		}

		void onPhase(String phase, int percent) {
			synchronized (this) {
				switch (phase) {
					case "building":
						installProgress = 0.1f + percent * 0.004f;
						break;
					case "installing":
						installProgress = 0.5f + percent * 0.005f;
						break;
					default:
				}
			}
			reportProgress();
		}

		@Override
		public void setClientProgress(float progress) {
			synchronized (this) {
				clientProgress = Math.max(0, Math.min(progress, 1));
			}
			reportProgress();
		}

		@Override
		public void addClientProgress(float progress) {
			float sum;
			synchronized (this) {
				sum = clientProgress + progress;
			}
			setClientProgress(sum);
		}

		@Override
		public synchronized String[] getNames() {
			if (destroyed)
				throw new SecurityException("getNames not allowed after abandon");
			String[] names = dir.list();
			return names == null ? new String[0] : names;
		}

		@Override
		public synchronized ParcelFileDescriptor openWrite(String name, long offsetBytes, long lengthBytes) {
			requireOpen("openWrite");
			File file = file(name);
			if (lengthBytes > dir.getUsableSpace())
				throw new ParcelableException(new IOException("Failed to allocate " + lengthBytes + " because only " + dir.getUsableSpace() + " allocatable"));
			try {
				ParcelFileDescriptor fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_WRITE_ONLY);
				if (offsetBytes > 0)
					Os.lseek(fd.getFileDescriptor(), offsetBytes, OsConstants.SEEK_SET);
				updated = System.currentTimeMillis();
				return fd;
			} catch (IOException e) {
				throw new ParcelableException(e);
			} catch (ErrnoException e) {
				throw new ParcelableException(new IOException(e));
			}
		}

		@Override
		public synchronized ParcelFileDescriptor openRead(String name) {
			requireOpen("openRead");
			try {
				return ParcelFileDescriptor.open(file(name), ParcelFileDescriptor.MODE_READ_ONLY);
			} catch (IOException e) {
				throw new ParcelableException(e);
			}
		}

		@Override
		public void write(String name, long offsetBytes, long lengthBytes, ParcelFileDescriptor source) {
			try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(source);
			     OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(openWrite(name, offsetBytes, lengthBytes))) {
				FileUtils.copy(in, out);
			} catch (IOException e) {
				throw new ParcelableException(e);
			}
		}

		@Override
		public void stageViaHardLink(String target) {
			throw new SecurityException("only the rollback manager links files");
		}

		@Override
		public synchronized void setChecksums(String name, Checksum[] checksums, byte[] signature) {
			requireOpen("setChecksums");
		}

		@Override
		public void removeSplit(String splitName) {
			throw new IllegalStateException("Must inherit an existing package to remove a split");
		}

		@Override
		public void transfer(String packageName) {
			throw new ParcelableException(new PackageManager.NameNotFoundException(packageName));
		}

		@Override
		public DataLoaderParamsParcel getDataLoaderParams() {
			return null;
		}

		@Override
		public void addFile(int location, String name, long lengthBytes, byte[] metadata, byte[] signature) {
			throw new IllegalStateException("Cannot add files to non-data loader installation session.");
		}

		@Override
		public void removeFile(int location, String name) {
			throw new IllegalStateException("Cannot remove files from non-data loader installation session.");
		}

		@Override
		public boolean isMultiPackage() {
			return false;
		}

		@Override
		public int[] getChildSessionIds() {
			return new int[0];
		}

		@Override
		public void addChildSessionId(int sessionId) {
			throw new IllegalStateException("Single-session " + id + " can't have child.");
		}

		@Override
		public void removeChildSessionId(int sessionId) {}

		@Override
		public int getParentSessionId() {
			return SessionInfo.INVALID_ID;
		}

		@Override
		public boolean isStaged() {
			return false;
		}

		@Override
		public void abandon() {
			synchronized (this) {
				if (destroyed)
					return;
				if (sealed) {
					// The job ends with the status of a cancelled installation.
					if (active == this)
						native_cancel();
					destroyed = true;
					return;
				}
				destroyed = true;
			}
			finish(false);
		}

		private void finish(boolean success) {
			synchronized (sessions) {
				sessions.remove(id);
			}
			delete(dir);
			notifyCallbacks(callback -> callback.onSessionFinished(id, success));
		}

		@Override
		public void commit(IntentSender statusReceiver, boolean forTransferred) {
			commit((name, status, message) -> sendStatus(statusReceiver, name, id, PackageManager.installStatusToPublicStatus(status), status, message));
		}

		void commit(Result result) {
			synchronized (this) {
				requireOpen("commit");
				sealed = true;
				updated = System.currentTimeMillis();
			}
			setClientProgress(1);
			executor.execute(() -> {
				int status = PackageManager.INSTALL_SUCCEEDED;
				String reason = null;
				try {
					active = this;
					install();
				} catch (Failure e) {
					status = e.status;
					reason = e.getMessage();
				} finally {
					active = null;
				}
				int end = status;
				String message = PackageManager.installStatusToString(status, reason);
				if (end == PackageManager.INSTALL_SUCCEEDED) {
					installed.edit().putBoolean(packageName, true).apply();
					AtlTizenApps.refreshLater();
				}
				main.post(() -> {
					finish(end == PackageManager.INSTALL_SUCCEEDED);
					result.onResult(packageName, end, message);
				});
			});
		}

		private void install() throws Failure {
			synchronized (this) {
				if (destroyed)
					throw new Failure(PackageManager.INSTALL_FAILED_ABORTED, "Session was abandoned");
			}
			if (!canInstall())
				throw new Failure(PackageManager.INSTALL_FAILED_ABORTED, "The app does not have the permission " + Manifest.permission.REQUEST_INSTALL_PACKAGES);
			// The installed parts of an app have no signature that the installer of the TV can check again.
			if (params.mode == SessionParams.MODE_INHERIT_EXISTING)
				throw new Failure(PackageManager.INSTALL_FAILED_MISSING_SPLIT, "The TV installs an app only with all its parts");
			File[] files = dir.listFiles((parent, name) -> !name.endsWith(".dm") && !name.endsWith(".idsig"));
			if (files == null || files.length == 0)
				throw new Failure(PackageManager.INSTALL_FAILED_INVALID_APK, "No packages staged");
			String[] paths = sortParts(files);

			AtlLoadedApp app;
			try {
				app = AtlLoadedApp.loadForeign(paths[0], Arrays.copyOfRange(paths, 1, paths.length));
			} catch (IOException | RuntimeException e) {
				throw new Failure(PackageManager.INSTALL_PARSE_FAILED_NOT_APK, "Failed to parse " + new File(paths[0]).getName() + ": " + e.getMessage());
			}
			PackageParser.Package pkg = app.pkg;
			synchronized (this) {
				packageName = pkg.packageName;
			}
			if (params.appPackageName != null && !params.appPackageName.equals(pkg.packageName))
				throw new Failure(PackageManager.INSTALL_FAILED_PACKAGE_CHANGED, "Package " + pkg.packageName + " does not match " + params.appPackageName);
			if (AtlTizenApps.isFixed(pkg.packageName))
				throw new Failure(PackageManager.INSTALL_FAILED_ALREADY_EXISTS, "The configuration of the TV installed " + pkg.packageName);
			StringJoiner hashes = new StringJoiner("\n");
			for (String path : paths)
				hashes.add(sha256(new File(path)));
			String[] failure = run("install", String.join("\n", paths), hashes.toString(), icon(app));
			if (failure != null)
				throw new Failure(installStatus(failure[0]), failure[1]);
		}

		/** Checks that the files are one app and gives their paths. The base APK is the first one, and the splits have the order of their names. */
		private String[] sortParts(File[] files) throws Failure {
			// The base APK has an empty name here.
			TreeMap<String, String> paths = new TreeMap<>();
			AtlLoadedApp.ApkHeader first = null;
			boolean splitRequired = false;
			for (File file : files) {
				AtlLoadedApp.ApkHeader header;
				try {
					header = new AtlLoadedApp.ApkHeader(file.getPath());
				} catch (IOException | RuntimeException e) {
					throw new Failure(PackageManager.INSTALL_PARSE_FAILED_NOT_APK, "Failed to parse " + file.getName() + ": " + e.getMessage());
				}
				if (first == null)
					first = header;
				if (!Objects.equals(first.packageName, header.packageName) || first.versionCode != header.versionCode)
					throw new Failure(PackageManager.INSTALL_FAILED_INVALID_APK, file.getName() + " has the package " + header.packageName + " and the version " + header.versionCode + ", inconsistent with " + first.packageName + " and " + first.versionCode);
				if (paths.put(header.splitName == null ? "" : header.splitName, file.getPath()) != null)
					throw new Failure(PackageManager.INSTALL_FAILED_INVALID_APK, "Split " + header.splitName + " was defined multiple times");
				splitRequired |= header.splitRequired;
			}
			if (!paths.containsKey(""))
				throw new Failure(PackageManager.INSTALL_FAILED_INVALID_APK, "Full install must include a base package");
			if (splitRequired && paths.size() == 1)
				throw new Failure(PackageManager.INSTALL_FAILED_MISSING_SPLIT, "Missing split for " + first.packageName);
			return paths.values().toArray(new String[0]);
		}

		private String sha256(File file) throws Failure {
			try (InputStream in = new FileInputStream(file)) {
				MessageDigest digest = MessageDigest.getInstance("SHA-256");
				byte[] buffer = new byte[1 << 16];
				for (int count = in.read(buffer); count >= 0; count = in.read(buffer))
					digest.update(buffer, 0, count);
				StringBuilder text = new StringBuilder();
				for (byte b : digest.digest())
					text.append(String.format("%02x", b));
				return text.toString();
			} catch (IOException | NoSuchAlgorithmException e) {
				throw new Failure(PackageManager.INSTALL_FAILED_INTERNAL_ERROR, e.getMessage());
			}
		}

		/** The installer of the TV cannot draw an icon that is XML, so this app draws it. */
		private String icon(AtlLoadedApp app) {
			File file = new File(dir, ".icon.png");
			Bitmap bitmap = Bitmap.createBitmap(ICON_SIZE, ICON_SIZE, Bitmap.Config.ARGB_8888);
			try (OutputStream out = new FileOutputStream(file)) {
				Drawable icon = app.loadIcon();
				if (icon == null)
					return "";
				icon.setBounds(0, 0, ICON_SIZE, ICON_SIZE);
				icon.draw(new Canvas(bitmap));
				bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
				return file.getPath();
			} catch (IOException | RuntimeException e) {
				Slog.w(TAG, "no icon of " + app.pkg.packageName, e);
				return "";
			} finally {
				bitmap.recycle();
			}
		}
	}

	/** Installs the APK of a stream after the user confirms it. */
	public int install(InputStream apk, Result result) throws IOException {
		int id = createSession(new SessionParams(SessionParams.MODE_FULL_INSTALL), context.getPackageName(), null, context.getUserId());
		Session session = requireSession(id);
		try (OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(session.openWrite("base.apk", 0, -1))) {
			FileUtils.copy(apk, out);
		} catch (IOException e) {
			session.abandon();
			throw e;
		}
		session.commit(result);
		return id;
	}
}
