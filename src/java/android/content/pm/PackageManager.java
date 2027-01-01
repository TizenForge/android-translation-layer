/*
 * Copyright (C) 2006 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package android.content.pm;

import android.content.res.Configuration;
import android.atl.AtlSystemActivities;
import android.app.ContextImpl;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Retention;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SdkConstant;
import android.annotation.SdkConstant.SdkConstantType;
import android.atl.AtlExternalStorageProvider;
import android.atl.AtlLoadedApp;
import android.atl.AtlLoadedAppManager;
import android.atl.AtlTizenApps;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.IntentSender;
import android.content.pm.PackageParser.Service;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.media.tv.TvContract;
import android.net.Uri;
import android.os.Environment;
import android.os.RemoteException;
import android.os.UserHandle;
import android.provider.DocumentsContract;
import android.util.AndroidException;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.Slog;
import com.android.providers.tv.TvProvider;
import com.android.server.pm.AtlPackageInstallerService;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.*;

class IPackageInstallObserver {}
class VerificationParams {}
class ContainerEncryptionParams {}
class IPackageDataObserver {}
class IPackageStatsObserver {}
class VerifierDeviceIdentity {}
class IPackageMoveObserver {}

/**
 * Class for retrieving various kinds of information related to the application
 * packages that are currently installed on the device.
 *
 * You can find this class through {@link Context#getPackageManager}.
 */
public class PackageManager {

	private final static String TAG = "PackageManager";

	/**
	 * This exception is thrown when a given package, application, or component
	 * name cannot be found.
	 */
	public static class NameNotFoundException extends AndroidException {
		public NameNotFoundException() {
		}

		public NameNotFoundException(String name) {
			super(name);
		}
	}

	/**
	 * {@link PackageInfo} flag: return information about
	 * activities in the package in {@link PackageInfo#activities}.
	 */
	public static final int GET_ACTIVITIES = 0x00000001;

	/**
	 * {@link PackageInfo} flag: return information about
	 * intent receivers in the package in
	 * {@link PackageInfo#receivers}.
	 */
	public static final int GET_RECEIVERS = 0x00000002;

	/**
	 * {@link PackageInfo} flag: return information about
	 * services in the package in {@link PackageInfo#services}.
	 */
	public static final int GET_SERVICES = 0x00000004;

	/**
	 * {@link PackageInfo} flag: return information about
	 * content providers in the package in
	 * {@link PackageInfo#providers}.
	 */
	public static final int GET_PROVIDERS = 0x00000008;

	/**
	 * {@link PackageInfo} flag: return information about
	 * instrumentation in the package in
	 * {@link PackageInfo#instrumentation}.
	 */
	public static final int GET_INSTRUMENTATION = 0x00000010;

	/**
	 * {@link PackageInfo} flag: return information about the
	 * intent filters supported by the activity.
	 */
	public static final int GET_INTENT_FILTERS = 0x00000020;

	/**
	 * {@link PackageInfo} flag: return information about the
	 * signatures included in the package.
	 */
	public static final int GET_SIGNATURES = 0x00000040;

	/**
	 * {@link ResolveInfo} flag: return the IntentFilter that
	 * was matched for a particular ResolveInfo in
	 * {@link ResolveInfo#filter}.
	 */
	public static final int GET_RESOLVED_FILTER = 0x00000040;

	/**
	 * {@link ComponentInfo} flag: return the {@link ComponentInfo#metaData}
	 * data {@link android.os.Bundle}s that are associated with a component.
	 * This applies for any API returning a ComponentInfo subclass.
	 */
	public static final int GET_META_DATA = 0x00000080;

	/**
	 * {@link PackageInfo} flag: return the
	 * {@link PackageInfo#gids group ids} that are associated with an
	 * application.
	 * This applies for any API returning a PackageInfo class, either
	 * directly or nested inside of another.
	 */
	public static final int GET_GIDS = 0x00000100;

	/**
	 * {@link PackageInfo} flag: include disabled components in the returned info.
	 */
	public static final int GET_DISABLED_COMPONENTS = 0x00000200;
	public static final int MATCH_DISABLED_COMPONENTS = 0x00000200;

	/**
	 * {@link ApplicationInfo} flag: return the
	 * {@link ApplicationInfo#sharedLibraryFiles paths to the shared libraries}
	 * that are associated with an application.
	 * This applies for any API returning an ApplicationInfo class, either
	 * directly or nested inside of another.
	 */
	public static final int GET_SHARED_LIBRARY_FILES = 0x00000400;

	/**
	 * {@link ProviderInfo} flag: return the
	 * {@link ProviderInfo#uriPermissionPatterns URI permission patterns}
	 * that are associated with a content provider.
	 * This applies for any API returning a ProviderInfo class, either
	 * directly or nested inside of another.
	 */
	public static final int GET_URI_PERMISSION_PATTERNS = 0x00000800;
	/**
	 * {@link PackageInfo} flag: return information about
	 * permissions in the package in
	 * {@link PackageInfo#permissions}.
	 */
	public static final int GET_PERMISSIONS = 0x00001000;

	/**
	 * Flag parameter to retrieve some information about all applications (even
	 * uninstalled ones) which have data directories. This state could have
	 * resulted if applications have been deleted with flag
	 * {@code DONT_DELETE_DATA} with a possibility of being replaced or
	 * reinstalled in future.
	 * <p>
	 * Note: this flag may cause less information about currently installed
	 * applications to be returned.
	 */
	public static final int GET_UNINSTALLED_PACKAGES = 0x00002000;

	/**
	 * {@link PackageInfo} flag: return information about
	 * hardware preferences in
	 * {@link PackageInfo#configPreferences PackageInfo.configPreferences} and
	 * requested features in {@link PackageInfo#reqFeatures
	 * PackageInfo.reqFeatures}.
	 */
	public static final int GET_CONFIGURATIONS = 0x00004000;

	/**
	 * {@link PackageInfo} flag: include disabled components which are in
	 * that state only because of {@link #COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED}
	 * in the returned info.  Note that if you set this flag, applications
	 * that are in this disabled state will be reported as enabled.
	 */
	public static final int GET_DISABLED_UNTIL_USED_COMPONENTS = 0x00008000;

	public static final int GET_SIGNING_CERTIFICATES = 0x08000000;

	public static final int GET_ATTRIBUTIONS = 0x80000000;
	public static final int CERT_INPUT_RAW_X509 = 0;
	public static final int CERT_INPUT_SHA256 = 1;

	/**
	 * Resolution and querying flag: if set, only filters that support the
	 * {@link android.content.Intent#CATEGORY_DEFAULT} will be considered for
	 * matching.  This is a synonym for including the CATEGORY_DEFAULT in your
	 * supplied Intent.
	 */
	public static final int MATCH_DEFAULT_ONLY = 0x00010000;

	/**
	 * Permission check result: this is returned by {@link #checkPermission}
	 * if the permission has been granted to the given package.
	 */
	public static final int PERMISSION_GRANTED = 0;

	/**
	 * Permission check result: this is returned by {@link #checkPermission}
	 * if the permission has not been granted to the given package.
	 */
	public static final int PERMISSION_DENIED = -1;

	/**
	 * Signature check result: this is returned by {@link #checkSignatures}
	 * if all signatures on the two packages match.
	 */
	public static final int SIGNATURE_MATCH = 0;

	/**
	 * Signature check result: this is returned by {@link #checkSignatures}
	 * if neither of the two packages is signed.
	 */
	public static final int SIGNATURE_NEITHER_SIGNED = 1;

	/**
	 * Signature check result: this is returned by {@link #checkSignatures}
	 * if the first package is not signed but the second is.
	 */
	public static final int SIGNATURE_FIRST_NOT_SIGNED = -1;

	/**
	 * Signature check result: this is returned by {@link #checkSignatures}
	 * if the second package is not signed but the first is.
	 */
	public static final int SIGNATURE_SECOND_NOT_SIGNED = -2;

	/**
	 * Signature check result: this is returned by {@link #checkSignatures}
	 * if not all signatures on both packages match.
	 */
	public static final int SIGNATURE_NO_MATCH = -3;

	/**
	 * Signature check result: this is returned by {@link #checkSignatures}
	 * if either of the packages are not valid.
	 */
	public static final int SIGNATURE_UNKNOWN_PACKAGE = -4;

	/**
	 * Flag for {@link #setApplicationEnabledSetting(String, int, int)}
	 * and {@link #setComponentEnabledSetting(ComponentName, int, int)}: This
	 * component or application is in its default enabled state (as specified
	 * in its manifest).
	 */
	public static final int COMPONENT_ENABLED_STATE_DEFAULT = 0;

	/**
	 * Flag for {@link #setApplicationEnabledSetting(String, int, int)}
	 * and {@link #setComponentEnabledSetting(ComponentName, int, int)}: This
	 * component or application has been explictily enabled, regardless of
	 * what it has specified in its manifest.
	 */
	public static final int COMPONENT_ENABLED_STATE_ENABLED = 1;

	/**
	 * Flag for {@link #setApplicationEnabledSetting(String, int, int)}
	 * and {@link #setComponentEnabledSetting(ComponentName, int, int)}: This
	 * component or application has been explicitly disabled, regardless of
	 * what it has specified in its manifest.
	 */
	public static final int COMPONENT_ENABLED_STATE_DISABLED = 2;

	/**
	 * Flag for {@link #setApplicationEnabledSetting(String, int, int)} only: The
	 * user has explicitly disabled the application, regardless of what it has
	 * specified in its manifest.  Because this is due to the user's request,
	 * they may re-enable it if desired through the appropriate system UI.  This
	 * option currently <strong>cannot</strong> be used with
	 * {@link #setComponentEnabledSetting(ComponentName, int, int)}.
	 */
	public static final int COMPONENT_ENABLED_STATE_DISABLED_USER = 3;

	/**
	 * Flag for {@link #setApplicationEnabledSetting(String, int, int)} only: This
	 * application should be considered, until the point where the user actually
	 * wants to use it.  This means that it will not normally show up to the user
	 * (such as in the launcher), but various parts of the user interface can
	 * use {@link #GET_DISABLED_UNTIL_USED_COMPONENTS} to still see it and allow
	 * the user to select it (as for example an IME, device admin, etc).  Such code,
	 * once the user has selected the app, should at that point also make it enabled.
	 * This option currently <strong>can not</strong> be used with
	 * {@link #setComponentEnabledSetting(ComponentName, int, int)}.
	 */
	public static final int COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED = 4;

	/**
	 * Flag parameter for {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} to
	 * indicate that this package should be installed as forward locked, i.e. only the app itself
	 * should have access to its code and non-resource assets.
	 * @hide
	 */
	public static final int INSTALL_FORWARD_LOCK = 0x00000001;

	/**
	 * Flag parameter for {@link #installPackage} to indicate that you want to replace an already
	 * installed package, if one exists.
	 * @hide
	 */
	public static final int INSTALL_REPLACE_EXISTING = 0x00000002;

	/**
	 * Flag parameter for {@link #installPackage} to indicate that you want to
	 * allow test packages (those that have set android:testOnly in their
	 * manifest) to be installed.
	 * @hide
	 */
	public static final int INSTALL_ALLOW_TEST = 0x00000004;

	/**
	 * Flag parameter for {@link #installPackage} to indicate that this
	 * package has to be installed on the sdcard.
	 * @hide
	 */
	public static final int INSTALL_EXTERNAL = 0x00000008;

	/**
	 * Flag parameter for {@link #installPackage} to indicate that this package
	 * has to be installed on the sdcard.
	 * @hide
	 */
	public static final int INSTALL_INTERNAL = 0x00000010;

	/**
	 * Flag parameter for {@link #installPackage} to indicate that this install
	 * was initiated via ADB.
	 *
	 * @hide
	 */
	public static final int INSTALL_FROM_ADB = 0x00000020;

	/**
	 * Flag parameter for {@link #installPackage} to indicate that this install
	 * should immediately be visible to all users.
	 *
	 * @hide
	 */
	public static final int INSTALL_ALL_USERS = 0x00000040;

	/**
	 * Flag parameter for {@link #installPackage} to indicate that it is okay
	 * to install an update to an app where the newly installed app has a lower
	 * version code than the currently installed app.
	 *
	 * @hide
	 */
	public static final int INSTALL_ALLOW_DOWNGRADE = 0x00000080;

	/**
	 * Flag parameter for
	 * {@link #setComponentEnabledSetting(android.content.ComponentName, int, int)} to indicate
	 * that you don't want to kill the app containing the component.  Be careful when you set this
	 * since changing component states can make the containing application's behavior unpredictable.
	 */
	public static final int DONT_KILL_APP = 0x00000001;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} on success.
	 * @hide
	 */
	public static final int INSTALL_SUCCEEDED = 1;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if the package is
	 * already installed.
	 * @hide
	 */
	public static final int INSTALL_FAILED_ALREADY_EXISTS = -1;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if the package archive
	 * file is invalid.
	 * @hide
	 */
	public static final int INSTALL_FAILED_INVALID_APK = -2;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if the URI passed in
	 * is invalid.
	 * @hide
	 */
	public static final int INSTALL_FAILED_INVALID_URI = -3;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if the package manager
	 * service found that the device didn't have enough storage space to install the app.
	 * @hide
	 */
	public static final int INSTALL_FAILED_INSUFFICIENT_STORAGE = -4;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if a
	 * package is already installed with the same name.
	 * @hide
	 */
	public static final int INSTALL_FAILED_DUPLICATE_PACKAGE = -5;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if
	 * the requested shared user does not exist.
	 * @hide
	 */
	public static final int INSTALL_FAILED_NO_SHARED_USER = -6;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if
	 * a previously installed package of the same name has a different signature
	 * than the new package (and the old package's data was not removed).
	 * @hide
	 */
	public static final int INSTALL_FAILED_UPDATE_INCOMPATIBLE = -7;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if
	 * the new package is requested a shared user which is already installed on the
	 * device and does not have matching signature.
	 * @hide
	 */
	public static final int INSTALL_FAILED_SHARED_USER_INCOMPATIBLE = -8;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if
	 * the new package uses a shared library that is not available.
	 * @hide
	 */
	public static final int INSTALL_FAILED_MISSING_SHARED_LIBRARY = -9;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if
	 * the new package uses a shared library that is not available.
	 * @hide
	 */
	public static final int INSTALL_FAILED_REPLACE_COULDNT_DELETE = -10;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if
	 * the new package failed while optimizing and validating its dex files,
	 * either because there was not enough storage or the validation failed.
	 * @hide
	 */
	public static final int INSTALL_FAILED_DEXOPT = -11;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if
	 * the new package failed because the current SDK version is older than
	 * that required by the package.
	 * @hide
	 */
	public static final int INSTALL_FAILED_OLDER_SDK = -12;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if
	 * the new package failed because it contains a content provider with the
	 * same authority as a provider already installed in the system.
	 * @hide
	 */
	public static final int INSTALL_FAILED_CONFLICTING_PROVIDER = -13;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if
	 * the new package failed because the current SDK version is newer than
	 * that required by the package.
	 * @hide
	 */
	public static final int INSTALL_FAILED_NEWER_SDK = -14;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if
	 * the new package failed because it has specified that it is a test-only
	 * package and the caller has not supplied the {@link #INSTALL_ALLOW_TEST}
	 * flag.
	 * @hide
	 */
	public static final int INSTALL_FAILED_TEST_ONLY = -15;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if
	 * the package being installed contains native code, but none that is
	 * compatible with the the device's CPU_ABI.
	 * @hide
	 */
	public static final int INSTALL_FAILED_CPU_ABI_INCOMPATIBLE = -16;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if
	 * the new package uses a feature that is not available.
	 * @hide
	 */
	public static final int INSTALL_FAILED_MISSING_FEATURE = -17;

	// ------ Errors related to sdcard
	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if
	 * a secure container mount point couldn't be accessed on external media.
	 * @hide
	 */
	public static final int INSTALL_FAILED_CONTAINER_ERROR = -18;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if
	 * the new package couldn't be installed in the specified install
	 * location.
	 * @hide
	 */
	public static final int INSTALL_FAILED_INVALID_INSTALL_LOCATION = -19;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if
	 * the new package couldn't be installed in the specified install
	 * location because the media is not available.
	 * @hide
	 */
	public static final int INSTALL_FAILED_MEDIA_UNAVAILABLE = -20;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if
	 * the new package couldn't be installed because the verification timed out.
	 * @hide
	 */
	public static final int INSTALL_FAILED_VERIFICATION_TIMEOUT = -21;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if
	 * the new package couldn't be installed because the verification did not succeed.
	 * @hide
	 */
	public static final int INSTALL_FAILED_VERIFICATION_FAILURE = -22;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if
	 * the package changed from what the calling program expected.
	 * @hide
	 */
	public static final int INSTALL_FAILED_PACKAGE_CHANGED = -23;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if
	 * the new package is assigned a different UID than it previously held.
	 * @hide
	 */
	public static final int INSTALL_FAILED_UID_CHANGED = -24;

	/**
	 * Installation return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)} if
	 * the new package has an older version code than the currently installed package.
	 * @hide
	 */
	public static final int INSTALL_FAILED_VERSION_DOWNGRADE = -25;

	/**
	 * Installation parse return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)}
	 * if the parser was given a path that is not a file, or does not end with the expected
	 * '.apk' extension.
	 * @hide
	 */
	public static final int INSTALL_PARSE_FAILED_NOT_APK = -100;

	/**
	 * Installation parse return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)}
	 * if the parser was unable to retrieve the AndroidManifest.xml file.
	 * @hide
	 */
	public static final int INSTALL_PARSE_FAILED_BAD_MANIFEST = -101;

	/**
	 * Installation parse return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)}
	 * if the parser encountered an unexpected exception.
	 * @hide
	 */
	public static final int INSTALL_PARSE_FAILED_UNEXPECTED_EXCEPTION = -102;

	/**
	 * Installation parse return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)}
	 * if the parser did not find any certificates in the .apk.
	 * @hide
	 */
	public static final int INSTALL_PARSE_FAILED_NO_CERTIFICATES = -103;

	/**
	 * Installation parse return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)}
	 * if the parser found inconsistent certificates on the files in the .apk.
	 * @hide
	 */
	public static final int INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES = -104;

	/**
	 * Installation parse return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)}
	 * if the parser encountered a CertificateEncodingException in one of the
	 * files in the .apk.
	 * @hide
	 */
	public static final int INSTALL_PARSE_FAILED_CERTIFICATE_ENCODING = -105;

	/**
	 * Installation parse return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)}
	 * if the parser encountered a bad or missing package name in the manifest.
	 * @hide
	 */
	public static final int INSTALL_PARSE_FAILED_BAD_PACKAGE_NAME = -106;

	/**
	 * Installation parse return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)}
	 * if the parser encountered a bad shared user id name in the manifest.
	 * @hide
	 */
	public static final int INSTALL_PARSE_FAILED_BAD_SHARED_USER_ID = -107;

	/**
	 * Installation parse return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)}
	 * if the parser encountered some structural problem in the manifest.
	 * @hide
	 */
	public static final int INSTALL_PARSE_FAILED_MANIFEST_MALFORMED = -108;

	/**
	 * Installation parse return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)}
	 * if the parser did not find any actionable tags (instrumentation or application)
	 * in the manifest.
	 * @hide
	 */
	public static final int INSTALL_PARSE_FAILED_MANIFEST_EMPTY = -109;

	/**
	 * Installation failed return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)}
	 * if the system failed to install the package because of system issues.
	 * @hide
	 */
	public static final int INSTALL_FAILED_INTERNAL_ERROR = -110;

	/**
	 * Installation failed return code: this is passed to the {@link IPackageInstallObserver} by
	 * {@link #installPackage(android.net.Uri, IPackageInstallObserver, int)}
	 * if the system failed to install the package because the user is restricted from installing
	 * apps.
	 * @hide
	 */
	public static final int INSTALL_FAILED_USER_RESTRICTED = -111;

	/**
	 * Flag parameter for {@link #deletePackage} to indicate that you don't want to delete the
	 * package's data directory.
	 *
	 * @hide
	 */
	public static final int DELETE_KEEP_DATA = 0x00000001;

	/**
	 * Flag parameter for {@link #deletePackage} to indicate that you want the
	 * package deleted for all users.
	 *
	 * @hide
	 */
	public static final int DELETE_ALL_USERS = 0x00000002;

	/**
	 * Flag parameter for {@link #deletePackage} to indicate that, if you are calling
	 * uninstall on a system that has been updated, then don't do the normal process
	 * of uninstalling the update and rolling back to the older system version (which
	 * needs to happen for all users); instead, just mark the app as uninstalled for
	 * the current user.
	 *
	 * @hide
	 */
	public static final int DELETE_SYSTEM_APP = 0x00000004;

	/**
	 * Return code for when package deletion succeeds. This is passed to the
	 * {@link IPackageDeleteObserver} by {@link #deletePackage()} if the system
	 * succeeded in deleting the package.
	 *
	 * @hide
	 */
	public static final int DELETE_SUCCEEDED = 1;

	/**
	 * Deletion failed return code: this is passed to the
	 * {@link IPackageDeleteObserver} by {@link #deletePackage()} if the system
	 * failed to delete the package for an unspecified reason.
	 *
	 * @hide
	 */
	public static final int DELETE_FAILED_INTERNAL_ERROR = -1;

	/**
	 * Deletion failed return code: this is passed to the
	 * {@link IPackageDeleteObserver} by {@link #deletePackage()} if the system
	 * failed to delete the package because it is the active DevicePolicy
	 * manager.
	 *
	 * @hide
	 */
	public static final int DELETE_FAILED_DEVICE_POLICY_MANAGER = -2;

	/**
	 * Deletion failed return code: this is passed to the
	 * {@link IPackageDeleteObserver} by {@link #deletePackage()} if the system
	 * failed to delete the package since the user is restricted.
	 *
	 * @hide
	 */
	public static final int DELETE_FAILED_USER_RESTRICTED = -3;

	/**
	 * Return code that is passed to the {@link IPackageMoveObserver} by
	 * {@link #movePackage(android.net.Uri, IPackageMoveObserver)} when the
	 * package has been successfully moved by the system.
	 *
	 * @hide
	 */
	public static final int MOVE_SUCCEEDED = 1;
	/**
	 * Error code that is passed to the {@link IPackageMoveObserver} by
	 * {@link #movePackage(android.net.Uri, IPackageMoveObserver)}
	 * when the package hasn't been successfully moved by the system
	 * because of insufficient memory on specified media.
	 * @hide
	 */
	public static final int MOVE_FAILED_INSUFFICIENT_STORAGE = -1;

	/**
	 * Error code that is passed to the {@link IPackageMoveObserver} by
	 * {@link #movePackage(android.net.Uri, IPackageMoveObserver)}
	 * if the specified package doesn't exist.
	 * @hide
	 */
	public static final int MOVE_FAILED_DOESNT_EXIST = -2;

	/**
	 * Error code that is passed to the {@link IPackageMoveObserver} by
	 * {@link #movePackage(android.net.Uri, IPackageMoveObserver)}
	 * if the specified package cannot be moved since its a system package.
	 * @hide
	 */
	public static final int MOVE_FAILED_SYSTEM_PACKAGE = -3;

	/**
	 * Error code that is passed to the {@link IPackageMoveObserver} by
	 * {@link #movePackage(android.net.Uri, IPackageMoveObserver)}
	 * if the specified package cannot be moved since its forward locked.
	 * @hide
	 */
	public static final int MOVE_FAILED_FORWARD_LOCKED = -4;

	/**
	 * Error code that is passed to the {@link IPackageMoveObserver} by
	 * {@link #movePackage(android.net.Uri, IPackageMoveObserver)}
	 * if the specified package cannot be moved to the specified location.
	 * @hide
	 */
	public static final int MOVE_FAILED_INVALID_LOCATION = -5;

	/**
	 * Error code that is passed to the {@link IPackageMoveObserver} by
	 * {@link #movePackage(android.net.Uri, IPackageMoveObserver)}
	 * if the specified package cannot be moved to the specified location.
	 * @hide
	 */
	public static final int MOVE_FAILED_INTERNAL_ERROR = -6;

	/**
	 * Error code that is passed to the {@link IPackageMoveObserver} by
	 * {@link #movePackage(android.net.Uri, IPackageMoveObserver)} if the
	 * specified package already has an operation pending in the
	 * {@link PackageHandler} queue.
	 *
	 * @hide
	 */
	public static final int MOVE_FAILED_OPERATION_PENDING = -7;

	/**
	 * Flag parameter for {@link #movePackage} to indicate that
	 * the package should be moved to internal storage if its
	 * been installed on external media.
	 * @hide
	 */
	public static final int MOVE_INTERNAL = 0x00000001;

	/**
	 * Flag parameter for {@link #movePackage} to indicate that
	 * the package should be moved to external media.
	 * @hide
	 */
	public static final int MOVE_EXTERNAL_MEDIA = 0x00000002;

	/**
	 * Usable by the required verifier as the {@code verificationCode} argument
	 * for {@link PackageManager#verifyPendingInstall} to indicate that it will
	 * allow the installation to proceed without any of the optional verifiers
	 * needing to vote.
	 *
	 * @hide
	 */
	public static final int VERIFICATION_ALLOW_WITHOUT_SUFFICIENT = 2;

	/**
	 * Used as the {@code verificationCode} argument for
	 * {@link PackageManager#verifyPendingInstall} to indicate that the calling
	 * package verifier allows the installation to proceed.
	 */
	public static final int VERIFICATION_ALLOW = 1;

	/**
	 * Used as the {@code verificationCode} argument for
	 * {@link PackageManager#verifyPendingInstall} to indicate the calling
	 * package verifier does not vote to allow the installation to proceed.
	 */
	public static final int VERIFICATION_REJECT = -1;

	/**
	 * Can be used as the {@code millisecondsToDelay} argument for
	 * {@link PackageManager#extendVerificationTimeout}. This is the
	 * maximum time {@code PackageManager} waits for the verification
	 * agent to return (in milliseconds).
	 */
	public static final long MAXIMUM_VERIFICATION_TIMEOUT = 60 * 60 * 1000;

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and {@link #hasSystemFeature}: The device's
	 * audio pipeline is low-latency, more suitable for audio applications sensitive to delays or
	 * lag in sound input or output.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_AUDIO_LOW_LATENCY = "android.hardware.audio.low_latency";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device is capable of communicating with
	 * other devices via Bluetooth.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_BLUETOOTH = "android.hardware.bluetooth";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device is capable of communicating with
	 * other devices via Bluetooth Low Energy radio.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_BLUETOOTH_LE = "android.hardware.bluetooth_le";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device has a camera facing away
	 * from the screen.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_CAMERA = "android.hardware.camera";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device's camera supports auto-focus.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_CAMERA_AUTOFOCUS = "android.hardware.camera.autofocus";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device has at least one camera pointing in
	 * some direction.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_CAMERA_ANY = "android.hardware.camera.any";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device's camera supports flash.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_CAMERA_FLASH = "android.hardware.camera.flash";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device has a front facing camera.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_CAMERA_FRONT = "android.hardware.camera.front";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device is capable of communicating with
	 * consumer IR devices.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_CONSUMER_IR = "android.hardware.consumerir";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device supports one or more methods of
	 * reporting current location.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_LOCATION = "android.hardware.location";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device has a Global Positioning System
	 * receiver and can report precise location.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_LOCATION_GPS = "android.hardware.location.gps";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device can report location with coarse
	 * accuracy using a network-based geolocation system.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_LOCATION_NETWORK = "android.hardware.location.network";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device can record audio via a
	 * microphone.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_MICROPHONE = "android.hardware.microphone";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device can communicate using Near-Field
	 * Communications (NFC).
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_NFC = "android.hardware.nfc";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device supports host-
	 * based NFC card emulation.
	 *
	 * TODO remove when depending apps have moved to new constant.
	 * @hide
	 * @deprecated
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_NFC_HCE = "android.hardware.nfc.hce";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device supports host-
	 * based NFC card emulation.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_NFC_HOST_CARD_EMULATION = "android.hardware.nfc.hce";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device includes an accelerometer.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_SENSOR_ACCELEROMETER = "android.hardware.sensor.accelerometer";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device includes a barometer (air
	 * pressure sensor.)
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_SENSOR_BAROMETER = "android.hardware.sensor.barometer";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device includes a magnetometer (compass).
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_SENSOR_COMPASS = "android.hardware.sensor.compass";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device includes a gyroscope.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_SENSOR_GYROSCOPE = "android.hardware.sensor.gyroscope";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device includes a light sensor.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_SENSOR_LIGHT = "android.hardware.sensor.light";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device includes a proximity sensor.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_SENSOR_PROXIMITY = "android.hardware.sensor.proximity";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device includes a hardware step counter.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_SENSOR_STEP_COUNTER = "android.hardware.sensor.stepcounter";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device includes a hardware step detector.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_SENSOR_STEP_DETECTOR = "android.hardware.sensor.stepdetector";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device has a telephony radio with data
	 * communication support.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_TELEPHONY = "android.hardware.telephony";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device has a CDMA telephony stack.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_TELEPHONY_CDMA = "android.hardware.telephony.cdma";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device has a GSM telephony stack.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_TELEPHONY_GSM = "android.hardware.telephony.gsm";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device supports connecting to USB devices
	 * as the USB host.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_USB_HOST = "android.hardware.usb.host";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device supports connecting to USB accessories.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_USB_ACCESSORY = "android.hardware.usb.accessory";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The SIP API is enabled on the device.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_SIP = "android.software.sip";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device supports SIP-based VOIP.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_SIP_VOIP = "android.software.sip.voip";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device's display has a touch screen.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_TOUCHSCREEN = "android.hardware.touchscreen";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device's touch screen supports
	 * multitouch sufficient for basic two-finger gesture detection.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_TOUCHSCREEN_MULTITOUCH = "android.hardware.touchscreen.multitouch";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device's touch screen is capable of
	 * tracking two or more fingers fully independently.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_TOUCHSCREEN_MULTITOUCH_DISTINCT = "android.hardware.touchscreen.multitouch.distinct";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device's touch screen is capable of
	 * tracking a full hand of fingers fully independently -- that is, 5 or
	 * more simultaneous independent pointers.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_TOUCHSCREEN_MULTITOUCH_JAZZHAND = "android.hardware.touchscreen.multitouch.jazzhand";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device does not have a touch screen, but
	 * does support touch emulation for basic events. For instance, the
	 * device might use a mouse or remote control to drive a cursor, and
	 * emulate basic touch pointer events like down, up, drag, etc. All
	 * devices that support android.hardware.touchscreen or a sub-feature are
	 * presumed to also support faketouch.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_FAKETOUCH = "android.hardware.faketouch";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device does not have a touch screen, but
	 * does support touch emulation for basic events that supports distinct
	 * tracking of two or more fingers.  This is an extension of
	 * {@link #FEATURE_FAKETOUCH} for input devices with this capability.  Note
	 * that unlike a distinct multitouch screen as defined by
	 * {@link #FEATURE_TOUCHSCREEN_MULTITOUCH_DISTINCT}, these kinds of input
	 * devices will not actually provide full two-finger gestures since the
	 * input is being transformed to cursor movement on the screen.  That is,
	 * single finger gestures will move a cursor; two-finger swipes will
	 * result in single-finger touch events; other two-finger gestures will
	 * result in the corresponding two-finger touch event.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_FAKETOUCH_MULTITOUCH_DISTINCT = "android.hardware.faketouch.multitouch.distinct";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device does not have a touch screen, but
	 * does support touch emulation for basic events that supports tracking
	 * a hand of fingers (5 or more fingers) fully independently.
	 * This is an extension of
	 * {@link #FEATURE_FAKETOUCH} for input devices with this capability.  Note
	 * that unlike a multitouch screen as defined by
	 * {@link #FEATURE_TOUCHSCREEN_MULTITOUCH_JAZZHAND}, not all two finger
	 * gestures can be detected due to the limitations described for
	 * {@link #FEATURE_FAKETOUCH_MULTITOUCH_DISTINCT}.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_FAKETOUCH_MULTITOUCH_JAZZHAND = "android.hardware.faketouch.multitouch.jazzhand";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device supports portrait orientation
	 * screens.  For backwards compatibility, you can assume that if neither
	 * this nor {@link #FEATURE_SCREEN_LANDSCAPE} is set then the device supports
	 * both portrait and landscape.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_SCREEN_PORTRAIT = "android.hardware.screen.portrait";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device supports landscape orientation
	 * screens.  For backwards compatibility, you can assume that if neither
	 * this nor {@link #FEATURE_SCREEN_PORTRAIT} is set then the device supports
	 * both portrait and landscape.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_SCREEN_LANDSCAPE = "android.hardware.screen.landscape";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device supports live wallpapers.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_LIVE_WALLPAPER = "android.software.live_wallpaper";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device supports app widgets.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_APP_WIDGETS = "android.software.app_widgets";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device supports a home screen that is replaceable
	 * by third party applications.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_HOME_SCREEN = "android.software.home_screen";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device supports adding new input methods implemented
	 * with the {@link android.inputmethodservice.InputMethodService} API.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_INPUT_METHODS = "android.software.input_methods";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device supports device policy enforcement via device admins.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_DEVICE_ADMIN = "android.software.device_admin";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device supports WiFi (802.11) networking.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_WIFI = "android.hardware.wifi";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: The device supports Wi-Fi Direct networking.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_WIFI_DIRECT = "android.hardware.wifi.direct";

	/**
	 * Feature for {@link #getSystemAvailableFeatures} and
	 * {@link #hasSystemFeature}: This is a device dedicated to showing UI
	 * on a television.  Television here is defined to be a typical living
	 * room television experience: displayed on a big screen, where the user
	 * is sitting far away from it, and the dominant form of input will be
	 * something like a DPAD, not through touch or mouse.
	 */
	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_TELEVISION = "android.hardware.type.television";

	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_LEANBACK = "android.software.leanback";
	public static final String FEATURE_LIVE_TV = "android.software.live_tv";
	public static final String FEATURE_HDMI_CEC = "android.hardware.hdmi.cec";
	public static final String FEATURE_WEBVIEW = "android.software.webview";
	public static final String FEATURE_AUDIO_OUTPUT = "android.hardware.audio.output";
	public static final String FEATURE_GAMEPAD = "android.hardware.gamepad";
	public static final String FEATURE_LEANBACK_ONLY = "android.software.leanback_only";
	public static final String FEATURE_ETHERNET = "android.hardware.ethernet";

	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_AUTOMOTIVE = "android.hardware.type.automotive";

	@SdkConstant(SdkConstantType.FEATURE)
	public static final String FEATURE_WATCH = "android.hardware.type.watch";

	/**
	 * Action to external storage service to clean out removed apps.
	 * @hide
	 */
	public static final String ACTION_CLEAN_EXTERNAL_STORAGE = "android.content.pm.CLEAN_EXTERNAL_STORAGE";

	/**
	 * Extra field name for the URI to a verification file. Passed to a package
	 * verifier.
	 *
	 * @hide
	 */
	public static final String EXTRA_VERIFICATION_URI = "android.content.pm.extra.VERIFICATION_URI";

	/**
	 * Extra field name for the ID of a package pending verification. Passed to
	 * a package verifier and is used to call back to
	 * {@link PackageManager#verifyPendingInstall(int, int)}
	 */
	public static final String EXTRA_VERIFICATION_ID = "android.content.pm.extra.VERIFICATION_ID";

	/**
	 * Extra field name for the package identifier which is trying to install
	 * the package.
	 *
	 * @hide
	 */
	public static final String EXTRA_VERIFICATION_INSTALLER_PACKAGE = "android.content.pm.extra.VERIFICATION_INSTALLER_PACKAGE";

	/**
	 * Extra field name for the requested install flags for a package pending
	 * verification. Passed to a package verifier.
	 *
	 * @hide
	 */
	public static final String EXTRA_VERIFICATION_INSTALL_FLAGS = "android.content.pm.extra.VERIFICATION_INSTALL_FLAGS";

	/**
	 * Extra field name for the uid of who is requesting to install
	 * the package.
	 *
	 * @hide
	 */
	public static final String EXTRA_VERIFICATION_INSTALLER_UID = "android.content.pm.extra.VERIFICATION_INSTALLER_UID";

	/**
	 * Extra field name for the package name of a package pending verification.
	 *
	 * @hide
	 */
	public static final String EXTRA_VERIFICATION_PACKAGE_NAME = "android.content.pm.extra.VERIFICATION_PACKAGE_NAME";
	/**
	 * Extra field name for the result of a verification, either
	 * {@link #VERIFICATION_ALLOW}, or {@link #VERIFICATION_REJECT}.
	 * Passed to package verifiers after a package is verified.
	 */
	public static final String EXTRA_VERIFICATION_RESULT = "android.content.pm.extra.VERIFICATION_RESULT";

	/**
	 * Extra field name for the version code of a package pending verification.
	 *
	 * @hide
	 */
	public static final String EXTRA_VERIFICATION_VERSION_CODE = "android.content.pm.extra.VERIFICATION_VERSION_CODE";

	/**
	 * The action used to request that the user approve a permission request
	 * from the application.
	 *
	 * @hide
	 */
	public static final String ACTION_REQUEST_PERMISSION = "android.content.pm.action.REQUEST_PERMISSION";


	/**
	 * Extra field name for the list of permissions, which the user must approve.
	 *
	 * @hide
	 */
	public static final String EXTRA_REQUEST_PERMISSION_PERMISSION_LIST = "android.content.pm.extra.PERMISSION_LIST";

	public PackageManager() {}


	private static PackageInfo ownPackageInfo(int flags) {
		PackageParser.Package pkg = AtlLoadedApp.getPrimaryApplication().pkg;
		long time = installTime(pkg);
		return PackageParser.generatePackageInfo(pkg, new int[0], flags, time, time, new HashSet<>(), new PackageUserState());
	}

	/**
	 * Retrieve overall information about an application package that is
	 * installed on the system.
	 * <p>
	 * Throws {@link NameNotFoundException} if a package with the given name can
	 * not be found on the system.
	 *
	 * @param packageName The full name (i.e. com.google.apps.contacts) of the
	 *            desired package.
	 * @param flags Additional option flags. Use any combination of
	 *            {@link #GET_ACTIVITIES}, {@link #GET_GIDS},
	 *            {@link #GET_CONFIGURATIONS}, {@link #GET_INSTRUMENTATION},
	 *            {@link #GET_PERMISSIONS}, {@link #GET_PROVIDERS},
	 *            {@link #GET_RECEIVERS}, {@link #GET_SERVICES},
	 *            {@link #GET_SIGNATURES}, {@link #GET_UNINSTALLED_PACKAGES} to
	 *            modify the data returned.
	 * @return Returns a PackageInfo object containing information about the
	 *         package. If flag GET_UNINSTALLED_PACKAGES is set and if the
	 *         package is not found in the list of installed applications, the
	 *         package information is retrieved from the list of uninstalled
	 *         applications (which includes installed applications as well as
	 *         applications with data directory i.e. applications which had been
	 *         deleted with {@code DONT_DELETE_DATA} flag set).
	 * @see #GET_ACTIVITIES
	 * @see #GET_GIDS
	 * @see #GET_CONFIGURATIONS
	 * @see #GET_INSTRUMENTATION
	 * @see #GET_PERMISSIONS
	 * @see #GET_PROVIDERS
	 * @see #GET_RECEIVERS
	 * @see #GET_SERVICES
	 * @see #GET_SIGNATURES
	 * @see #GET_UNINSTALLED_PACKAGES
	 */
	private static long installTime(PackageParser.Package pkg) {
		String path = pkg.applicationInfo.sourceDir;
		return path != null ? new File(path).lastModified() : 0;
	}

	public static final class Property {
		private final String name;
		private final String packageName;
		private final String className;
		private final Object value;

		Property(String name, Object value, String packageName, String className) {
			this.name = name;
			this.value = value;
			this.packageName = packageName;
			this.className = className;
		}

		public String getName() {
			return name;
		}

		public String getPackageName() {
			return packageName;
		}

		public String getClassName() {
			return className;
		}

		public boolean isBoolean() {
			return value instanceof Boolean;
		}

		public boolean isFloat() {
			return value instanceof Float;
		}

		public boolean isInteger() {
			return value instanceof Integer && !isResourceId;
		}

		public boolean isResourceId() {
			return isResourceId;
		}

		public boolean isString() {
			return value instanceof String;
		}

		public boolean getBoolean() {
			return value instanceof Boolean && (Boolean) value;
		}

		public float getFloat() {
			return value instanceof Float ? (Float) value : 0f;
		}

		public int getInteger() {
			return value instanceof Integer && !isResourceId ? (Integer) value : 0;
		}

		public int getResourceId() {
			return isResourceId ? (Integer) value : 0;
		}

		public String getString() {
			return value instanceof String ? (String) value : null;
		}

		private boolean isResourceId;
	}

	public Property getProperty(String propertyName, String packageName) throws NameNotFoundException {
		java.util.Objects.requireNonNull(packageName);
		java.util.Objects.requireNonNull(propertyName);
		AtlLoadedApp primary = AtlLoadedApp.getPrimaryApplication();
		PackageParser.Package pkg = packageName.equals(primary.pkg.packageName) ? primary.pkg : AtlLoadedAppManager.getPackageFromPackageName(packageName);
		if (pkg == null || pkg.mAppProperties == null || !pkg.mAppProperties.containsKey(propertyName))
			throw new NameNotFoundException();
		return new Property(propertyName, pkg.mAppProperties.get(propertyName), packageName, null);
	}

	public Property getProperty(String propertyName, ComponentName component) throws NameNotFoundException {
		java.util.Objects.requireNonNull(component);
		java.util.Objects.requireNonNull(propertyName);
		throw new NameNotFoundException();
	}

	public PackageInfo getPackageInfo(String packageName, int flags) throws NameNotFoundException {
		AtlLoadedApp primary = AtlLoadedApp.getPrimaryApplication();
		if (packageName.equals(primary.pkg.packageName))
			return ownPackageInfo(flags);
		if (packageName.equals("atl") || packageName.equals("android")) {
			PackageInfo info = new PackageInfo();
			info.packageName = packageName;
			info.signatures = new Signature[] {new Signature(new byte[0])};
			return info;
		}
		PackageParser.Package pkg = AtlLoadedAppManager.getPackageFromPackageName(packageName);
		if (pkg != null) {
			long time = installTime(pkg);
			return PackageParser.generatePackageInfo(pkg, new int[0],
			                                         flags, time, time, new HashSet<>(), new PackageUserState());
		}
		throw new NameNotFoundException(packageName);
	}

	/**
	 * Map from the current package names in use on the device to whatever
	 * the current canonical name of that package is.
	 * @param names Array of current names to be mapped.
	 * @return Returns an array of the same size as the original, containing
	 * the canonical name for each package.
	 */
	public String[] currentToCanonicalPackageNames(String[] names) {
		return null;
	}

	/**
	 * Map from a packages canonical name to the current name in use on the device.
	 * @param names Array of new names to be mapped.
	 * @return Returns an array of the same size as the original, containing
	 * the current name for each package.
	 */
	public String[] canonicalToCurrentPackageNames(String[] names) {
		return null;
	}

	/**
	 * Return a "good" intent to launch a front-door activity in a package,
	 * for use for example to implement an "open" button when browsing through
	 * packages.  The current implementation will look first for a main
	 * activity in the category {@link Intent#CATEGORY_INFO}, next for a
	 * main activity in the category {@link Intent#CATEGORY_LAUNCHER}, or return
	 * null if neither are found.
	 *
	 * <p>Throws {@link NameNotFoundException} if a package with the given
	 * name cannot be found on the system.
	 *
	 * @param packageName The name of the package to inspect.
	 *
	 * @return Returns either a fully-qualified Intent that can be used to
	 * launch the main activity in the package, or null if the package does
	 * not contain such an activity.
	 */
	public Intent getLaunchIntentForPackage(String packageName) {
		return launchIntent(packageName, Intent.CATEGORY_LAUNCHER);
	}

	public Intent getLeanbackLaunchIntentForPackage(String packageName) {
		return launchIntent(packageName, Intent.CATEGORY_LEANBACK_LAUNCHER);
	}

	private static Intent launchIntent(String packageName, String category) {
		PackageParser.Package pkg = AtlLoadedApp.getPrimaryApplication().pkg;
		if (!pkg.packageName.equals(packageName)) {
			pkg = AtlLoadedAppManager.getPackageFromPackageName(packageName);
		}
		if (pkg == null) {
			return null;
		}
		for (PackageParser.Activity activity : pkg.activities) {
			for (PackageParser.IntentInfo intent : activity.intents) {
				if (intent.hasAction(Intent.ACTION_MAIN) && intent.hasCategory(category)) {
					return new Intent(Intent.ACTION_MAIN).addCategory(category).setComponent(new ComponentName(packageName, activity.className)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
				}
			}
		}
		return null;
	}

	/**
	 * Return an array of all of the secondary group-ids that have been
	 * assigned to a package.
	 *
	 * <p>Throws {@link NameNotFoundException} if a package with the given
	 * name cannot be found on the system.
	 *
	 * @param packageName The full name (i.e. com.google.apps.contacts) of the
	 *                    desired package.
	 *
	 * @return Returns an int array of the assigned gids, or null if there
	 * are none.
	 */
	public int[] getPackageGids(String packageName)
	    throws NameNotFoundException {
		knownPackage(packageName);
		return new int[0];
	}

	/**
	 * @hide Return the uid associated with the given package name for the
	 * given user.
	 *
	 * <p>Throws {@link NameNotFoundException} if a package with the given
	 * name can not be found on the system.
	 *
	 * @param packageName The full name (i.e. com.google.apps.contacts) of the
	 *                    desired package.
	 * @param userHandle The user handle identifier to look up the package under.
	 *
	 * @return Returns an integer uid who owns the given package name.
	 */
	public int getPackageUid(String packageName, int userHandle)
	    throws NameNotFoundException {
		return knownPackage(packageName).applicationInfo.uid;
	}

	/**
	 * Retrieve all of the information we know about a particular permission.
	 *
	 * <p>Throws {@link NameNotFoundException} if a permission with the given
	 * name cannot be found on the system.
	 *
	 * @param name The fully qualified name (i.e. com.google.permission.LOGIN)
	 *             of the permission you are interested in.
	 * @param flags Additional option flags.  Use {@link #GET_META_DATA} to
	 * retrieve any meta-data associated with the permission.
	 *
	 * @return Returns a {@link PermissionInfo} containing information about the
	 *         permission.
	 */
	public PermissionInfo getPermissionInfo(String name, int flags)
	    throws NameNotFoundException {
		for (PackageParser.Package pkg : permissionPackages()) {
			for (PackageParser.Permission permission : pkg.permissions) {
				if (permission.info.name.equals(name))
					return new PermissionInfo(PackageParser.generatePermissionInfo(permission, flags));
			}
		}
		throw new NameNotFoundException(name);
	}

	/**
	 * Query for all of the permissions associated with a particular group.
	 *
	 * <p>Throws {@link NameNotFoundException} if the given group does not
	 * exist.
	 *
	 * @param group The fully qualified name (i.e. com.google.permission.LOGIN)
	 *             of the permission group you are interested in.  Use null to
	 *             find all of the permissions not associated with a group.
	 * @param flags Additional option flags.  Use {@link #GET_META_DATA} to
	 * retrieve any meta-data associated with the permissions.
	 *
	 * @return Returns a list of {@link PermissionInfo} containing information
	 * about all of the permissions in the given group.
	 */
	public List<PermissionInfo> queryPermissionsByGroup(String group,
	                                                    int flags) throws NameNotFoundException {
		if (group != null)
			getPermissionGroupInfo(group, 0);
		List<PermissionInfo> result = new ArrayList<PermissionInfo>();
		for (PackageParser.Package pkg : permissionPackages()) {
			for (PackageParser.Permission permission : pkg.permissions) {
				if (java.util.Objects.equals(group, permission.info.group))
					result.add(new PermissionInfo(PackageParser.generatePermissionInfo(permission, flags)));
			}
		}
		return result;
	}

	/**
	 * Retrieve all of the information we know about a particular group of
	 * permissions.
	 *
	 * <p>Throws {@link NameNotFoundException} if a permission group with the given
	 * name cannot be found on the system.
	 *
	 * @param name The fully qualified name (i.e. com.google.permission_group.APPS)
	 *             of the permission you are interested in.
	 * @param flags Additional option flags.  Use {@link #GET_META_DATA} to
	 * retrieve any meta-data associated with the permission group.
	 *
	 * @return Returns a {@link PermissionGroupInfo} containing information
	 * about the permission.
	 */
	public PermissionGroupInfo getPermissionGroupInfo(String name,
	                                                  int flags) throws NameNotFoundException {
		for (PermissionGroupInfo info : getAllPermissionGroups(flags)) {
			if (info.name.equals(name))
				return info;
		}
		throw new NameNotFoundException(name);
	}

	/**
	 * Retrieve all of the known permission groups in the system.
	 *
	 * @param flags Additional option flags.  Use {@link #GET_META_DATA} to
	 * retrieve any meta-data associated with the permission group.
	 *
	 * @return Returns a list of {@link PermissionGroupInfo} containing
	 * information about all of the known permission groups.
	 */
	// The runtime permissions of AOSP that a TV app can ask for.
	// The permissions of the Android 12 manifest with the protection level "normal".
	private static final Set<String> NORMAL_PERMISSIONS = new HashSet<String>(Arrays.asList(
	    "android.permission.ACCESS_LOCATION_EXTRA_COMMANDS", "android.permission.ACCESS_NETWORK_STATE",
	    "android.permission.ACCESS_NOTIFICATION_POLICY", "android.permission.ACCESS_WIFI_STATE",
	    "android.permission.AUTHENTICATE_ACCOUNTS", "android.permission.BLUETOOTH",
	    "android.permission.BLUETOOTH_ADMIN", "android.permission.BROADCAST_STICKY",
	    "android.permission.CALL_COMPANION_APP", "android.permission.CHANGE_NETWORK_STATE",
	    "android.permission.CHANGE_WIFI_MULTICAST_STATE", "android.permission.CHANGE_WIFI_STATE",
	    "android.permission.DISABLE_KEYGUARD", "android.permission.EXPAND_STATUS_BAR",
	    "android.permission.FLASHLIGHT", "android.permission.FOREGROUND_SERVICE",
	    "android.permission.GET_PACKAGE_SIZE", "android.permission.GET_TASKS",
	    "android.permission.HIDE_OVERLAY_WINDOWS", "android.permission.HIGH_SAMPLING_RATE_SENSORS",
	    "android.permission.INTERNET", "android.permission.KILL_BACKGROUND_PROCESSES",
	    "android.permission.MANAGE_ACCOUNTS", "android.permission.MANAGE_OWN_CALLS",
	    "android.permission.MODIFY_AUDIO_SETTINGS", "android.permission.NFC",
	    "android.permission.NFC_PREFERRED_PAYMENT_INFO", "android.permission.NFC_TRANSACTION_EVENT",
	    "android.permission.PERSISTENT_ACTIVITY", "android.permission.QUERY_ALL_PACKAGES",
	    "android.permission.READ_INSTALL_SESSIONS", "android.permission.READ_PROFILE",
	    "android.permission.READ_SOCIAL_STREAM", "android.permission.READ_SYNC_SETTINGS",
	    "android.permission.READ_SYNC_STATS", "android.permission.READ_USER_DICTIONARY",
	    "android.permission.RECEIVE_BOOT_COMPLETED", "android.permission.REORDER_TASKS",
	    "android.permission.REQUEST_COMPANION_PROFILE_WATCH", "android.permission.REQUEST_COMPANION_RUN_IN_BACKGROUND",
	    "android.permission.REQUEST_COMPANION_START_FOREGROUND_SERVICES_FROM_BACKGROUND", "android.permission.REQUEST_COMPANION_USE_DATA_IN_BACKGROUND",
	    "android.permission.REQUEST_DELETE_PACKAGES", "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
	    "android.permission.REQUEST_OBSERVE_COMPANION_DEVICE_PRESENCE", "android.permission.REQUEST_PASSWORD_COMPLEXITY",
	    "android.permission.RESTART_PACKAGES", "android.permission.SCHEDULE_EXACT_ALARM",
	    "android.permission.SET_WALLPAPER", "android.permission.SET_WALLPAPER_HINTS",
	    "android.permission.SUBSCRIBED_FEEDS_READ", "android.permission.SUBSCRIBED_FEEDS_WRITE",
	    "android.permission.TRANSMIT_IR", "android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION",
	    "android.permission.USE_BIOMETRIC", "android.permission.USE_CREDENTIALS",
	    "android.permission.USE_FINGERPRINT", "android.permission.USE_FULL_SCREEN_INTENT",
	    "android.permission.VIBRATE", "android.permission.WAKE_LOCK",
	    "android.permission.WRITE_PROFILE", "android.permission.WRITE_SMS",
	    "android.permission.WRITE_SOCIAL_STREAM", "android.permission.WRITE_SYNC_SETTINGS",
	    "android.permission.WRITE_USER_DICTIONARY", "com.android.alarm.permission.SET_ALARM",
	    "com.android.browser.permission.READ_HISTORY_BOOKMARKS", "com.android.browser.permission.WRITE_HISTORY_BOOKMARKS",
	    "com.android.launcher.permission.INSTALL_SHORTCUT", "com.android.launcher.permission.UNINSTALL_SHORTCUT"));

	private static boolean isRequested(String name, String packageName) {
		PackageParser.Package pkg = AtlLoadedAppManager.getPackageFromPackageName(packageName);
		return pkg != null && pkg.requestedPermissions.contains(name);
	}

	private static boolean isGrantedAtInstall(String name, String packageName) {
		PackageParser.Package pkg = AtlLoadedAppManager.getPackageFromPackageName(packageName);
		if (pkg == null || !pkg.requestedPermissions.contains(name))
			return false;
		if (NORMAL_PERMISSIONS.contains(name))
			return true;
		for (PackageParser.Permission permission : pkg.permissions) {
			if (permission.info.name.equals(name))
				return (permission.info.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE) != PermissionInfo.PROTECTION_DANGEROUS;
		}
		return false;
	}

	private static void checkKnownPackage(String packageName) {
		if (AtlLoadedAppManager.getPackageFromPackageName(packageName) == null)
			throw new IllegalArgumentException("Unknown package: " + packageName);
	}

	private static PackageParser.Package[] permissionPackages() {
		return new PackageParser.Package[] {AtlLoadedApp.getPrimaryApplication().pkg, AtlLoadedApp.getSystemApplication().pkg};
	}

	private static PackageParser.Package knownPackage(String packageName) throws NameNotFoundException {
		PackageParser.Package pkg = AtlLoadedAppManager.getPackageFromPackageName(packageName);
		if (pkg == null)
			throw new NameNotFoundException(packageName);
		return pkg;
	}

	public List<PermissionGroupInfo> getAllPermissionGroups(int flags) {
		List<PermissionGroupInfo> result = new ArrayList<PermissionGroupInfo>();
		for (PackageParser.Package pkg : permissionPackages()) {
			for (PackageParser.PermissionGroup group : pkg.permissionGroups)
				result.add(new PermissionGroupInfo(PackageParser.generatePermissionGroupInfo(group, flags)));
		}
		return result;
	}

	/**
	 * Retrieve all of the information we know about a particular
	 * package/application.
	 *
	 * <p>Throws {@link NameNotFoundException} if an application with the given
	 * package name cannot be found on the system.
	 *
	 * @param packageName The full name (i.e. com.google.apps.contacts) of an
	 *                    application.
	 * @param flags Additional option flags. Use any combination of
	 * {@link #GET_META_DATA}, {@link #GET_SHARED_LIBRARY_FILES},
	 * {@link #GET_UNINSTALLED_PACKAGES} to modify the data returned.
	 *
	 * @return  {@link ApplicationInfo} Returns ApplicationInfo object containing
	 *         information about the package.
	 *         If flag GET_UNINSTALLED_PACKAGES is set and  if the package is not
	 *         found in the list of installed applications,
	 *         the application information is retrieved from the
	 *         list of uninstalled applications(which includes
	 *         installed applications as well as applications
	 *         with data directory ie applications which had been
	 *         deleted with {@code DONT_DELETE_DATA} flag set).
	 *
	 * @see #GET_META_DATA
	 * @see #GET_SHARED_LIBRARY_FILES
	 * @see #GET_UNINSTALLED_PACKAGES
	 */
	public ApplicationInfo getApplicationInfo(String packageName,
	                                          int flags) throws NameNotFoundException {
		PackageParser.Package pkg = AtlLoadedAppManager.getPackageFromPackageName(packageName);
		if (pkg != null) {
			return PackageParser.generateApplicationInfo(pkg, flags, new PackageUserState());
		}
		throw new NameNotFoundException(packageName);
	}

	/**
	 * Retrieve all of the information we know about a particular activity
	 * class.
	 *
	 * <p>Throws {@link NameNotFoundException} if an activity with the given
	 * class name cannot be found on the system.
	 *
	 * @param component The full component name (i.e.
	 * com.google.apps.contacts/com.google.apps.contacts.ContactsList) of an Activity
	 * class.
	 * @param flags Additional option flags. Use any combination of
	 * {@link #GET_META_DATA}, {@link #GET_SHARED_LIBRARY_FILES},
	 * to modify the data (in ApplicationInfo) returned.
	 *
	 * @return {@link ActivityInfo} containing information about the activity.
	 *
	 * @see #GET_INTENT_FILTERS
	 * @see #GET_META_DATA
	 * @see #GET_SHARED_LIBRARY_FILES
	 */
	public ActivityInfo getActivityInfo(ComponentName component,
	                                    int flags) throws NameNotFoundException {

		PackageInfo packageInfo = getPackageInfo(component.getPackageName(), GET_ACTIVITIES | flags & (GET_META_DATA | MATCH_DISABLED_COMPONENTS));
		for (ActivityInfo info : packageInfo.activities != null ? packageInfo.activities : new ActivityInfo[0]) {
			if (info.name.equals(component.getClassName())) {
				/* Breeze Weather tries to override the night mode setting, but we don't implement configuration overriding yet.
				 * AppCompatDelegateImpl.updateAppConfiguration() checks if the setting is correctly overridden and otherwise recreates the activity.
				 * To prevent infinite recreation, we set the CONFIG_UI_MODE flag, indicating that the activity can handle night mode change without recreation. */
				info.configChanges = ActivityInfo.CONFIG_UI_MODE;
				return info;
			}
		}
		throw new NameNotFoundException();
	}

	/**
	 * Retrieve all of the information we know about a particular receiver
	 * class.
	 *
	 * <p>Throws {@link NameNotFoundException} if a receiver with the given
	 * class name cannot be found on the system.
	 *
	 * @param component The full component name (i.e.
	 * com.google.apps.calendar/com.google.apps.calendar.CalendarAlarm) of a Receiver
	 * class.
	 * @param flags Additional option flags.  Use any combination of
	 * {@link #GET_META_DATA}, {@link #GET_SHARED_LIBRARY_FILES},
	 * to modify the data returned.
	 *
	 * @return {@link ActivityInfo} containing information about the receiver.
	 *
	 * @see #GET_INTENT_FILTERS
	 * @see #GET_META_DATA
	 * @see #GET_SHARED_LIBRARY_FILES
	 */
	public ActivityInfo getReceiverInfo(ComponentName component,
	                                    int flags) throws NameNotFoundException {
		PackageInfo packageInfo = getPackageInfo(component.getPackageName(), GET_RECEIVERS | flags & (GET_META_DATA | MATCH_DISABLED_COMPONENTS));
		if (packageInfo.receivers != null) {
			for (ActivityInfo info : packageInfo.receivers) {
				if (info.name.equals(component.getClassName()))
					return info;
			}
		}
		throw new NameNotFoundException(component.toString());
	}

	/**
	 * Retrieve all of the information we know about a particular service
	 * class.
	 *
	 * <p>Throws {@link NameNotFoundException} if a service with the given
	 * class name cannot be found on the system.
	 *
	 * @param component The full component name (i.e.
	 * com.google.apps.media/com.google.apps.media.BackgroundPlayback) of a Service
	 * class.
	 * @param flags Additional option flags.  Use any combination of
	 * {@link #GET_META_DATA}, {@link #GET_SHARED_LIBRARY_FILES},
	 * to modify the data returned.
	 *
	 * @return ServiceInfo containing information about the service.
	 *
	 * @see #GET_META_DATA
	 * @see #GET_SHARED_LIBRARY_FILES
	 */
	public ServiceInfo getServiceInfo(ComponentName component,
	                                  int flags) throws NameNotFoundException {
		for (PackageParser.Service s : knownPackage(component.getPackageName()).services) {
			if (s.className.equals(component.getClassName()) && s.isEnabled(flags))
				return PackageParser.generateServiceInfo(s, flags, new PackageUserState(), UserHandle.myUserId());
		}
		throw new NameNotFoundException(component.toString());
	}

	/**
	 * Retrieve all of the information we know about a particular content
	 * provider class.
	 *
	 * <p>Throws {@link NameNotFoundException} if a provider with the given
	 * class name cannot be found on the system.
	 *
	 * @param component The full component name (i.e.
	 * com.google.providers.media/com.google.providers.media.MediaProvider) of a
	 * ContentProvider class.
	 * @param flags Additional option flags.  Use any combination of
	 * {@link #GET_META_DATA}, {@link #GET_SHARED_LIBRARY_FILES},
	 * to modify the data returned.
	 *
	 * @return ProviderInfo containing information about the service.
	 * @throws Exception
	 *
	 * @see #GET_META_DATA
	 * @see #GET_SHARED_LIBRARY_FILES
	 */
	public ProviderInfo getProviderInfo(ComponentName component,
	                                    int flags) throws NameNotFoundException {
		for (PackageParser.Provider p : knownPackage(component.getPackageName()).providers) {
			if (p.className.equals(component.getClassName()) && p.isEnabled(flags))
				return PackageParser.generateProviderInfo(p, flags, new PackageUserState(), UserHandle.myUserId());
		}
		throw new NameNotFoundException(component.toString());
	}

	/**
	 * Return a List of all packages that are installed
	 * on the device.
	 *
	 * @param flags Additional option flags. Use any combination of
	 * {@link #GET_ACTIVITIES},
	 * {@link #GET_GIDS},
	 * {@link #GET_CONFIGURATIONS},
	 * {@link #GET_INSTRUMENTATION},
	 * {@link #GET_PERMISSIONS},
	 * {@link #GET_PROVIDERS},
	 * {@link #GET_RECEIVERS},
	 * {@link #GET_SERVICES},
	 * {@link #GET_SIGNATURES},
	 * {@link #GET_UNINSTALLED_PACKAGES} to modify the data returned.
	 *
	 * @return A List of PackageInfo objects, one for each package that is
	 *         installed on the device.  In the unlikely case of there being no
	 *         installed packages, an empty list is returned.
	 *         If flag GET_UNINSTALLED_PACKAGES is set, a list of all
	 *         applications including those deleted with {@code DONT_DELETE_DATA}
	 *         (partially installed apps with data directory) will be returned.
	 *
	 * @see #GET_ACTIVITIES
	 * @see #GET_GIDS
	 * @see #GET_CONFIGURATIONS
	 * @see #GET_INSTRUMENTATION
	 * @see #GET_PERMISSIONS
	 * @see #GET_PROVIDERS
	 * @see #GET_RECEIVERS
	 * @see #GET_SERVICES
	 * @see #GET_SIGNATURES
	 * @see #GET_UNINSTALLED_PACKAGES
	 */
	public List<PackageInfo> getInstalledPackages(int flags) {
		List<PackageInfo> ret = new ArrayList<PackageInfo>();
		ret.add(ownPackageInfo(flags));
		for (PackageParser.Package pkg : AtlTizenApps.packages()) {
			long time = installTime(pkg);
			ret.add(PackageParser.generatePackageInfo(pkg, new int[0], flags, time, time, new HashSet<>(), new PackageUserState()));
		}
		return ret;
	}

	/**
	 * Return a List of all installed packages that are currently
	 * holding any of the given permissions.
	 *
	 * @param flags Additional option flags. Use any combination of
	 * {@link #GET_ACTIVITIES},
	 * {@link #GET_GIDS},
	 * {@link #GET_CONFIGURATIONS},
	 * {@link #GET_INSTRUMENTATION},
	 * {@link #GET_PERMISSIONS},
	 * {@link #GET_PROVIDERS},
	 * {@link #GET_RECEIVERS},
	 * {@link #GET_SERVICES},
	 * {@link #GET_SIGNATURES},
	 * {@link #GET_UNINSTALLED_PACKAGES} to modify the data returned.
	 *
	 * @return Returns a List of PackageInfo objects, one for each installed
	 * application that is holding any of the permissions that were provided.
	 *
	 * @see #GET_ACTIVITIES
	 * @see #GET_GIDS
	 * @see #GET_CONFIGURATIONS
	 * @see #GET_INSTRUMENTATION
	 * @see #GET_PERMISSIONS
	 * @see #GET_PROVIDERS
	 * @see #GET_RECEIVERS
	 * @see #GET_SERVICES
	 * @see #GET_SIGNATURES
	 * @see #GET_UNINSTALLED_PACKAGES
	 */
	public List<PackageInfo> getPackagesHoldingPermissions(
	    String[] permissions, int flags) {
		List<PackageInfo> ret = new ArrayList<PackageInfo>();
		String packageName = AtlLoadedApp.getPrimaryApplication().pkg.packageName;
		ArrayList<String> requested = AtlLoadedApp.getPrimaryApplication().pkg.requestedPermissions;
		for (String permission : permissions) {
			if (requested.contains(permission) && checkPermission(permission, packageName) == PERMISSION_GRANTED) {
				ret.add(ownPackageInfo(flags));
				break;
			}
		}
		return ret;
	}

	/**
	 * Return a List of all packages that are installed on the device, for a specific user.
	 * Requesting a list of installed packages for another user
	 * will require the permission INTERACT_ACROSS_USERS_FULL.
	 * @param flags Additional option flags. Use any combination of
	 * {@link #GET_ACTIVITIES},
	 * {@link #GET_GIDS},
	 * {@link #GET_CONFIGURATIONS},
	 * {@link #GET_INSTRUMENTATION},
	 * {@link #GET_PERMISSIONS},
	 * {@link #GET_PROVIDERS},
	 * {@link #GET_RECEIVERS},
	 * {@link #GET_SERVICES},
	 * {@link #GET_SIGNATURES},
	 * {@link #GET_UNINSTALLED_PACKAGES} to modify the data returned.
	 * @param userId The user for whom the installed packages are to be listed
	 *
	 * @return A List of PackageInfo objects, one for each package that is
	 *         installed on the device.  In the unlikely case of there being no
	 *         installed packages, an empty list is returned.
	 *         If flag GET_UNINSTALLED_PACKAGES is set, a list of all
	 *         applications including those deleted with {@code DONT_DELETE_DATA}
	 *         (partially installed apps with data directory) will be returned.
	 *
	 * @see #GET_ACTIVITIES
	 * @see #GET_GIDS
	 * @see #GET_CONFIGURATIONS
	 * @see #GET_INSTRUMENTATION
	 * @see #GET_PERMISSIONS
	 * @see #GET_PROVIDERS
	 * @see #GET_RECEIVERS
	 * @see #GET_SERVICES
	 * @see #GET_SIGNATURES
	 * @see #GET_UNINSTALLED_PACKAGES
	 *
	 * @hide
	 */
	public List<PackageInfo> getInstalledPackages(int flags, int userId) {
		return getInstalledPackages(flags);
	}

	public boolean shouldShowRequestPermissionRationale(String permName) {
		return true;
	}

	/**
	 * Check whether a particular package has been granted a particular
	 * permission.
	 *
	 * @param permName The name of the permission you are checking for,
	 * @param pkgName The name of the package you are checking against.
	 *
	 * @return If the package has the permission, PERMISSION_GRANTED is
	 * returned.  If it does not have the permission, PERMISSION_DENIED
	 * is returned.
	 *
	 * @see #PERMISSION_GRANTED
	 * @see #PERMISSION_DENIED
	 */
	public int checkPermission(String permName, String pkgName) {
		if (permName == null)
			return PERMISSION_DENIED;
		if (permName.endsWith(".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"))
			return PERMISSION_GRANTED;

		switch (permName) {
			// TODO: we shouldn't just automatically grant these once we have bubblewrap set up
			// for now, the app can access anything it wants, so no point telling it otherwise
			case "android.permission.WRITE_EXTERNAL_STORAGE":
			case "android.permission.READ_EXTERNAL_STORAGE":
			case "com.google.android.c2dm.permission.SEND":
				return PERMISSION_GRANTED;
			case "android.permission.ACCESS_NETWORK_STATE":
			case "android.permission.ACCESS_WIFI_STATE":
			case "android.permission.INTERNET":
			case "android.permission.WAKE_LOCK":
			case "android.permission.FOREGROUND_SERVICE":
			case "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK":
			case "android.permission.RECEIVE_BOOT_COMPLETED":
			case "android.permission.VIBRATE":
			case "android.permission.POST_NOTIFICATIONS":
			case "com.android.providers.tv.permission.READ_EPG_DATA":
			case "com.android.providers.tv.permission.WRITE_EPG_DATA":
			case "android.permission.REQUEST_INSTALL_PACKAGES":
			case "android.permission.REQUEST_DELETE_PACKAGES":
				return PERMISSION_GRANTED;
			// With it, TvProvider gives the searchable rows of all apps, so only an app that asks for it gets it, as on Android.
			case "android.permission.READ_TV_LISTINGS":
				return isRequested(permName, pkgName) ? PERMISSION_GRANTED : PERMISSION_DENIED;
			// Android gives these only to system apps.
			case "android.permission.INTERACT_ACROSS_USERS":
			case "android.permission.INTERACT_ACROSS_USERS_FULL":
				return PERMISSION_DENIED;
			// only tell the app that it can access location if it *actually* can
			// (until we find apps that refuse to launch without being lied to anyway)
			case "android.permission.ACCESS_FINE_LOCATION":
			case "android.permission.ACCESS_COARSE_LOCATION":
				if (System.getenv("ATL_UGLY_ENABLE_LOCATION") != null)
					return PERMISSION_GRANTED;
				else
					return PERMISSION_DENIED;
			case "android.permission.RECORD_AUDIO":
				if (System.getenv("ATL_UGLY_ENABLE_MICROPHONE") != null)
					return PERMISSION_GRANTED;
				else
					return PERMISSION_DENIED;
			default:
				return isGrantedAtInstall(permName, pkgName) ? PERMISSION_GRANTED : PERMISSION_DENIED;
		}
	}

	/**
	 * Add a new dynamic permission to the system.  For this to work, your
	 * package must have defined a permission tree through the
	 * {@link android.R.styleable#AndroidManifestPermissionTree
	 * &lt;permission-tree&gt;} tag in its manifest.  A package can only add
	 * permissions to trees that were defined by either its own package or
	 * another with the same user id; a permission is in a tree if it
	 * matches the name of the permission tree + ".": for example,
	 * "com.foo.bar" is a member of the permission tree "com.foo".
	 *
	 * <p>It is good to make your permission tree name descriptive, because you
	 * are taking possession of that entire set of permission names.  Thus, it
	 * must be under a domain you control, with a suffix that will not match
	 * any normal permissions that may be declared in any applications that
	 * are part of that domain.
	 *
	 * <p>New permissions must be added before
	 * any .apks are installed that use those permissions.  Permissions you
	 * add through this method are remembered across reboots of the device.
	 * If the given permission already exists, the info you supply here
	 * will be used to update it.
	 *
	 * @param info Description of the permission to be added.
	 *
	 * @return Returns true if a new permission was created, false if an
	 * existing one was updated.
	 *
	 * @throws SecurityException if you are not allowed to add the
	 * given permission name.
	 *
	 * @see #removePermission(String)
	 */
	public boolean addPermission(PermissionInfo info) {
		return false;
	}

	/**
	 * Like {@link #addPermission(PermissionInfo)} but asynchronously
	 * persists the package manager state after returning from the call,
	 * allowing it to return quicker and batch a series of adds at the
	 * expense of no guarantee the added permission will be retained if
	 * the device is rebooted before it is written.
	 */
	public boolean addPermissionAsync(PermissionInfo info) {
		return false;
	}

	/**
	 * Removes a permission that was previously added with
	 * {@link #addPermission(PermissionInfo)}.  The same ownership rules apply
	 * -- you are only allowed to remove permissions that you are allowed
	 * to add.
	 *
	 * @param name The name of the permission to remove.
	 *
	 * @throws SecurityException if you are not allowed to remove the
	 * given permission name.
	 *
	 * @see #addPermission(PermissionInfo)
	 */
	public void removePermission(String name) {
		return;
	}

	/**
	 * Returns an {@link Intent} suitable for passing to {@code startActivityForResult}
	 * which prompts the user to grant {@code permissions} to this application.
	 * @hide
	 *
	 * @throws NullPointerException if {@code permissions} is {@code null}.
	 * @throws IllegalArgumentException if {@code permissions} contains {@code null}.
	 */
	public Intent buildPermissionRequestIntent(String... permissions) {
		if (permissions == null) {
			throw new NullPointerException("permissions cannot be null");
		}
		for (String permission : permissions) {
			if (permission == null) {
				throw new IllegalArgumentException("permissions cannot contain null");
			}
		}

		Intent i = new Intent(ACTION_REQUEST_PERMISSION);
		// FIXME
		//        i.putExtra(EXTRA_REQUEST_PERMISSION_PERMISSION_LIST, permissions);
		//        i.setPackage("com.android.packageinstaller");
		return i;
	}

	/**
	 * Grant a permission to an application which the application does not
	 * already have.  The permission must have been requested by the application,
	 * but as an optional permission.  If the application is not allowed to
	 * hold the permission, a SecurityException is thrown.
	 * @hide
	 *
	 * @param packageName The name of the package that the permission will be
	 * granted to.
	 * @param permissionName The name of the permission.
	 */
	public void grantPermission(String packageName, String permissionName) {
		return;
	}

	/**
	 * Revoke a permission that was previously granted by {@link #grantPermission}.
	 * @hide
	 *
	 * @param packageName The name of the package that the permission will be
	 * granted to.
	 * @param permissionName The name of the permission.
	 */
	public void revokePermission(String packageName, String permissionName) {
		return;
	}

	/**
	 * Compare the signatures of two packages to determine if the same
	 * signature appears in both of them.  If they do contain the same
	 * signature, then they are allowed special privileges when working
	 * with each other: they can share the same user-id, run instrumentation
	 * against each other, etc.
	 *
	 * @param pkg1 First package name whose signature will be compared.
	 * @param pkg2 Second package name whose signature will be compared.
	 *
	 * @return Returns an integer indicating whether all signatures on the
	 * two packages match. The value is >= 0 ({@link #SIGNATURE_MATCH}) if
	 * all signatures match or < 0 if there is not a match ({@link
	 * #SIGNATURE_NO_MATCH} or {@link #SIGNATURE_UNKNOWN_PACKAGE}).
	 *
	 * @see #checkSignatures(int, int)
	 * @see #SIGNATURE_MATCH
	 * @see #SIGNATURE_NO_MATCH
	 * @see #SIGNATURE_UNKNOWN_PACKAGE
	 */
	public int checkSignatures(String pkg1, String pkg2) {
		PackageParser.Package first = AtlLoadedAppManager.getPackageFromPackageName(pkg1);
		PackageParser.Package second = AtlLoadedAppManager.getPackageFromPackageName(pkg2);
		return first == null || second == null ? SIGNATURE_UNKNOWN_PACKAGE : first.compareSigners(second);
	}

	/**
	 * Like {@link #checkSignatures(String, String)}, but takes UIDs of
	 * the two packages to be checked.  This can be useful, for example,
	 * when doing the check in an IPC, where the UID is the only identity
	 * available.  It is functionally identical to determining the package
	 * associated with the UIDs and checking their signatures.
	 *
	 * @param uid1 First UID whose signature will be compared.
	 * @param uid2 Second UID whose signature will be compared.
	 *
	 * @return Returns an integer indicating whether all signatures on the
	 * two packages match. The value is >= 0 ({@link #SIGNATURE_MATCH}) if
	 * all signatures match or < 0 if there is not a match ({@link
	 * #SIGNATURE_NO_MATCH} or {@link #SIGNATURE_UNKNOWN_PACKAGE}).
	 *
	 * @see #checkSignatures(String, String)
	 * @see #SIGNATURE_MATCH
	 * @see #SIGNATURE_NO_MATCH
	 * @see #SIGNATURE_UNKNOWN_PACKAGE
	 */
	public int checkSignatures(int uid1, int uid2) {
		int own = AtlLoadedApp.getPrimaryApplication().pkg.applicationInfo.uid;
		return uid1 == own && uid2 == own ? SIGNATURE_MATCH : SIGNATURE_UNKNOWN_PACKAGE;
	}

	/**
	 * Retrieve the names of all packages that are associated with a particular
	 * user id.  In most cases, this will be a single package name, the package
	 * that has been assigned that user id.  Where there are multiple packages
	 * sharing the same user id through the "sharedUserId" mechanism, all
	 * packages with that id will be returned.
	 *
	 * @param uid The user id for which you would like to retrieve the
	 * associated packages.
	 *
	 * @return Returns an array of one or more packages assigned to the user
	 * id, or null if there are no known packages with the given id.
	 */
	public String[] getPackagesForUid(int uid) {
		AtlLoadedApp app = AtlLoadedApp.getPrimaryApplication();
		return uid == app.pkg.applicationInfo.uid ? new String[] {app.pkg.packageName} : null;
	}

	/**
	 * Retrieve the official name associated with a user id.  This name is
	 * guaranteed to never change, though it is possibly for the underlying
	 * user id to be changed.  That is, if you are storing information about
	 * user ids in persistent storage, you should use the string returned
	 * by this function instead of the raw user-id.
	 *
	 * @param uid The user id for which you would like to retrieve a name.
	 * @return Returns a unique name for the given user id, or null if the
	 * user id is not currently assigned.
	 */
	public String getNameForUid(int uid) {
		AtlLoadedApp app = AtlLoadedApp.getPrimaryApplication();
		return uid == app.pkg.applicationInfo.uid ? app.pkg.packageName : null;
	}

	public String[] getNamesForUids(int[] uids) {
		if (uids == null || uids.length == 0)
			return null;
		String[] names = new String[uids.length];
		for (int i = 0; i < uids.length; i++)
			names[i] = getNameForUid(uids[i]);
		return names;
	}

	/**
	 * Return the user id associated with a shared user name. Multiple
	 * applications can specify a shared user name in their manifest and thus
	 * end up using a common uid. This might be used for new applications
	 * that use an existing shared user name and need to know the uid of the
	 * shared user.
	 *
	 * @param sharedUserName The shared user name whose uid is to be retrieved.
	 * @return Returns the uid associated with the shared user, or  NameNotFoundException
	 * if the shared user name is not being used by any installed packages
	 * @hide
	 */
	public int getUidForSharedUser(String sharedUserName)
	    throws NameNotFoundException {
		return 1000;
	}

	/**
	 * Return a List of all application packages that are installed on the
	 * device. If flag GET_UNINSTALLED_PACKAGES has been set, a list of all
	 * applications including those deleted with {@code DONT_DELETE_DATA} (partially
	 * installed apps with data directory) will be returned.
	 *
	 * @param flags Additional option flags. Use any combination of
	 * {@link #GET_META_DATA}, {@link #GET_SHARED_LIBRARY_FILES},
	 * {@link #GET_UNINSTALLED_PACKAGES} to modify the data returned.
	 *
	 * @return Returns a List of ApplicationInfo objects, one for each application that
	 *         is installed on the device.  In the unlikely case of there being
	 *         no installed applications, an empty list is returned.
	 *         If flag GET_UNINSTALLED_PACKAGES is set, a list of all
	 *         applications including those deleted with {@code DONT_DELETE_DATA}
	 *         (partially installed apps with data directory) will be returned.
	 *
	 * @see #GET_META_DATA
	 * @see #GET_SHARED_LIBRARY_FILES
	 * @see #GET_UNINSTALLED_PACKAGES
	 */
	public List<ApplicationInfo> getInstalledApplications(int flags) {
		List<ApplicationInfo> ret = new ArrayList<ApplicationInfo>();
		ret.add(PackageParser.generateApplicationInfo(AtlLoadedApp.getPrimaryApplication().pkg, flags, new PackageUserState()));
		for (PackageParser.Package pkg : AtlTizenApps.packages())
			ret.add(PackageParser.generateApplicationInfo(pkg, flags, new PackageUserState()));
		return ret;
	}

	/**
	 * Gets whether this application is an instant app.
	 *
	 * @return Whether caller is an instant app.
	 */
	public boolean isInstantApp() {
		return false;
	}

	/**
	 * Gets whether the given package is an instant app.
	 *
	 * @param packageName The package to check
	 * @return Whether the given package is an instant app.
	 */
	public boolean isInstantApp(@NonNull String packageName) {
		return false;
	}

	public static final String PROPERTY_MEDIA_CAPABILITIES = "android.media.PROPERTY_MEDIA_CAPABILITIES";
	public static final int TYPE_UNKNOWN = 0;
	public static final int TYPE_ACTIVITY = 1;
	public static final int TYPE_RECEIVER = 2;
	public static final int TYPE_SERVICE = 3;
	public static final int TYPE_PROVIDER = 4;
	public static final int TYPE_APPLICATION = 5;
	public static final int MATCH_ALL = 0x00020000;
	public static final int MATCH_FACTORY_ONLY = 0x00200000;
	public static final int MATCH_ANY_USER = 0x00400000;
	public static final int MATCH_KNOWN_PACKAGES = PackageManager.MATCH_UNINSTALLED_PACKAGES | MATCH_ANY_USER;
	public static final int MATCH_INSTANT = 0x00800000;
	public static final int MATCH_VISIBLE_TO_INSTANT_APP_ONLY = 0x01000000;
	public static final int MATCH_EXPLICITLY_VISIBLE_ONLY = 0x02000000;
	public static final int MATCH_STATIC_SHARED_LIBRARIES = 0x04000000;
	public static final int MATCH_APEX = 0x40000000;
	public static final int SKIP_CURRENT_PROFILE = 0x00000002;
	public static final int ONLY_IF_NO_MATCH_FOUND = 0x00000004;
	public static final int MODULE_APEX_NAME = 0x00000001;
	public static final int SYNCHRONOUS = 0x00000002;
	public static final int UNINSTALL_REASON_UNKNOWN = 0;
	public static final int UNINSTALL_REASON_USER_TYPE = 1;
	public static final int NO_NATIVE_LIBRARIES = -114;
	public static final int MOVE_FAILED_DEVICE_ADMIN = -8;
	public static final int MOVE_FAILED_3RD_PARTY_NOT_ALLOWED_ON_INTERNAL = -9;
	public static final int MOVE_FAILED_LOCKED_USER = -10;
	public static final String EXTRA_MOVE_ID = "android.content.pm.extra.MOVE_ID";
	public static final int INTENT_FILTER_VERIFICATION_SUCCESS = 1;
	public static final int INTENT_FILTER_VERIFICATION_FAILURE = -1;
	public static final int INTENT_FILTER_DOMAIN_VERIFICATION_STATUS_UNDEFINED = 0;
	public static final int INTENT_FILTER_DOMAIN_VERIFICATION_STATUS_ASK = 1;
	public static final int INTENT_FILTER_DOMAIN_VERIFICATION_STATUS_ALWAYS = 2;
	public static final int INTENT_FILTER_DOMAIN_VERIFICATION_STATUS_NEVER = 3;
	public static final int INTENT_FILTER_DOMAIN_VERIFICATION_STATUS_ALWAYS_ASK = 4;
	public static final String FEATURE_AUDIO_PRO = "android.hardware.audio.pro";
	public static final String FEATURE_CAMERA_EXTERNAL = "android.hardware.camera.external";
	public static final String FEATURE_CAMERA_LEVEL_FULL = "android.hardware.camera.level.full";
	public static final String FEATURE_CAMERA_CAPABILITY_MANUAL_SENSOR = "android.hardware.camera.capability.manual_sensor";
	public static final String FEATURE_CAMERA_CAPABILITY_MANUAL_POST_PROCESSING = "android.hardware.camera.capability.manual_post_processing";
	public static final String FEATURE_CAMERA_CAPABILITY_RAW = "android.hardware.camera.capability.raw";
	public static final String FEATURE_CAMERA_AR = "android.hardware.camera.ar";
	public static final String FEATURE_CAMERA_CONCURRENT = "android.hardware.camera.concurrent";
	public static final String FEATURE_CONTEXT_HUB = "android.hardware.context_hub";
	public static final String FEATURE_CTS = "android.software.cts";
	public static final String FEATURE_IDENTITY_CREDENTIAL_HARDWARE = "android.hardware.identity_credential";
	public static final String FEATURE_IDENTITY_CREDENTIAL_HARDWARE_DIRECT_ACCESS = "android.hardware.identity_credential_direct_access";
	public static final String FEATURE_RAM_LOW = "android.hardware.ram.low";
	public static final String FEATURE_RAM_NORMAL = "android.hardware.ram.normal";
	public static final String FEATURE_NFC_HOST_CARD_EMULATION_NFCF = "android.hardware.nfc.hcef";
	public static final String FEATURE_NFC_OFF_HOST_CARD_EMULATION_UICC = "android.hardware.nfc.uicc";
	public static final String FEATURE_NFC_OFF_HOST_CARD_EMULATION_ESE = "android.hardware.nfc.ese";
	public static final String FEATURE_NFC_BEAM = "android.sofware.nfc.beam";
	public static final String FEATURE_NFC_ANY = "android.hardware.nfc.any";
	public static final String FEATURE_SE_OMAPI_UICC = "android.hardware.se.omapi.uicc";
	public static final String FEATURE_SE_OMAPI_ESE = "android.hardware.se.omapi.ese";
	public static final String FEATURE_SE_OMAPI_SD = "android.hardware.se.omapi.sd";
	public static final String FEATURE_SECURITY_MODEL_COMPATIBLE = "android.hardware.security.model.compatible";
	public static final String FEATURE_OPENGLES_EXTENSION_PACK = "android.hardware.opengles.aep";
	public static final String FEATURE_VULKAN_HARDWARE_LEVEL = "android.hardware.vulkan.level";
	public static final String FEATURE_VULKAN_HARDWARE_COMPUTE = "android.hardware.vulkan.compute";
	public static final String FEATURE_VULKAN_HARDWARE_VERSION = "android.hardware.vulkan.version";
	public static final String FEATURE_VULKAN_DEQP_LEVEL = "android.software.vulkan.deqp.level";
	public static final String FEATURE_OPENGLES_DEQP_LEVEL = "android.software.opengles.deqp.level";
	public static final String FEATURE_BROADCAST_RADIO = "android.hardware.broadcastradio";
	public static final String FEATURE_SECURE_LOCK_SCREEN = "android.software.secure_lock_screen";
	public static final String FEATURE_SENSOR_HEART_RATE = "android.hardware.sensor.heartrate";
	public static final String FEATURE_SENSOR_HEART_RATE_ECG = "android.hardware.sensor.heartrate.ecg";
	public static final String FEATURE_SENSOR_RELATIVE_HUMIDITY = "android.hardware.sensor.relative_humidity";
	public static final String FEATURE_SENSOR_AMBIENT_TEMPERATURE = "android.hardware.sensor.ambient_temperature";
	public static final String FEATURE_SENSOR_HINGE_ANGLE = "android.hardware.sensor.hinge_angle";
	public static final String FEATURE_HIFI_SENSORS = "android.hardware.sensor.hifi_sensors";
	public static final String FEATURE_ASSIST_GESTURE = "android.hardware.sensor.assist";
	public static final String FEATURE_TELEPHONY_CARRIERLOCK = "android.hardware.telephony.carrierlock";
	public static final String FEATURE_TELEPHONY_EUICC = "android.hardware.telephony.euicc";
	public static final String FEATURE_TELEPHONY_MBMS = "android.hardware.telephony.mbms";
	public static final String FEATURE_TELEPHONY_IMS = "android.hardware.telephony.ims";
	public static final String FEATURE_TELEPHONY_IMS_SINGLE_REGISTRATION = "android.hardware.telephony.ims.singlereg";
	public static final String FEATURE_UWB = "android.hardware.uwb";
	public static final String FEATURE_CONNECTION_SERVICE = "android.software.connectionservice";
	public static final String FEATURE_FACE = "android.hardware.biometrics.face";
	public static final String FEATURE_IRIS = "android.hardware.biometrics.iris";
	public static final String FEATURE_CANT_SAVE_STATE = "android.software.cant_save_state";
	public static final String FEATURE_VOICE_RECOGNIZERS = "android.software.voice_recognizers";
	public static final String FEATURE_WIFI_AWARE = "android.hardware.wifi.aware";
	public static final String FEATURE_WIFI_PASSPOINT = "android.hardware.wifi.passpoint";
	public static final String FEATURE_WIFI_RTT = "android.hardware.wifi.rtt";
	public static final String FEATURE_LOWPAN = "android.hardware.lowpan";
	public static final String FEATURE_EMBEDDED = "android.hardware.type.embedded";
	public static final String FEATURE_PC = "android.hardware.type.pc";
	public static final String FEATURE_PRINTING = "android.software.print";
	public static final String FEATURE_COMPANION_DEVICE_SETUP = "android.software.companion_device_setup";
	public static final String FEATURE_BACKUP = "android.software.backup";
	public static final String FEATURE_FREEFORM_WINDOW_MANAGEMENT = "android.software.freeform_window_management";
	public static final String FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS = "android.software.activities_on_secondary_displays";
	public static final String FEATURE_MANAGED_USERS = "android.software.managed_users";
	public static final String FEATURE_MANAGED_PROFILES = "android.software.managed_users";
	public static final String FEATURE_VERIFIED_BOOT = "android.software.verified_boot";
	public static final String FEATURE_SECURELY_REMOVES_USERS = "android.software.securely_removes_users";
	public static final String FEATURE_FILE_BASED_ENCRYPTION = "android.software.file_based_encryption";
	public static final String FEATURE_ADOPTABLE_STORAGE = "android.software.adoptable_storage";
	public static final String FEATURE_MIDI = "android.software.midi";
	public static final String FEATURE_VR_MODE = "android.software.vr.mode";
	public static final String FEATURE_VR_MODE_HIGH_PERFORMANCE = "android.hardware.vr.high_performance";
	public static final String FEATURE_VR_HEADTRACKING = "android.hardware.vr.headtracking";
	public static final String FEATURE_HARDWARE_KEYSTORE = "android.hardware.hardware_keystore";
	public static final String FEATURE_STRONGBOX_KEYSTORE = "android.hardware.strongbox_keystore";
	public static final String FEATURE_SLICES_DISABLED = "android.software.slices_disabled";
	public static final String FEATURE_DEVICE_UNIQUE_ATTESTATION = "android.hardware.device_unique_attestation";
	public static final String FEATURE_DEVICE_ID_ATTESTATION = "android.software.device_id_attestation";
	public static final String FEATURE_IPSEC_TUNNELS = "android.software.ipsec_tunnels";
	public static final String FEATURE_CONTROLS = "android.software.controls";
	public static final String FEATURE_REBOOT_ESCROW = "android.hardware.reboot_escrow";
	public static final String FEATURE_INCREMENTAL_DELIVERY = "android.software.incremental_delivery";
	public static final String FEATURE_TUNER = "android.hardware.tv.tuner";
	public static final String FEATURE_APP_ENUMERATION = "android.software.app_enumeration";
	public static final String FEATURE_KEYSTORE_SINGLE_USE_KEY = "android.hardware.keystore.single_use_key";
	public static final String FEATURE_KEYSTORE_LIMITED_USE_KEY = "android.hardware.keystore.limited_use_key";
	public static final String EXTRA_VERIFICATION_LONG_VERSION_CODE = "android.content.pm.extra.VERIFICATION_LONG_VERSION_CODE";
	public static final String EXTRA_VERIFICATION_ROOT_HASH = "android.content.pm.extra.EXTRA_VERIFICATION_ROOT_HASH";
	public static final String EXTRA_INTENT_FILTER_VERIFICATION_ID = "android.content.pm.extra.INTENT_FILTER_VERIFICATION_ID";
	public static final String EXTRA_INTENT_FILTER_VERIFICATION_URI_SCHEME = "android.content.pm.extra.INTENT_FILTER_VERIFICATION_URI_SCHEME";
	public static final String EXTRA_INTENT_FILTER_VERIFICATION_HOSTS = "android.content.pm.extra.INTENT_FILTER_VERIFICATION_HOSTS";
	public static final String EXTRA_INTENT_FILTER_VERIFICATION_PACKAGE_NAME = "android.content.pm.extra.INTENT_FILTER_VERIFICATION_PACKAGE_NAME";
	public static final String ACTION_REQUEST_PERMISSIONS = "android.content.pm.action.REQUEST_PERMISSIONS";
	public static final String EXTRA_REQUEST_PERMISSIONS_NAMES = "android.content.pm.extra.REQUEST_PERMISSIONS_NAMES";
	public static final String EXTRA_REQUEST_PERMISSIONS_RESULTS = "android.content.pm.extra.REQUEST_PERMISSIONS_RESULTS";
	public static final String EXTRA_FAILURE_EXISTING_PACKAGE = "android.content.pm.extra.FAILURE_EXISTING_PACKAGE";
	public static final String EXTRA_FAILURE_EXISTING_PERMISSION = "android.content.pm.extra.FAILURE_EXISTING_PERMISSION";
	public static final int FLAG_PERMISSION_USER_SET = 1 << 0;
	public static final int FLAG_PERMISSION_USER_FIXED = 1 << 1;
	public static final int FLAG_PERMISSION_POLICY_FIXED = 1 << 2;
	public static final int FLAG_PERMISSION_REVOKE_ON_UPGRADE = 1 << 3;
	public static final int FLAG_PERMISSION_SYSTEM_FIXED = 1 << 4;
	public static final int FLAG_PERMISSION_GRANTED_BY_DEFAULT = 1 << 5;
	public static final int FLAG_PERMISSION_REVIEW_REQUIRED = 1 << 6;
	public static final int FLAG_PERMISSION_REVOKE_WHEN_REQUESTED = 1 << 7;
	public static final int FLAG_PERMISSION_USER_SENSITIVE_WHEN_GRANTED = 1 << 8;
	public static final int FLAG_PERMISSION_USER_SENSITIVE_WHEN_DENIED = 1 << 9;
	public static final int FLAG_PERMISSION_RESTRICTION_INSTALLER_EXEMPT = 1 << 11;
	public static final int FLAG_PERMISSION_RESTRICTION_SYSTEM_EXEMPT = 1 << 12;
	public static final int FLAG_PERMISSION_RESTRICTION_UPGRADE_EXEMPT = 1 << 13;
	public static final int FLAG_PERMISSION_APPLY_RESTRICTION = 1 << 14;
	public static final int FLAG_PERMISSION_GRANTED_BY_ROLE = 1 << 15;
	public static final int FLAG_PERMISSION_REVOKED_COMPAT = FLAG_PERMISSION_REVOKE_ON_UPGRADE;
	public static final int FLAG_PERMISSION_ONE_TIME = 1 << 16;
	public static final int FLAG_PERMISSION_AUTO_REVOKED = 1 << 17;
	public static final int FLAG_PERMISSION_SELECTED_LOCATION_ACCURACY = 1 << 19;
	public static final int FLAGS_PERMISSION_RESERVED_PERMISSION_CONTROLLER = 1 << 28 | 1 << 29 | 1 << 30 | 1 << 31;
	public static final int FLAGS_PERMISSION_RESTRICTION_ANY_EXEMPT = FLAG_PERMISSION_RESTRICTION_INSTALLER_EXEMPT | FLAG_PERMISSION_RESTRICTION_SYSTEM_EXEMPT | FLAG_PERMISSION_RESTRICTION_UPGRADE_EXEMPT;
	public static final int MASK_PERMISSION_FLAGS = 0xFF;
	public static final int MASK_PERMISSION_FLAGS_ALL = FLAG_PERMISSION_USER_SET | FLAG_PERMISSION_USER_FIXED | FLAG_PERMISSION_POLICY_FIXED | FLAG_PERMISSION_REVOKE_ON_UPGRADE | FLAG_PERMISSION_SYSTEM_FIXED | FLAG_PERMISSION_GRANTED_BY_DEFAULT | FLAG_PERMISSION_REVIEW_REQUIRED | FLAG_PERMISSION_REVOKE_WHEN_REQUESTED | FLAG_PERMISSION_USER_SENSITIVE_WHEN_GRANTED | FLAG_PERMISSION_USER_SENSITIVE_WHEN_DENIED | FLAG_PERMISSION_RESTRICTION_INSTALLER_EXEMPT | FLAG_PERMISSION_RESTRICTION_SYSTEM_EXEMPT | FLAG_PERMISSION_RESTRICTION_UPGRADE_EXEMPT | FLAG_PERMISSION_APPLY_RESTRICTION | FLAG_PERMISSION_GRANTED_BY_ROLE | FLAG_PERMISSION_REVOKED_COMPAT | FLAG_PERMISSION_ONE_TIME | FLAG_PERMISSION_AUTO_REVOKED;
	public static final int FLAG_PERMISSION_WHITELIST_SYSTEM = 1 << 0;
	public static final int FLAG_PERMISSION_WHITELIST_INSTALLER = 1 << 1;
	public static final int FLAG_PERMISSION_WHITELIST_UPGRADE = 1 << 2;
	public static final String SYSTEM_SHARED_LIBRARY_SERVICES = "android.ext.services";
	public static final String SYSTEM_SHARED_LIBRARY_SHARED = "android.ext.shared";
	public static final int NOTIFY_PACKAGE_USE_ACTIVITY = 0;
	public static final int NOTIFY_PACKAGE_USE_SERVICE = 1;
	public static final int NOTIFY_PACKAGE_USE_FOREGROUND_SERVICE = 2;
	public static final int NOTIFY_PACKAGE_USE_BROADCAST_RECEIVER = 3;
	public static final int NOTIFY_PACKAGE_USE_CONTENT_PROVIDER = 4;
	public static final int NOTIFY_PACKAGE_USE_BACKUP = 5;
	public static final int NOTIFY_PACKAGE_USE_CROSS_PACKAGE = 6;
	public static final int NOTIFY_PACKAGE_USE_INSTRUMENTATION = 7;
	public static final int NOTIFY_PACKAGE_USE_REASONS_COUNT = 8;
	public static final int SYSTEM_APP_STATE_HIDDEN_UNTIL_INSTALLED_HIDDEN = 0;
	public static final int SYSTEM_APP_STATE_HIDDEN_UNTIL_INSTALLED_VISIBLE = 1;
	public static final int SYSTEM_APP_STATE_INSTALLED = 2;
	public static final int SYSTEM_APP_STATE_UNINSTALLED = 3;
	public static final String PROPERTY_ALLOW_ADB_BACKUP = "android.backup.ALLOW_ADB_BACKUP";
	public static final int RESTRICTION_NONE = 0x0;
	public static final int RESTRICTION_HIDE_FROM_SUGGESTIONS = 0x00000001;
	public static final int RESTRICTION_HIDE_NOTIFICATIONS = 0x00000002;

	/**
	 * Get a list of shared libraries that are available on the
	 * system.
	 *
	 * @return An array of shared library names that are
	 * available on the system, or an empty array if none are installed.
	 *
	 */
	public String[] getSystemSharedLibraryNames() {
		return new String[0];
	}

	// No app or system library here is a shared library that other apps can use.
	public List<SharedLibraryInfo> getSharedLibraries(int flags) {
		return new ArrayList<>();
	}

	/**
	 * Get a list of features that are available on the
	 * system.
	 *
	 * @return An array of FeatureInfo classes describing the features
	 * that are available on the system, or null if there are none(!!).
	 */
	public FeatureInfo[] getSystemAvailableFeatures() {
		java.util.ArrayList<FeatureInfo> list = new java.util.ArrayList<>();
		for (String name : systemFeatures()) {
			FeatureInfo info = new FeatureInfo();
			info.name = name;
			list.add(info);
		}
		FeatureInfo gles = new FeatureInfo();
		gles.reqGlEsVersion = android.os.SystemProperties.getInt("ro.opengles.version", 0x20000);
		list.add(gles);
		return list.toArray(new FeatureInfo[0]);
	}

	private static java.util.Set<String> sSystemFeatures;

	/* The features of an Android TV device. The hardware features come from the Tizen feature keys. */
	private static synchronized java.util.Set<String> systemFeatures() {
		if (sSystemFeatures != null)
			return sSystemFeatures;
		java.util.HashSet<String> features = new java.util.HashSet<>();
		features.add(FEATURE_WEBVIEW);
		features.add(FEATURE_SCREEN_LANDSCAPE);
		features.add(FEATURE_AUDIO_OUTPUT);
		// the host reads the gamepads of the TV seat
		features.add(FEATURE_GAMEPAD);
		// the TV has USB host ports, but the Tizen feature key is false
		features.add(FEATURE_USB_HOST);
		features.add(android.app.ActivityManager.isLowRamDeviceStatic() ? FEATURE_RAM_LOW : FEATURE_RAM_NORMAL);
		if (System.getenv("ATL_IS_TELEVISION") != null) {
			features.add(FEATURE_LEANBACK);
			features.add(FEATURE_LEANBACK_ONLY);
			features.add(FEATURE_TELEVISION);
			features.add(FEATURE_LIVE_TV);
		}
		if (System.getenv("ATL_IS_AUTOMOTIVE") != null)
			features.add(FEATURE_AUTOMOTIVE);
		if (System.getenv("ATL_IS_WATCH") != null)
			features.add(FEATURE_WATCH);
		String[][] tizen = {
			{FEATURE_WIFI, "http://tizen.org/feature/network.wifi"},
			{FEATURE_WIFI_DIRECT, "http://tizen.org/feature/network.wifi.direct"},
			{FEATURE_ETHERNET, "http://tizen.org/feature/network.ethernet"},
			{FEATURE_BLUETOOTH, "http://tizen.org/feature/network.bluetooth"},
			{FEATURE_BLUETOOTH_LE, "http://tizen.org/feature/network.bluetooth.le"},
			{FEATURE_MICROPHONE, "http://tizen.org/feature/microphone"},
			{FEATURE_CAMERA_ANY, "http://tizen.org/feature/camera"},
		};
		for (String[] entry : tizen) {
			if (android.os.SystemProperties.tizenFeature(entry[1]))
				features.add(entry[0]);
		}
		sSystemFeatures = features;
		return features;
	}

	/**
	 * Check whether the given feature name is one of the available
	 * features as returned by {@link #getSystemAvailableFeatures()}.
	 *
	 * @return Returns true if the devices supports the feature, else
	 * false.
	 */
	public boolean hasSystemFeature(String name) {
		return systemFeatures().contains(name);
	}

	public boolean hasSystemFeature(String name, int version) {
		return hasSystemFeature(name);
	}

	/**
	 * Determine the best action to perform for a given Intent.  This is how
	 * {@link Intent#resolveActivity} finds an activity if a class has not
	 * been explicitly specified.
	 *
	 * <p><em>Note:</em> if using an implicit Intent (without an explicit ComponentName
	 * specified), be sure to consider whether to set the {@link #MATCH_DEFAULT_ONLY}
	 * only flag.  You need to do so to resolve the activity in the same way
	 * that {@link android.content.Context#startActivity(Intent)} and
	 * {@link android.content.Intent#resolveActivity(PackageManager)
	 * Intent.resolveActivity(PackageManager)} do.</p>
	 *
	 * @param intent An intent containing all of the desired specification
	 *               (action, data, type, category, and/or component).
	 * @param flags Additional option flags.  The most important is
	 * {@link #MATCH_DEFAULT_ONLY}, to limit the resolution to only
	 * those activities that support the {@link android.content.Intent#CATEGORY_DEFAULT}.
	 *
	 * @return Returns a ResolveInfo containing the final activity intent that
	 *         was determined to be the best action.  Returns null if no
	 *         matching activity was found. If multiple matching activities are
	 *         found and there is no default set, returns a ResolveInfo
	 *         containing something else, such as the activity resolver.
	 *
	 * @see #MATCH_DEFAULT_ONLY
	 * @see #GET_INTENT_FILTERS
	 * @see #GET_RESOLVED_FILTER
	 */
	public ResolveInfo resolveActivity(Intent intent, int flags) {
		String packageName = intent.getComponent() != null ? intent.getComponent().getPackageName() : intent.getPackage();
		PackageParser.Package pkg = AtlLoadedApp.getPrimaryApplication().pkg;
		if (packageName != null && !packageName.equals(pkg.packageName))
			pkg = AtlTizenApps.getPackage(packageName);
		if (pkg == null || (packageName == null && ContextImpl.isWebIntent(intent)))
			return AtlSystemActivities.resolve(intent, flags);
		if (intent.getComponent() == null && intent.getPackage() == null && intent.getAction() == null
		    && intent.getScheme() == null && resolveType(intent) == null)
			return null;
		List<ResolveInfo> infos = resolveActivities(pkg.activities, intent, flags);
		if (!infos.isEmpty())
			return infos.get(0);
		ResolveInfo system = AtlSystemActivities.resolve(intent, flags);
		if (system != null)
			return system;
		List<ResolveInfo> others = otherAppActivities(intent, flags);
		return others.isEmpty() ? null : others.get(0);
	}

	/**
	 * The activities of the other Android apps that take an implicit intent. The app sees these packages as its queries allow.
	 * startActivity does not use this, because Android starts an implicit intent in an app that the caller does not see.
	 */
	private static List<ResolveInfo> otherAppActivities(Intent intent, int flags) {
		if (intent.getComponent() != null || intent.getPackage() != null
		    || Intent.ACTION_MAIN.equals(intent.getAction()) || ContextImpl.isWebIntent(intent))
			return Collections.emptyList();
		if (intent.getAction() == null && intent.getScheme() == null && resolveType(intent) == null)
			return Collections.emptyList();
		return activities(AtlTizenApps.androidPackages(), intent, flags);
	}

	// The framework starts the first activity before the application exists.
	private static String resolveType(Intent intent) {
		android.app.Application application = AtlLoadedApp.getPrimaryApplication().getApplication();
		return application != null ? intent.resolveTypeIfNeeded(application.getContentResolver()) : intent.getType();
	}

	private static List<ResolveInfo> resolveActivities(List<PackageParser.Activity> activities, Intent intent, int flags) {
		List<ResolveInfo> infos = new ArrayList<>();
		for (PackageParser.Activity activity : activities) {
			ResolveInfo info = activity.isEnabled(flags) ? resolveComponent(activity, intent, flags) : null;
			if (info == null)
				continue;
			info.activityInfo = PackageParser.generateActivityInfo(activity, flags, new PackageUserState(), UserHandle.myUserId());
			infos.add(info);
		}
		return sorted(infos);
	}

	private static List<ResolveInfo> sorted(List<ResolveInfo> infos) {
		infos.sort((a, b) -> {
			if (a.priority != b.priority)
				return Integer.compare(b.priority, a.priority);
			if (a.preferredOrder != b.preferredOrder)
				return Integer.compare(b.preferredOrder, a.preferredOrder);
			if (a.isDefault != b.isDefault)
				return a.isDefault ? -1 : 1;
			return a.match != b.match ? Integer.compare(b.match, a.match) : Boolean.compare(b.system, a.system);
		});
		// The parcel of Android has no field for it, so an app always sees false.
		for (ResolveInfo info : infos)
			info.isDefault = false;
		return infos;
	}

	// The result has no component info. Null if the component does not take the intent.
	private static ResolveInfo resolveComponent(PackageParser.Component<? extends PackageParser.IntentInfo> component, Intent intent, int flags) {
		if (intent.getComponent() != null)
			return intent.getComponent().equals(component.getComponentName()) ? new ResolveInfo() : null;
		String resolvedType = resolveType(intent);
		PackageParser.IntentInfo best = null;
		int bestMatch = -1;
		for (PackageParser.IntentInfo filter : component.intents) {
			if ((flags & MATCH_DEFAULT_ONLY) != 0 && !filter.hasDefault)
				continue;
			int match = filter.match(intent.getAction(), resolvedType, intent.getScheme(), intent.getData(), intent.getCategories(), "PackageManager");
			if (match >= 0 && (best == null || filter.priority > best.priority || (filter.priority == best.priority && match > bestMatch))) {
				best = filter;
				bestMatch = match;
			}
		}
		if (best == null)
			return null;
		ResolveInfo info = new ResolveInfo();
		if ((flags & GET_RESOLVED_FILTER) != 0)
			info.filter = best;
		info.handleAllWebDataURI = best.handleAllWebDataURI();
		info.priority = best.priority;
		info.preferredOrder = component.owner.mPreferredOrder;
		info.system = (component.owner.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
		info.match = bestMatch;
		info.isDefault = best.hasDefault;
		info.labelRes = best.labelRes;
		info.nonLocalizedLabel = best.nonLocalizedLabel;
		info.icon = best.icon;
		info.iconResourceId = best.icon;
		return info;
	}

	/** @hide */
	public static List<ResolveInfo> activities(Collection<PackageParser.Package> packages, Intent intent, int flags) {
		List<ResolveInfo> infos = new ArrayList<>();
		for (PackageParser.Package pkg : packages)
			infos.addAll(resolveActivities(pkg.activities, intent, flags));
		return sorted(infos);
	}

	/** The packages that can answer the intent: the one that it names, or this app. */
	private static List<PackageParser.Package> candidates(Intent intent) {
		String packageName = intent.getComponent() != null ? intent.getComponent().getPackageName() : intent.getPackage();
		List<PackageParser.Package> packages = new ArrayList<>();
		if (packageName != null) {
			PackageParser.Package pkg = AtlLoadedAppManager.getPackageFromPackageName(packageName);
			if (pkg != null)
				packages.add(pkg);
			return packages;
		}
		packages.add(AtlLoadedApp.getPrimaryApplication().pkg);
		return packages;
	}

	/**
	 * Determine the best action to perform for a given Intent for a given user. This
	 * is how {@link Intent#resolveActivity} finds an activity if a class has not
	 * been explicitly specified.
	 *
	 * <p><em>Note:</em> if using an implicit Intent (without an explicit ComponentName
	 * specified), be sure to consider whether to set the {@link #MATCH_DEFAULT_ONLY}
	 * only flag.  You need to do so to resolve the activity in the same way
	 * that {@link android.content.Context#startActivity(Intent)} and
	 * {@link android.content.Intent#resolveActivity(PackageManager)
	 * Intent.resolveActivity(PackageManager)} do.</p>
	 *
	 * @param intent An intent containing all of the desired specification
	 *               (action, data, type, category, and/or component).
	 * @param flags Additional option flags.  The most important is
	 * {@link #MATCH_DEFAULT_ONLY}, to limit the resolution to only
	 * those activities that support the {@link android.content.Intent#CATEGORY_DEFAULT}.
	 * @param userId The user id.
	 *
	 * @return Returns a ResolveInfo containing the final activity intent that
	 *         was determined to be the best action.  Returns null if no
	 *         matching activity was found. If multiple matching activities are
	 *         found and there is no default set, returns a ResolveInfo
	 *         containing something else, such as the activity resolver.
	 *
	 * @see #MATCH_DEFAULT_ONLY
	 * @see #GET_INTENT_FILTERS
	 * @see #GET_RESOLVED_FILTER
	 *
	 * @hide
	 */
	public ResolveInfo resolveActivityAsUser(Intent intent, int flags, int userId) {
		return resolveActivity(intent, flags);
	}

	/**
	 * Retrieve all activities that can be performed for the given intent.
	 *
	 * @param intent The desired intent as per resolveActivity().
	 * @param flags Additional option flags.  The most important is
	 * {@link #MATCH_DEFAULT_ONLY}, to limit the resolution to only
	 * those activities that support the {@link android.content.Intent#CATEGORY_DEFAULT}.
	 *
	 * @return A List&lt;ResolveInfo&gt; containing one entry for each matching
	 *         Activity. These are ordered from best to worst match -- that
	 *         is, the first item in the list is what is returned by
	 *         {@link #resolveActivity}.  If there are no matching activities, an empty
	 *         list is returned.
	 *
	 * @see #MATCH_DEFAULT_ONLY
	 * @see #GET_INTENT_FILTERS
	 * @see #GET_RESOLVED_FILTER
	 */
	public List<ResolveInfo> queryIntentActivities(Intent intent,
	                                               int flags) {
		List<ResolveInfo> infos = new ArrayList<>();
		PackageParser.Package own = AtlLoadedApp.getPrimaryApplication().pkg;
		String packageName = intent.getComponent() != null ? intent.getComponent().getPackageName() : intent.getPackage();
		PackageParser.Package pkg = packageName == null || packageName.equals(own.packageName) ? own : AtlTizenApps.getPackage(packageName);
		boolean empty = packageName == null && intent.getAction() == null && intent.getScheme() == null && resolveType(intent) == null;
		if (pkg != null && !empty && (packageName != null || !ContextImpl.isWebIntent(intent)))
			infos.addAll(resolveActivities(pkg.activities, intent, flags));
		ResolveInfo system = AtlSystemActivities.resolve(intent, flags);
		if (system != null)
			infos.add(system);
		if (Intent.ACTION_MAIN.equals(intent.getAction()) && packageName == null) {
			for (PackageParser.Package app : AtlTizenApps.packages())
				infos.addAll(resolveActivities(app.activities, intent, flags));
		} else {
			infos.addAll(otherAppActivities(intent, flags));
		}
		return infos;
	}

	/**
	 * Retrieve all activities that can be performed for the given intent, for a specific user.
	 *
	 * @param intent The desired intent as per resolveActivity().
	 * @param flags Additional option flags.  The most important is
	 * {@link #MATCH_DEFAULT_ONLY}, to limit the resolution to only
	 * those activities that support the {@link android.content.Intent#CATEGORY_DEFAULT}.
	 *
	 * @return A List&lt;ResolveInfo&gt; containing one entry for each matching
	 *         Activity. These are ordered from best to worst match -- that
	 *         is, the first item in the list is what is returned by
	 *         {@link #resolveActivity}.  If there are no matching activities, an empty
	 *         list is returned.
	 *
	 * @see #MATCH_DEFAULT_ONLY
	 * @see #GET_INTENT_FILTERS
	 * @see #GET_RESOLVED_FILTER
	 * @hide
	 */
	public List<ResolveInfo> queryIntentActivitiesAsUser(Intent intent,
	                                                     int flags, int userId) {
		return queryIntentActivities(intent, flags);
	}

	/**
	 * Retrieve a set of activities that should be presented to the user as
	 * similar options.  This is like {@link #queryIntentActivities}, except it
	 * also allows you to supply a list of more explicit Intents that you would
	 * like to resolve to particular options, and takes care of returning the
	 * final ResolveInfo list in a reasonable order, with no duplicates, based
	 * on those inputs.
	 *
	 * @param caller The class name of the activity that is making the
	 *               request.  This activity will never appear in the output
	 *               list.  Can be null.
	 * @param specifics An array of Intents that should be resolved to the
	 *                  first specific results.  Can be null.
	 * @param intent The desired intent as per resolveActivity().
	 * @param flags Additional option flags.  The most important is
	 * {@link #MATCH_DEFAULT_ONLY}, to limit the resolution to only
	 * those activities that support the {@link android.content.Intent#CATEGORY_DEFAULT}.
	 *
	 * @return A List&lt;ResolveInfo&gt; containing one entry for each matching
	 *         Activity. These are ordered first by all of the intents resolved
	 *         in <var>specifics</var> and then any additional activities that
	 *         can handle <var>intent</var> but did not get included by one of
	 *         the <var>specifics</var> intents.  If there are no matching
	 *         activities, an empty list is returned.
	 *
	 * @see #MATCH_DEFAULT_ONLY
	 * @see #GET_INTENT_FILTERS
	 * @see #GET_RESOLVED_FILTER
	 */
	public List<ResolveInfo> queryIntentActivityOptions(
	    ComponentName caller, Intent[] specifics, Intent intent, int flags) {
		return queryIntentActivities(intent, flags);
	}

	/**
	 * Retrieve all receivers that can handle a broadcast of the given intent.
	 *
	 * @param intent The desired intent as per resolveActivity().
	 * @param flags Additional option flags.
	 *
	 * @return A List&lt;ResolveInfo&gt; containing one entry for each matching
	 *         Receiver. These are ordered from first to last in priority.  If
	 *         there are no matching receivers, an empty list is returned.
	 *
	 * @see #MATCH_DEFAULT_ONLY
	 * @see #GET_INTENT_FILTERS
	 * @see #GET_RESOLVED_FILTER
	 */
	public List<ResolveInfo> queryBroadcastReceivers(Intent intent,
	                                                 int flags) {
		PackageParser.Package pkg = AtlLoadedApp.getPrimaryApplication().pkg;
		if (intent.getPackage() != null && !intent.getPackage().equals(pkg.packageName))
			return new ArrayList<ResolveInfo>();
		return resolveActivities(pkg.receivers, intent, flags);
	}

	/**
	 * Retrieve all receivers that can handle a broadcast of the given intent, for a specific
	 * user.
	 *
	 * @param intent The desired intent as per resolveActivity().
	 * @param flags Additional option flags.
	 * @param userId The userId of the user being queried.
	 *
	 * @return A List&lt;ResolveInfo&gt; containing one entry for each matching
	 *         Receiver. These are ordered from first to last in priority.  If
	 *         there are no matching receivers, an empty list is returned.
	 *
	 * @see #MATCH_DEFAULT_ONLY
	 * @see #GET_INTENT_FILTERS
	 * @see #GET_RESOLVED_FILTER
	 * @hide
	 */
	public List<ResolveInfo> queryBroadcastReceivers(Intent intent,
	                                                 int flags, int userId) {
		return queryBroadcastReceivers(intent, flags);
	}

	/**
	 * Determine the best service to handle for a given Intent.
	 *
	 * @param intent An intent containing all of the desired specification
	 *               (action, data, type, category, and/or component).
	 * @param flags Additional option flags.
	 *
	 * @return Returns a ResolveInfo containing the final service intent that
	 *         was determined to be the best action.  Returns null if no
	 *         matching service was found.
	 *
	 * @see #GET_INTENT_FILTERS
	 * @see #GET_RESOLVED_FILTER
	 */
	public ResolveInfo resolveService(Intent intent, int flags) {
		List<ResolveInfo> services = queryIntentServices(intent, flags);
		return services.isEmpty() ? null : services.get(0);
	}

	/**
	 * Retrieve all services that can match the given intent.
	 *
	 * @param intent The desired intent as per resolveService().
	 * @param flags Additional option flags.
	 *
	 * @return A List&lt;ResolveInfo&gt; containing one entry for each matching
	 *         ServiceInfo. These are ordered from best to worst match -- that
	 *         is, the first item in the list is what is returned by
	 *         resolveService().  If there are no matching services, an empty
	 *         list is returned.
	 *
	 * @see #GET_INTENT_FILTERS
	 * @see #GET_RESOLVED_FILTER
	 */
	public List<ResolveInfo> queryIntentServices(Intent intent,
	                                             int flags) {
		List<ResolveInfo> infos = new ArrayList<>();
		List<PackageParser.Package> packages = candidates(intent);
		// A launcher lists the plugins that are installed, but no app can bind a service of another app.
		if (intent.getComponent() == null && intent.getPackage() == null)
			packages.addAll(AtlTizenApps.androidPackages());
		for (PackageParser.Package pkg : packages) {
			for (Service s : pkg.services) {
				ResolveInfo info = s.isEnabled(flags) ? resolveComponent(s, intent, flags) : null;
				if (info == null)
					continue;
				info.serviceInfo = PackageParser.generateServiceInfo(s, flags, new PackageUserState(), UserHandle.myUserId());
				infos.add(info);
			}
		}
		return sorted(infos);
	}

	/**
	 * Retrieve all services that can match the given intent for a given user.
	 *
	 * @param intent The desired intent as per resolveService().
	 * @param flags Additional option flags.
	 * @param userId The user id.
	 *
	 * @return A List&lt;ResolveInfo&gt; containing one entry for each matching
	 *         ServiceInfo. These are ordered from best to worst match -- that
	 *         is, the first item in the list is what is returned by
	 *         resolveService().  If there are no matching services, an empty
	 *         list is returned.
	 *
	 * @see #GET_INTENT_FILTERS
	 * @see #GET_RESOLVED_FILTER
	 *
	 * @hide
	 */
	public List<ResolveInfo> queryIntentServicesAsUser(Intent intent,
	                                                   int flags, int userId) {
		return queryIntentServices(intent, flags);
	}

	/**
	 * {@hide}
	 */
	public List<ResolveInfo> queryIntentContentProvidersAsUser(
	    Intent intent, int flags, int userId) {
		return queryIntentContentProviders(intent, flags);
	}

	/**
	 * Retrieve all providers that can match the given intent.
	 *
	 * @param intent An intent containing all of the desired specification
	 *            (action, data, type, category, and/or component).
	 * @param flags Additional option flags.
	 * @return A List&lt;ResolveInfo&gt; containing one entry for each matching
	 *         ProviderInfo. These are ordered from best to worst match. If
	 *         there are no matching providers, an empty list is returned.
	 * @see #GET_INTENT_FILTERS
	 * @see #GET_RESOLVED_FILTER
	 */
	public List<ResolveInfo> queryIntentContentProviders(Intent intent, int flags) {
		List<ResolveInfo> infos = new ArrayList<ResolveInfo>();
		if (DocumentsContract.PROVIDER_INTERFACE.equals(intent.getAction())) {
			ResolveInfo info = new ResolveInfo();
			info.providerInfo = new ProviderInfo();
			info.providerInfo.authority = DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY;
			infos.add(info);
		}
		for (PackageParser.Package pkg : candidates(intent)) {
			for (PackageParser.Provider provider : pkg.providers) {
				ResolveInfo info = provider.isEnabled(flags) ? resolveComponent(provider, intent, flags) : null;
				if (info == null)
					continue;
				info.providerInfo = PackageParser.generateProviderInfo(provider, flags, new PackageUserState(), UserHandle.myUserId());
				infos.add(info);
			}
		}
		return infos;
	}

	/**
	 * Find a single content provider by its base path name.
	 *
	 * @param name The name of the provider to find.
	 * @param flags Additional option flags.  Currently should always be 0.
	 *
	 * @return ContentProviderInfo Information about the provider, if found,
	 *         else null.
	 * @throws Exception
	 */
	public ProviderInfo resolveContentProvider(String authority, int flags) {
		for (PackageParser.Provider p : AtlLoadedApp.getPrimaryApplication().pkg.providers) {
			if (p.isEnabled(flags) && Arrays.asList(p.info.authority.split(";")).contains(authority))
				return PackageParser.generateProviderInfo(p, flags, new PackageUserState(), UserHandle.myUserId());
		}
		if (TvContract.AUTHORITY.equals(authority)) {
			ProviderInfo info = new ProviderInfo();
			info.authority = authority;
			info.name = TvProvider.class.getName();
			info.packageName = "com.android.providers.tv";
			info.applicationInfo = new ApplicationInfo();
			info.applicationInfo.packageName = info.packageName;
			info.applicationInfo.flags = ApplicationInfo.FLAG_SYSTEM;
			info.exported = true;
			return info;
		}

		Slog.w(TAG, "Provider not found: " + authority);
		return null;
	}

	/**
	 * Retrieve content provider information.
	 *
	 * <p><em>Note: unlike most other methods, an empty result set is indicated
	 * by a null return instead of an empty list.</em>
	 *
	 * @param processName If non-null, limits the returned providers to only
	 *                    those that are hosted by the given process.  If null,
	 *                    all content providers are returned.
	 * @param uid If <var>processName</var> is non-null, this is the required
	 *        uid owning the requested content providers.
	 * @param flags Additional option flags.  Currently should always be 0.
	 *
	 * @return A List&lt;ContentProviderInfo&gt; containing one entry for each
	 *         content provider either patching <var>processName</var> or, if
	 *         <var>processName</var> is null, all known content providers.
	 *         <em>If there are no matching providers, null is returned.</em>
	 */
	public List<ProviderInfo> queryContentProviders(
	    String processName, int uid, int flags) {
		List<ProviderInfo> ret = new ArrayList<ProviderInfo>();
		for (PackageParser.Provider p : AtlLoadedApp.getPrimaryApplication().pkg.providers) {
			if (p.isEnabled(flags) && (processName == null || processName.equals(p.info.processName)))
				ret.add(PackageParser.generateProviderInfo(p, flags, new PackageUserState(), UserHandle.myUserId()));
		}
		return ret;
	}

	/**
	 * Retrieve all of the information we know about a particular
	 * instrumentation class.
	 *
	 * <p>Throws {@link NameNotFoundException} if instrumentation with the
	 * given class name cannot be found on the system.
	 *
	 * @param className The full name (i.e.
	 *                  com.google.apps.contacts.InstrumentList) of an
	 *                  Instrumentation class.
	 * @param flags Additional option flags.  Currently should always be 0.
	 *
	 * @return InstrumentationInfo containing information about the
	 *         instrumentation.
	 */
	public InstrumentationInfo getInstrumentationInfo(
	    ComponentName className, int flags) throws NameNotFoundException {
		for (PackageParser.Instrumentation instrumentation : AtlLoadedAppManager.getInstrumentationPackage().instrumentation) {
			if (instrumentation.getComponentName().equals(className))
				return PackageParser.generateInstrumentationInfo(instrumentation, flags);
		}
		throw new NameNotFoundException(className.toString());
	}

	/**
	 * Retrieve information about available instrumentation code.  May be used
	 * to retrieve either all instrumentation code, or only the code targeting
	 * a particular package.
	 *
	 * @param targetPackage If null, all instrumentation is returned; only the
	 *                      instrumentation targeting this package name is
	 *                      returned.
	 * @param flags Additional option flags.  Currently should always be 0.
	 *
	 * @return A List&lt;InstrumentationInfo&gt; containing one entry for each
	 *         matching available Instrumentation.  Returns an empty list if
	 *         there is no instrumentation available for the given package.
	 */
	public List<InstrumentationInfo> queryInstrumentation(
	    String targetPackage, int flags) {
		List<InstrumentationInfo> infos = new ArrayList<>();
		for (PackageParser.Instrumentation instrumentation : AtlLoadedAppManager.getInstrumentationPackage().instrumentation) {
			if (targetPackage == null || targetPackage.equals(instrumentation.info.targetPackage))
				infos.add(PackageParser.generateInstrumentationInfo(instrumentation, flags));
		}
		return infos;
	}

	/**
	 * Retrieve an image from a package.  This is a low-level API used by
	 * the various package manager info structures (such as
	 * {@link ComponentInfo} to implement retrieval of their associated
	 * icon.
	 *
	 * @param packageName The name of the package that this icon is coming from.
	 * Cannot be null.
	 * @param resid The resource identifier of the desired image.  Cannot be 0.
	 * @param appInfo Overall information about <var>packageName</var>.  This
	 * may be null, in which case the application information will be retrieved
	 * for you if needed; if you already have this information around, it can
	 * be much more efficient to supply it here.
	 *
	 * @return Returns a Drawable holding the requested image.  Returns null if
	 * an image could not be found for any reason.
	 */
	public Drawable getDrawable(String packageName, int resid, ApplicationInfo appInfo) {
		if (resid == 0)
			return null;
		AtlLoadedApp app = AtlLoadedAppManager.getAppFromPackageName(packageName);
		if (app == null)
			return null;
		try {
			return app.default_resources.getDrawable(resid, app.getDefaultTheme());
		} catch (Resources.NotFoundException e) {
			Log.w("PackageManager", "Failure retrieving resources for " + packageName + ": " + e.getMessage());
		} catch (Exception e) {
			Log.w("PackageManager", "Failure retrieving icon 0x" + Integer.toHexString(resid) + " in package " + packageName, e);
		}
		return null;
	}

	/**
	 * Retrieve the icon associated with an activity.  Given the full name of
	 * an activity, retrieves the information about it and calls
	 * {@link ComponentInfo#loadIcon ComponentInfo.loadIcon()} to return its icon.
	 * If the activity cannot be found, NameNotFoundException is thrown.
	 *
	 * @param activityName Name of the activity whose icon is to be retrieved.
	 *
	 * @return Returns the image of the icon, or the default activity icon if
	 * it could not be found.  Does not return null.
	 * @throws NameNotFoundException Thrown if the resources for the given
	 * activity could not be loaded.
	 *
	 * @see #getActivityIcon(Intent)
	 */
	public Drawable getActivityIcon(ComponentName activityName) throws NameNotFoundException {
		return getActivityInfo(activityName, 0).loadIcon(this);
	}

	/**
	 * Retrieve the icon associated with an Intent.  If intent.getClassName() is
	 * set, this simply returns the result of
	 * getActivityIcon(intent.getClassName()).  Otherwise it resolves the intent's
	 * component and returns the icon associated with the resolved component.
	 * If intent.getClassName() cannot be found or the Intent cannot be resolved
	 * to a component, NameNotFoundException is thrown.
	 *
	 * @param intent The intent for which you would like to retrieve an icon.
	 *
	 * @return Returns the image of the icon, or the default activity icon if
	 * it could not be found.  Does not return null.
	 * @throws NameNotFoundException Thrown if the resources for application
	 * matching the given intent could not be loaded.
	 *
	 * @see #getActivityIcon(ComponentName)
	 */
	public Drawable getActivityIcon(Intent intent) throws NameNotFoundException {
		if (intent.getComponent() != null)
			return getActivityIcon(intent.getComponent());
		ResolveInfo info = resolveActivity(intent, MATCH_DEFAULT_ONLY);
		if (info == null)
			throw new NameNotFoundException(intent.toUri(0));
		return info.activityInfo.loadIcon(this);
	}

	/**
	 * Return the generic icon for an activity that is used when no specific
	 * icon is defined.
	 *
	 * @return Drawable Image of the icon.
	 */
	public Drawable getDefaultActivityIcon() {
		// drawable/sym_def_app_icon exists only for v26, and RESOURCES_SDK_INT can be lower
		return Resources.getSystem().getDrawable(com.android.internal.R.mipmap.sym_def_app_icon);
	}

	/**
	 * Retrieve the icon associated with an application.  If it has not defined
	 * an icon, the default app icon is returned.  Does not return null.
	 *
	 * @param info Information about application being queried.
	 *
	 * @return Returns the image of the icon, or the default application icon
	 * if it could not be found.
	 *
	 * @see #getApplicationIcon(String)
	 */
	public Drawable getApplicationIcon(ApplicationInfo info) {
		return info.loadIcon(this);
	}

	/**
	 * Retrieve the icon associated with an application.  Given the name of the
	 * application's package, retrieves the information about it and calls
	 * getApplicationIcon() to return its icon. If the application cannot be
	 * found, NameNotFoundException is thrown.
	 *
	 * @param packageName Name of the package whose application icon is to be
	 *                    retrieved.
	 *
	 * @return Returns the image of the icon, or the default application icon
	 * if it could not be found.  Does not return null.
	 * @throws NameNotFoundException Thrown if the resources for the given
	 * application could not be loaded.
	 *
	 * @see #getApplicationIcon(ApplicationInfo)
	 */
	public Drawable getApplicationIcon(String packageName) throws NameNotFoundException {
		AtlLoadedApp app = AtlLoadedAppManager.getAppFromPackageName(packageName);
		if (app == null)
			throw new NameNotFoundException(packageName);
		return getApplicationIcon(app.pkg.applicationInfo);
	}

	public Drawable getActivityBanner(ComponentName activityName) throws NameNotFoundException {
		return getActivityInfo(activityName, 0).loadBanner(this);
	}

	public Drawable getActivityBanner(Intent intent) throws NameNotFoundException {
		if (intent.getComponent() != null)
			return getActivityBanner(intent.getComponent());
		ResolveInfo info = resolveActivity(intent, MATCH_DEFAULT_ONLY);
		if (info == null)
			throw new NameNotFoundException(intent.toUri(0));
		return info.activityInfo.loadBanner(this);
	}

	public Drawable getApplicationBanner(ApplicationInfo info) {
		return info.loadBanner(this);
	}

	public Drawable getApplicationBanner(String packageName) throws NameNotFoundException {
		return getApplicationBanner(getApplicationInfo(packageName, 0));
	}

	/**
	 * Retrieve the logo associated with an activity.  Given the full name of
	 * an activity, retrieves the information about it and calls
	 * {@link ComponentInfo#loadLogo ComponentInfo.loadLogo()} to return its logo.
	 * If the activity cannot be found, NameNotFoundException is thrown.
	 *
	 * @param activityName Name of the activity whose logo is to be retrieved.
	 *
	 * @return Returns the image of the logo or null if the activity has no
	 * logo specified.
	 *
	 * @throws NameNotFoundException Thrown if the resources for the given
	 * activity could not be loaded.
	 *
	 * @see #getActivityLogo(Intent)
	 */
	public Drawable getActivityLogo(ComponentName activityName) throws NameNotFoundException {
		return null;
	}

	/**
	 * Retrieve the logo associated with an Intent.  If intent.getClassName() is
	 * set, this simply returns the result of
	 * getActivityLogo(intent.getClassName()).  Otherwise it resolves the intent's
	 * component and returns the logo associated with the resolved component.
	 * If intent.getClassName() cannot be found or the Intent cannot be resolved
	 * to a component, NameNotFoundException is thrown.
	 *
	 * @param intent The intent for which you would like to retrieve a logo.
	 *
	 * @return Returns the image of the logo, or null if the activity has no
	 * logo specified.
	 *
	 * @throws NameNotFoundException Thrown if the resources for application
	 * matching the given intent could not be loaded.
	 *
	 * @see #getActivityLogo(ComponentName)
	 */
	public Drawable getActivityLogo(Intent intent) throws NameNotFoundException {
		return null;
	}

	/**
	 * Retrieve the logo associated with an application.  If it has not specified
	 * a logo, this method returns null.
	 *
	 * @param info Information about application being queried.
	 *
	 * @return Returns the image of the logo, or null if no logo is specified
	 * by the application.
	 *
	 * @see #getApplicationLogo(String)
	 */
	public Drawable getApplicationLogo(ApplicationInfo info) {
		return null;
	}

	/**
	 * Retrieve the logo associated with an application.  Given the name of the
	 * application's package, retrieves the information about it and calls
	 * getApplicationLogo() to return its logo. If the application cannot be
	 * found, NameNotFoundException is thrown.
	 *
	 * @param packageName Name of the package whose application logo is to be
	 *                    retrieved.
	 *
	 * @return Returns the image of the logo, or null if no application logo
	 * has been specified.
	 *
	 * @throws NameNotFoundException Thrown if the resources for the given
	 * application could not be loaded.
	 *
	 * @see #getApplicationLogo(ApplicationInfo)
	 */
	public Drawable getApplicationLogo(String packageName) throws NameNotFoundException {
		return null;
	}

	/**
	 * Retrieve text from a package.  This is a low-level API used by
	 * the various package manager info structures (such as
	 * {@link ComponentInfo} to implement retrieval of their associated
	 * labels and other text.
	 *
	 * @param packageName The name of the package that this text is coming from.
	 * Cannot be null.
	 * @param resid The resource identifier of the desired text.  Cannot be 0.
	 * @param appInfo Overall information about <var>packageName</var>.  This
	 * may be null, in which case the application information will be retrieved
	 * for you if needed; if you already have this information around, it can
	 * be much more efficient to supply it here.
	 *
	 * @return Returns a CharSequence holding the requested text.  Returns null
	 * if the text could not be found for any reason.
	 */
	public CharSequence getText(String packageName, int resid, ApplicationInfo appInfo) {
		AtlLoadedApp app = AtlLoadedAppManager.getAppFromPackageName(packageName);
		if (app == null)
			return null;
		try {
			return app.default_resources.getText(resid);
		} catch (RuntimeException e) {
			Log.w("PackageManager", "Failure retrieving text 0x" + Integer.toHexString(resid) + " in package " + packageName, e);
			return null;
		}
	}

	/**
	 * Retrieve an XML file from a package.  This is a low-level API used to
	 * retrieve XML meta data.
	 *
	 * @param packageName The name of the package that this xml is coming from.
	 * Cannot be null.
	 * @param resid The resource identifier of the desired xml.  Cannot be 0.
	 * @param appInfo Overall information about <var>packageName</var>.  This
	 * may be null, in which case the application information will be retrieved
	 * for you if needed; if you already have this information around, it can
	 * be much more efficient to supply it here.
	 *
	 * @return Returns an XmlPullParser allowing you to parse out the XML
	 * data.  Returns null if the xml resource could not be found for any
	 * reason.
	 */
	public XmlResourceParser getXml(String packageName, int resid, ApplicationInfo appInfo) {
		AtlLoadedApp app = AtlLoadedAppManager.getAppFromPackageName(packageName);
		if (app == null)
			return null;
		try {
			return app.default_resources.getXml(resid);
		} catch (RuntimeException e) {
			Log.w(TAG, "Failure retrieving xml 0x" + Integer.toHexString(resid) + " in package " + packageName, e);
		}
		return null;
	}

	/**
	 * Return the label to use for this application.
	 *
	 * @return Returns the label associated with this application, or null if
	 * it could not be found for any reason.
	 * @param info The application to get the label of.
	 */
	public CharSequence getApplicationLabel(ApplicationInfo info) {
		return info.loadLabel(this);
	}

	/**
	 * Retrieve the resources associated with an activity.  Given the full
	 * name of an activity, retrieves the information about it and calls
	 * getResources() to return its application's resources.  If the activity
	 * cannot be found, NameNotFoundException is thrown.
	 *
	 * @param activityName Name of the activity whose resources are to be
	 *                     retrieved.
	 *
	 * @return Returns the application's Resources.
	 * @throws NameNotFoundException Thrown if the resources for the given
	 * application could not be loaded.
	 *
	 * @see #getResourcesForApplication(ApplicationInfo)
	 */
	public Resources getResourcesForActivity(ComponentName activityName) throws NameNotFoundException {
		return getResourcesForApplication(activityName.getPackageName());
	}

	/**
	 * Retrieve the resources for an application.  Throws NameNotFoundException
	 * if the package is no longer installed.
	 *
	 * @param app Information about the desired application.
	 *
	 * @return Returns the application's Resources.
	 * @throws NameNotFoundException Thrown if the resources for the given
	 * application could not be loaded (most likely because it was uninstalled).
	 */
	public Resources getResourcesForApplication(ApplicationInfo info) throws NameNotFoundException {
		return this.getResourcesForApplication(info.packageName);
	}

	/**
	 * Retrieve the resources associated with an application.  Given the full
	 * package name of an application, retrieves the information about it and
	 * calls getResources() to return its application's resources.  If the
	 * appPackageName cannot be found, NameNotFoundException is thrown.
	 *
	 * @param appPackageName Package name of the application whose resources
	 *                       are to be retrieved.
	 *
	 * @return Returns the application's Resources.
	 * @throws NameNotFoundException Thrown if the resources for the given
	 * application could not be loaded.
	 *
	 * @see #getResourcesForApplication(ApplicationInfo)
	 */
	public Resources getResourcesForApplication(String appPackageName) throws NameNotFoundException {
		AtlLoadedApp app = AtlLoadedAppManager.getAppFromPackageName(appPackageName);
		if (app == null)
			throw new NameNotFoundException();
		return app.default_resources;
	}

	public Resources getResourcesForApplication(ApplicationInfo info, Configuration configuration) throws NameNotFoundException {
		if (configuration == null)
			return getResourcesForApplication(info);
		AtlLoadedApp app = AtlLoadedAppManager.getAppFromPackageName(info.packageName);
		if (app == null)
			throw new NameNotFoundException(info.packageName);
		return app.createConfigurationResources(null, null, configuration);
	}

	/**
	 * @hide
	 */
	public Resources getResourcesForApplicationAsUser(String appPackageName, int userId) throws NameNotFoundException {
		return this.getResourcesForApplication(appPackageName);
	}

	/**
	 * Retrieve overall information about an application package defined
	 * in a package archive file
	 *
	 * @param archiveFilePath The path to the archive file
	 * @param flags Additional option flags. Use any combination of
	 * {@link #GET_ACTIVITIES},
	 * {@link #GET_GIDS},
	 * {@link #GET_CONFIGURATIONS},
	 * {@link #GET_INSTRUMENTATION},
	 * {@link #GET_PERMISSIONS},
	 * {@link #GET_PROVIDERS},
	 * {@link #GET_RECEIVERS},
	 * {@link #GET_SERVICES},
	 * {@link #GET_SIGNATURES}, to modify the data returned.
	 *
	 * @return Returns the information about the package. Returns
	 * null if the package could not be successfully parsed.
	 *
	 * @see #GET_ACTIVITIES
	 * @see #GET_GIDS
	 * @see #GET_CONFIGURATIONS
	 * @see #GET_INSTRUMENTATION
	 * @see #GET_PERMISSIONS
	 * @see #GET_PROVIDERS
	 * @see #GET_RECEIVERS
	 * @see #GET_SERVICES
	 * @see #GET_SIGNATURES
	 *
	 */
	public PackageInfo getPackageArchiveInfo(String archiveFilePath, int flags) {
		PackageParser packageParser = new PackageParser(archiveFilePath);
		DisplayMetrics metrics = new DisplayMetrics();
		metrics.setToDefaults();
		final File sourceFile = new File(archiveFilePath);
		PackageParser.Package pkg = packageParser.parsePackage(
		    sourceFile, archiveFilePath, metrics, 0);
		if (pkg == null) {
			return null;
		}
		if ((flags & (GET_SIGNATURES | GET_SIGNING_CERTIFICATES)) != 0) {
			packageParser.collectCertificates(pkg, true);
		}
		PackageUserState state = new PackageUserState();
		return PackageParser.generatePackageInfo(pkg, null, flags, 0, 0, null, state);
	}

	/**
	 * @hide
	 *
	 * Install a package. Since this may take a little while, the result will
	 * be posted back to the given observer.  An installation will fail if the calling context
	 * lacks the {@link android.Manifest.permission#INSTALL_PACKAGES} permission, if the
	 * package named in the package file's manifest is already installed, or if there's no space
	 * available on the device.
	 *
	 * @param packageURI The location of the package file to install.  This can be a 'file:' or a
	 * 'content:' URI.
	 * @param observer An observer callback to get notified when the package installation is
	 * complete. {@link IPackageInstallObserver#packageInstalled(String, int)} will be
	 * called when that happens.  observer may be null to indicate that no callback is desired.
	 * @param flags - possible values: {@link #INSTALL_FORWARD_LOCK},
	 * {@link #INSTALL_REPLACE_EXISTING}, {@link #INSTALL_ALLOW_TEST}.
	 * @param installerPackageName Optional package name of the application that is performing the
	 * installation. This identifies which market the package came from.
	 */
	public void installPackage(
	    Uri packageURI, IPackageInstallObserver observer, int flags,
	    String installerPackageName) {
		return;
	}

	/**
	 * Similar to
	 * {@link #installPackage(Uri, IPackageInstallObserver, int, String)} but
	 * with an extra verification file provided.
	 *
	 * @param packageURI The location of the package file to install. This can
	 *            be a 'file:' or a 'content:' URI.
	 * @param observer An observer callback to get notified when the package
	 *            installation is complete.
	 *            {@link IPackageInstallObserver#packageInstalled(String, int)}
	 *            will be called when that happens. observer may be null to
	 *            indicate that no callback is desired.
	 * @param flags - possible values: {@link #INSTALL_FORWARD_LOCK},
	 *            {@link #INSTALL_REPLACE_EXISTING}, {@link #INSTALL_ALLOW_TEST}
	 *            .
	 * @param installerPackageName Optional package name of the application that
	 *            is performing the installation. This identifies which market
	 *            the package came from.
	 * @param verificationURI The location of the supplementary verification
	 *            file. This can be a 'file:' or a 'content:' URI. May be
	 *            {@code null}.
	 * @param manifestDigest an object that holds the digest of the package
	 *            which can be used to verify ownership. May be {@code null}.
	 * @param encryptionParams if the package to be installed is encrypted,
	 *            these parameters describing the encryption and authentication
	 *            used. May be {@code null}.
	 * @hide
	 */
	public void installPackageWithVerification(Uri packageURI,
	                                           IPackageInstallObserver observer, int flags, String installerPackageName,
	                                           Uri verificationURI, ManifestDigest manifestDigest,
	                                           ContainerEncryptionParams encryptionParams) {
		return;
	}

	/**
	 * Similar to
	 * {@link #installPackage(Uri, IPackageInstallObserver, int, String)} but
	 * with an extra verification information provided.
	 *
	 * @param packageURI The location of the package file to install. This can
	 *            be a 'file:' or a 'content:' URI.
	 * @param observer An observer callback to get notified when the package
	 *            installation is complete.
	 *            {@link IPackageInstallObserver#packageInstalled(String, int)}
	 *            will be called when that happens. observer may be null to
	 *            indicate that no callback is desired.
	 * @param flags - possible values: {@link #INSTALL_FORWARD_LOCK},
	 *            {@link #INSTALL_REPLACE_EXISTING}, {@link #INSTALL_ALLOW_TEST}
	 *            .
	 * @param installerPackageName Optional package name of the application that
	 *            is performing the installation. This identifies which market
	 *            the package came from.
	 * @param verificationParams an object that holds signal information to
	 *            assist verification. May be {@code null}.
	 * @param encryptionParams if the package to be installed is encrypted,
	 *            these parameters describing the encryption and authentication
	 *            used. May be {@code null}.
	 *
	 * @hide
	 */
	public void installPackageWithVerificationAndEncryption(Uri packageURI,
	                                                        IPackageInstallObserver observer, int flags, String installerPackageName,
	                                                        VerificationParams verificationParams,
	                                                        ContainerEncryptionParams encryptionParams) {
		return;
	}

	/**
	 * If there is already an application with the given package name installed
	 * on the system for other users, also install it for the calling user.
	 * @hide
	 */
	public int installExistingPackage(String packageName) throws NameNotFoundException {
		return -1;
	}

	/**
	 * Allows a package listening to the
	 * {@link Intent#ACTION_PACKAGE_NEEDS_VERIFICATION package verification
	 * broadcast} to respond to the package manager. The response must include
	 * the {@code verificationCode} which is one of
	 * {@link PackageManager#VERIFICATION_ALLOW} or
	 * {@link PackageManager#VERIFICATION_REJECT}.
	 *
	 * @param id pending package identifier as passed via the
	 *            {@link PackageManager#EXTRA_VERIFICATION_ID} Intent extra.
	 * @param verificationCode either {@link PackageManager#VERIFICATION_ALLOW}
	 *            or {@link PackageManager#VERIFICATION_REJECT}.
	 * @throws SecurityException if the caller does not have the
	 *            PACKAGE_VERIFICATION_AGENT permission.
	 */
	public void verifyPendingInstall(int id, int verificationCode) {
		return;
	}

	/**
	 * Allows a package listening to the
	 * {@link Intent#ACTION_PACKAGE_NEEDS_VERIFICATION package verification
	 * broadcast} to extend the default timeout for a response and declare what
	 * action to perform after the timeout occurs. The response must include
	 * the {@code verificationCodeAtTimeout} which is one of
	 * {@link PackageManager#VERIFICATION_ALLOW} or
	 * {@link PackageManager#VERIFICATION_REJECT}.
	 *
	 * This method may only be called once per package id. Additional calls
	 * will have no effect.
	 *
	 * @param id pending package identifier as passed via the
	 *            {@link PackageManager#EXTRA_VERIFICATION_ID} Intent extra.
	 * @param verificationCodeAtTimeout either
	 *            {@link PackageManager#VERIFICATION_ALLOW} or
	 *            {@link PackageManager#VERIFICATION_REJECT}. If
	 *            {@code verificationCodeAtTimeout} is neither
	 *            {@link PackageManager#VERIFICATION_ALLOW} or
	 *            {@link PackageManager#VERIFICATION_REJECT}, then
	 *            {@code verificationCodeAtTimeout} will default to
	 *            {@link PackageManager#VERIFICATION_REJECT}.
	 * @param millisecondsToDelay the amount of time requested for the timeout.
	 *            Must be positive and less than
	 *            {@link PackageManager#MAXIMUM_VERIFICATION_TIMEOUT}. If
	 *            {@code millisecondsToDelay} is out of bounds,
	 *            {@code millisecondsToDelay} will be set to the closest in
	 *            bounds value; namely, 0 or
	 *            {@link PackageManager#MAXIMUM_VERIFICATION_TIMEOUT}.
	 * @throws SecurityException if the caller does not have the
	 *            PACKAGE_VERIFICATION_AGENT permission.
	 */
	public void extendVerificationTimeout(int id, int verificationCodeAtTimeout, long millisecondsToDelay) {
		return;
	}

	/**
	 * Change the installer associated with a given package.  There are limitations
	 * on how the installer package can be changed; in particular:
	 * <ul>
	 * <li> A SecurityException will be thrown if <var>installerPackageName</var>
	 * is not signed with the same certificate as the calling application.
	 * <li> A SecurityException will be thrown if <var>targetPackage</var> already
	 * has an installer package, and that installer package is not signed with
	 * the same certificate as the calling application.
	 * </ul>
	 *
	 * @param targetPackage The installed package whose installer will be changed.
	 * @param installerPackageName The package name of the new installer.  May be
	 * null to clear the association.
	 */
	public void setInstallerPackageName(String targetPackage, String installerPackageName) {
		return;
	}

	/**
	 * Attempts to delete a package.  Since this may take a little while, the result will
	 * be posted back to the given observer.  A deletion will fail if the calling context
	 * lacks the {@link android.Manifest.permission#DELETE_PACKAGES} permission, if the
	 * named package cannot be found, or if the named package is a "system package".
	 * (TODO: include pointer to documentation on "system packages")
	 *
	 * @param packageName The name of the package to delete
	 * @param observer An observer callback to get notified when the package deletion is
	 * complete. {@link android.content.pm.IPackageDeleteObserver#packageDeleted(boolean)} will be
	 * called when that happens.  observer may be null to indicate that no callback is desired.
	 * @param flags - possible values: {@link #DELETE_KEEP_DATA},
	 * {@link #DELETE_ALL_USERS}.
	 *
	 * @hide
	 */
	public void deletePackage(String packageName, IPackageDeleteObserver observer, int flags) {
		AtlPackageInstallerService.getInstance().uninstall(packageName, (name, status, message) -> {
			try {
				if (observer != null)
					observer.packageDeleted(name, status);
			} catch (RemoteException e) {
				throw e.rethrowFromSystemServer();
			}
		});
	}

	public InstallSourceInfo getInstallSourceInfo(String packageName) throws NameNotFoundException {
		getPackageInfo(packageName, 0);
		String installer = getInstallerPackageName(packageName);
		return new InstallSourceInfo(installer, null, null, installer);
	}

	/**
	 * Retrieve the package name of the application that installed a package. This identifies
	 * which market the package came from.
	 *
	 * @param packageName The name of the package to query
	 */
	public String getInstallerPackageName(String packageName) {
		try {
			getPackageInfo(packageName, 0);
		} catch (NameNotFoundException e) {
			throw new IllegalArgumentException("Unknown package: " + packageName);
		}
		// Android reports no installer for a side-loaded app.
		return AtlPackageInstallerService.getInstance().isInstallerOf(packageName) ? AtlLoadedApp.getPrimaryApplication().pkg.packageName : null;
	}

	/**
	 * Attempts to clear the user data directory of an application.
	 * Since this may take a little while, the result will
	 * be posted back to the given observer.  A deletion will fail if the
	 * named package cannot be found, or if the named package is a "system package".
	 *
	 * @param packageName The name of the package
	 * @param observer An observer callback to get notified when the operation is finished
	 * {@link android.content.pm.IPackageDataObserver#onRemoveCompleted(String, boolean)}
	 * will be called when that happens.  observer may be null to indicate that
	 * no callback is desired.
	 *
	 * @hide
	 */
	public void clearApplicationUserData(String packageName, IPackageDataObserver observer) {
		return;
	}

	/**
	 * Attempts to delete the cache files associated with an application.
	 * Since this may take a little while, the result will
	 * be posted back to the given observer.  A deletion will fail if the calling context
	 * lacks the {@link android.Manifest.permission#DELETE_CACHE_FILES} permission, if the
	 * named package cannot be found, or if the named package is a "system package".
	 *
	 * @param packageName The name of the package to delete
	 * @param observer An observer callback to get notified when the cache file deletion
	 * is complete.
	 * {@link android.content.pm.IPackageDataObserver#onRemoveCompleted(String, boolean)}
	 * will be called when that happens.  observer may be null to indicate that
	 * no callback is desired.
	 *
	 * @hide
	 */
	public void deleteApplicationCacheFiles(String packageName, IPackageDataObserver observer) {
		return;
	}

	/**
	 * Free storage by deleting LRU sorted list of cache files across
	 * all applications. If the currently available free storage
	 * on the device is greater than or equal to the requested
	 * free storage, no cache files are cleared. If the currently
	 * available storage on the device is less than the requested
	 * free storage, some or all of the cache files across
	 * all applications are deleted (based on last accessed time)
	 * to increase the free storage space on the device to
	 * the requested value. There is no guarantee that clearing all
	 * the cache files from all applications will clear up
	 * enough storage to achieve the desired value.
	 * @param freeStorageSize The number of bytes of storage to be
	 * freed by the system. Say if freeStorageSize is XX,
	 * and the current free storage is YY,
	 * if XX is less than YY, just return. if not free XX-YY number
	 * of bytes if possible.
	 * @param observer call back used to notify when
	 * the operation is completed
	 *
	 * @hide
	 */
	public void freeStorageAndNotify(long freeStorageSize, IPackageDataObserver observer) {
		return;
	}

	/**
	 * Free storage by deleting LRU sorted list of cache files across
	 * all applications. If the currently available free storage
	 * on the device is greater than or equal to the requested
	 * free storage, no cache files are cleared. If the currently
	 * available storage on the device is less than the requested
	 * free storage, some or all of the cache files across
	 * all applications are deleted (based on last accessed time)
	 * to increase the free storage space on the device to
	 * the requested value. There is no guarantee that clearing all
	 * the cache files from all applications will clear up
	 * enough storage to achieve the desired value.
	 * @param freeStorageSize The number of bytes of storage to be
	 * freed by the system. Say if freeStorageSize is XX,
	 * and the current free storage is YY,
	 * if XX is less than YY, just return. if not free XX-YY number
	 * of bytes if possible.
	 * @param pi IntentSender call back used to
	 * notify when the operation is completed.May be null
	 * to indicate that no call back is desired.
	 *
	 * @hide
	 */
	public void freeStorage(long freeStorageSize, IntentSender pi) {
		return;
	}

	/**
	 * Retrieve the size information for a package.
	 * Since this may take a little while, the result will
	 * be posted back to the given observer.  The calling context
	 * should have the {@link android.Manifest.permission#GET_PACKAGE_SIZE} permission.
	 *
	 * @param packageName The name of the package whose size information is to be retrieved
	 * @param userHandle The user whose size information should be retrieved.
	 * @param observer An observer callback to get notified when the operation
	 * is complete.
	 * {@link android.content.pm.IPackageStatsObserver#onGetStatsCompleted(PackageStats, boolean)}
	 * The observer's callback is invoked with a PackageStats object(containing the
	 * code, data and cache sizes of the package) and a boolean value representing
	 * the status of the operation. observer may be null to indicate that
	 * no callback is desired.
	 *
	 * @hide
	 */
	public void getPackageSizeInfo(String packageName, int userHandle, IPackageStatsObserver observer) {
		return;
	}

	/**
	 * Like {@link #getPackageSizeInfo(String, int, IPackageStatsObserver)}, but
	 * returns the size for the calling user.
	 *
	 * @hide
	 */
	public void getPackageSizeInfo(String packageName, IPackageStatsObserver observer) {
		getPackageSizeInfo(packageName, UserHandle.myUserId(), observer);
	}

	/**
	 * @deprecated This function no longer does anything; it was an old
	 * approach to managing preferred activities, which has been superseded
	 * by (and conflicts with) the modern activity-based preferences.
	 */
	@Deprecated
	public void addPackageToPreferred(String packageName) {
		return;
	}

	/**
	 * @deprecated This function no longer does anything; it was an old
	 * approach to managing preferred activities, which has been superseded
	 * by (and conflicts with) the modern activity-based preferences.
	 */
	@Deprecated
	public void removePackageFromPreferred(String packageName) {
		return;
	}

	/**
	 * Retrieve the list of all currently configured preferred packages.  The
	 * first package on the list is the most preferred, the last is the
	 * least preferred.
	 *
	 * @param flags Additional option flags. Use any combination of
	 * {@link #GET_ACTIVITIES},
	 * {@link #GET_GIDS},
	 * {@link #GET_CONFIGURATIONS},
	 * {@link #GET_INSTRUMENTATION},
	 * {@link #GET_PERMISSIONS},
	 * {@link #GET_PROVIDERS},
	 * {@link #GET_RECEIVERS},
	 * {@link #GET_SERVICES},
	 * {@link #GET_SIGNATURES}, to modify the data returned.
	 *
	 * @return Returns a list of PackageInfo objects describing each
	 * preferred application, in order of preference.
	 *
	 * @see #GET_ACTIVITIES
	 * @see #GET_GIDS
	 * @see #GET_CONFIGURATIONS
	 * @see #GET_INSTRUMENTATION
	 * @see #GET_PERMISSIONS
	 * @see #GET_PROVIDERS
	 * @see #GET_RECEIVERS
	 * @see #GET_SERVICES
	 * @see #GET_SIGNATURES
	 */
	public List<PackageInfo> getPreferredPackages(int flags) {
		return new ArrayList<PackageInfo>();
	}

	/**
	 * @deprecated This is a protected API that should not have been available
	 * to third party applications.  It is the platform's responsibility for
	 * assigning preferred activities and this cannot be directly modified.
	 *
	 * Add a new preferred activity mapping to the system.  This will be used
	 * to automatically select the given activity component when
	 * {@link Context#startActivity(Intent) Context.startActivity()} finds
	 * multiple matching activities and also matches the given filter.
	 *
	 * @param filter The set of intents under which this activity will be
	 * made preferred.
	 * @param match The IntentFilter match category that this preference
	 * applies to.
	 * @param set The set of activities that the user was picking from when
	 * this preference was made.
	 * @param activity The component name of the activity that is to be
	 * preferred.
	 */
	@Deprecated
	public void addPreferredActivity(IntentFilter filter, int match, ComponentName[] set, ComponentName activity) {
		return;
	}

	/**
	 * Same as {@link #addPreferredActivity(IntentFilter, int,
		ComponentName[], ComponentName)}, but with a specific userId to apply the preference
		to.
	 * @hide
	 */
	public void addPreferredActivity(IntentFilter filter, int match,
	                                 ComponentName[] set, ComponentName activity, int userId) {
		throw new RuntimeException("Not implemented. Must override in a subclass.");
	}

	/**
	 * @deprecated This is a protected API that should not have been available
	 * to third party applications.  It is the platform's responsibility for
	 * assigning preferred activities and this cannot be directly modified.
	 *
	 * Replaces an existing preferred activity mapping to the system, and if that were not present
	 * adds a new preferred activity.  This will be used
	 * to automatically select the given activity component when
	 * {@link Context#startActivity(Intent) Context.startActivity()} finds
	 * multiple matching activities and also matches the given filter.
	 *
	 * @param filter The set of intents under which this activity will be
	 * made preferred.
	 * @param match The IntentFilter match category that this preference
	 * applies to.
	 * @param set The set of activities that the user was picking from when
	 * this preference was made.
	 * @param activity The component name of the activity that is to be
	 * preferred.
	 * @hide
	 */
	@Deprecated
	public void replacePreferredActivity(IntentFilter filter, int match, ComponentName[] set, ComponentName activity) {
		return;
	}

	/**
	 * Remove all preferred activity mappings, previously added with
	 * {@link #addPreferredActivity}, from the
	 * system whose activities are implemented in the given package name.
	 * An application can only clear its own package(s).
	 *
	 * @param packageName The name of the package whose preferred activity
	 * mappings are to be removed.
	 */
	public void clearPackagePreferredActivities(String packageName) {
		return;
	}

	/**
	 * Retrieve all preferred activities, previously added with
	 * {@link #addPreferredActivity}, that are
	 * currently registered with the system.
	 *
	 * @param outFilters A list in which to place the filters of all of the
	 * preferred activities, or null for none.
	 * @param outActivities A list in which to place the component names of
	 * all of the preferred activities, or null for none.
	 * @param packageName An option package in which you would like to limit
	 * the list.  If null, all activities will be returned; if non-null, only
	 * those activities in the given package are returned.
	 *
	 * @return Returns the total number of registered preferred activities
	 * (the number of distinct IntentFilter records, not the number of unique
	 * activity components) that were found.
	 */
	public int getPreferredActivities(List<IntentFilter> outFilters, List<ComponentName> outActivities, String packageName) {
		return 0;
	}

	/**
	 * Ask for the set of available 'home' activities and the current explicit
	 * default, if any.
	 * @hide
	 */
	public ComponentName getHomeActivities(List<ResolveInfo> outActivities) {
		return null;
	}

	/**
	 * Set the enabled setting for a package component (activity, receiver, service, provider).
	 * This setting will override any enabled state which may have been set by the component in its
	 * manifest.
	 *
	 * @param componentName The component to enable
	 * @param newState The new enabled state for the component.  The legal values for this state
	 *                 are:
	 *                   {@link #COMPONENT_ENABLED_STATE_ENABLED},
	 *                   {@link #COMPONENT_ENABLED_STATE_DISABLED}
	 *                   and
	 *                   {@link #COMPONENT_ENABLED_STATE_DEFAULT}
	 *                 The last one removes the setting, thereby restoring the component's state to
	 *                 whatever was set in it's manifest (or enabled, by default).
	 * @param flags Optional behavior flags: {@link #DONT_KILL_APP} or 0.
	 */
	private final File componentEnabledFile = new File(Environment.getExternalStorageDirectory(), AtlExternalStorageProvider.ATL_PRIVATE_DIR + "/components");
	private final Map<ComponentName, Integer> componentEnabledSettings = readComponentEnabledSettings();

	private final Map<String, Integer> packageEnabledSettings = new HashMap<>();

	private Map<ComponentName, Integer> readComponentEnabledSettings() {
		Map<ComponentName, Integer> settings = new HashMap<>();
		if (!componentEnabledFile.exists())
			return settings;
		Properties saved = new Properties();
		try (FileReader reader = new FileReader(componentEnabledFile)) {
			saved.load(reader);
			for (String name : saved.stringPropertyNames())
				settings.put(ComponentName.unflattenFromString(name), Integer.valueOf(saved.getProperty(name)));
		} catch (IOException | RuntimeException e) {
			Slog.w(TAG, "Cannot read the component settings", e);
		}
		return settings;
	}

	private void saveComponentEnabledSettings() {
		Properties saved = new Properties();
		for (Map.Entry<ComponentName, Integer> entry : componentEnabledSettings.entrySet())
			saved.setProperty(entry.getKey().flattenToString(), entry.getValue().toString());
		componentEnabledFile.getParentFile().mkdirs();
		File temporary = new File(componentEnabledFile.getPath() + ".tmp");
		try (FileWriter writer = new FileWriter(temporary)) {
			saved.store(writer, null);
		} catch (IOException e) {
			Slog.w(TAG, "Cannot save the component settings", e);
			return;
		}
		temporary.renameTo(componentEnabledFile);
	}

	public void setComponentEnabledSetting(ComponentName componentName, int newState, int flags) {
		synchronized (componentEnabledSettings) {
			Integer oldState = newState == COMPONENT_ENABLED_STATE_DEFAULT
			    ? componentEnabledSettings.remove(componentName)
			    : componentEnabledSettings.put(componentName, newState);
			if ((oldState != null ? oldState : COMPONENT_ENABLED_STATE_DEFAULT) != newState)
				saveComponentEnabledSettings();
		}
	}

	public boolean isComponentEnabled(ComponentName componentName, boolean manifestEnabled) {
		int state = getComponentEnabledSetting(componentName);
		if (state == COMPONENT_ENABLED_STATE_DEFAULT)
			return manifestEnabled;
		return state == COMPONENT_ENABLED_STATE_ENABLED;
	}

	/**
	 * Return the the enabled setting for a package component (activity,
	 * receiver, service, provider).  This returns the last value set by
	 * {@link #setComponentEnabledSetting(ComponentName, int, int)}; in most
	 * cases this value will be {@link #COMPONENT_ENABLED_STATE_DEFAULT} since
	 * the value originally specified in the manifest has not been modified.
	 *
	 * @param componentName The component to retrieve.
	 * @return Returns the current enabled state for the component.  May
	 * be one of {@link #COMPONENT_ENABLED_STATE_ENABLED},
	 * {@link #COMPONENT_ENABLED_STATE_DISABLED}, or
	 * {@link #COMPONENT_ENABLED_STATE_DEFAULT}.  The last one means the
	 * component's enabled state is based on the original information in
	 * the manifest as found in {@link ComponentInfo}.
	 */
	public int getComponentEnabledSetting(ComponentName componentName) {
		synchronized (componentEnabledSettings) {
			Integer state = componentEnabledSettings.get(componentName);
			return state != null ? state : COMPONENT_ENABLED_STATE_DEFAULT;
		}
	}

	/**
	 * Set the enabled setting for an application
	 * This setting will override any enabled state which may have been set by the application in
	 * its manifest.  It also overrides the enabled state set in the manifest for any of the
	 * application's components.  It does not override any enabled state set by
	 * {@link #setComponentEnabledSetting} for any of the application's components.
	 *
	 * @param packageName The package name of the application to enable
	 * @param newState The new enabled state for the component.  The legal values for this state
	 *                 are:
	 *                   {@link #COMPONENT_ENABLED_STATE_ENABLED},
	 *                   {@link #COMPONENT_ENABLED_STATE_DISABLED}
	 *                   and
	 *                   {@link #COMPONENT_ENABLED_STATE_DEFAULT}
	 *                 The last one removes the setting, thereby restoring the applications's state to
	 *                 whatever was set in its manifest (or enabled, by default).
	 * @param flags Optional behavior flags: {@link #DONT_KILL_APP} or 0.
	 */
	public void setApplicationEnabledSetting(String packageName, int newState, int flags) {
		checkKnownPackage(packageName);
		synchronized (packageEnabledSettings) {
			packageEnabledSettings.put(packageName, newState);
		}
	}

	/**
	 * Return the the enabled setting for an application.  This returns
	 * the last value set by
	 * {@link #setApplicationEnabledSetting(String, int, int)}; in most
	 * cases this value will be {@link #COMPONENT_ENABLED_STATE_DEFAULT} since
	 * the value originally specified in the manifest has not been modified.
	 *
	 * @param packageName The component to retrieve.
	 * @return Returns the current enabled state for the component.  May
	 * be one of {@link #COMPONENT_ENABLED_STATE_ENABLED},
	 * {@link #COMPONENT_ENABLED_STATE_DISABLED}, or
	 * {@link #COMPONENT_ENABLED_STATE_DEFAULT}.  The last one means the
	 * application's enabled state is based on the original information in
	 * the manifest as found in {@link ComponentInfo}.
	 * @throws IllegalArgumentException if the named package does not exist.
	 */
	public int getApplicationEnabledSetting(String packageName) {
		checkKnownPackage(packageName);
		synchronized (packageEnabledSettings) {
			Integer state = packageEnabledSettings.get(packageName);
			return state != null ? state : COMPONENT_ENABLED_STATE_DEFAULT;
		}
	}

	/**
	 * Puts the package in a blocked state, which is almost like an uninstalled state,
	 * making the package unavailable, but it doesn't remove the data or the actual
	 * package file.
	 * @hide
	 */
	public boolean setApplicationBlockedSettingAsUser(String packageName, boolean blocked, UserHandle userHandle) {
		return false;
	}

	/**
	 * Returns the blocked state of a package.
	 * @see #setApplicationBlockedSettingAsUser(String, boolean, UserHandle)
	 * @hide
	 */
	public boolean getApplicationBlockedSettingAsUser(String packageName, UserHandle userHandle) {
		return false;
	}

	/**
	 * Return whether the device has been booted into safe mode.
	 */
	public boolean isSafeMode() {
		return false;
	}

	/**
	 * Attempts to move package resources from internal to external media or vice versa.
	 * Since this may take a little while, the result will
	 * be posted back to the given observer.   This call may fail if the calling context
	 * lacks the {@link android.Manifest.permission#MOVE_PACKAGE} permission, if the
	 * named package cannot be found, or if the named package is a "system package".
	 *
	 * @param packageName The name of the package to delete
	 * @param observer An observer callback to get notified when the package move is
	 * complete. {@link android.content.pm.IPackageMoveObserver#packageMoved(boolean)} will be
	 * called when that happens.  observer may be null to indicate that no callback is desired.
	 * @param flags To indicate install location {@link #MOVE_INTERNAL} or
	 * {@link #MOVE_EXTERNAL_MEDIA}
	 *
	 * @hide
	 */
	public void movePackage(String packageName, IPackageMoveObserver observer, int flags) {
		return;
	};

	/**
	 * Returns the device identity that verifiers can use to associate their scheme to a particular
	 * device. This should not be used by anything other than a package verifier.
	 *
	 * @return identity that uniquely identifies current device
	 * @hide
	 */
	public VerifierDeviceIdentity getVerifierDeviceIdentity() {
		return null;
	}

	/**
	 * Returns the data directory for a particular user and package, given the uid of the package.
	 * @param uid uid of the package, including the userId and appId
	 * @param packageName name of the package
	 * @return the user-specific data directory for the package
	 * @hide
	 */
	public static String getDataDirForUser(int userId, String packageName) {
		// TODO: This should be shared with Installer's knowledge of user directory
		return Environment.getDataDirectory().toString() + "/user/" + userId + "/" + packageName;
	}

	public PackageInstaller getPackageInstaller() {
		AtlLoadedApp primary = AtlLoadedApp.getPrimaryApplication();
		return new PackageInstaller(AtlPackageInstallerService.getInstance(), primary.pkg.packageName, null, UserHandle.myUserId());
	}

	public boolean canRequestPackageInstalls() {
		return AtlPackageInstallerService.canInstall();
	}

	// generated stubs
	public boolean hasSigningCertificate(String packageName, byte[] certificate, int type) {
		PackageInfo info;
		try {
			info = getPackageInfo(packageName, GET_SIGNING_CERTIFICATES);
		} catch (NameNotFoundException e) {
			return false;
		}
		if (info.signingInfo == null || info.signingInfo.hasMultipleSigners())
			return false;
		byte[] signer = info.signingInfo.getApkContentsSigners()[0].toByteArray();
		if (type == CERT_INPUT_SHA256)
			signer = android.util.PackageUtils.computeSha256DigestBytes(signer);
		else if (type != CERT_INPUT_RAW_X509)
			return false;
		return java.util.Arrays.equals(signer, certificate);
	}
	public boolean isAutoRevokeWhitelisted() { return false; }
	public boolean isPermissionRevokedByPolicy(java.lang.String a0, java.lang.String a1) { return false; }

	public static final int MATCH_UNINSTALLED_PACKAGES = 0x00002000;
	public static final int MATCH_DISABLED_UNTIL_USED_COMPONENTS = 0x00008000;
	public static final int MATCH_DIRECT_BOOT_UNAWARE = 0x00040000;
	public static final int MATCH_DIRECT_BOOT_AWARE = 0x00080000;
	public static final int MATCH_SYSTEM_ONLY = 0x00100000;
	public static final int MATCH_DIRECT_BOOT_AUTO = 0x10000000;
	public static final int MATCH_DEBUG_TRIAGED_MISSING = MATCH_DIRECT_BOOT_AUTO;
	public static final int MATCH_HIDDEN_UNTIL_INSTALLED_COMPONENTS =  0x20000000;
	public static final String FEATURE_FINGERPRINT = "android.hardware.fingerprint";
	public static final String FEATURE_PICTURE_IN_PICTURE = "android.software.picture_in_picture";
	public static final String FEATURE_AUTOFILL = "android.software.autofill";

	public static final int VERSION_CODE_HIGHEST = -1;
	public static final boolean APPLY_DEFAULT_TO_DEVICE_PROTECTED_STORAGE = true;

	@Retention(RetentionPolicy.SOURCE)
	public @interface PackageInfoFlags {}

	@Retention(RetentionPolicy.SOURCE)
	public @interface ComponentInfoFlags {}

	@Retention(RetentionPolicy.SOURCE)
	public @interface PermissionResult {}

	public Drawable getUserBadgedIcon(Drawable drawable, UserHandle user) {
		return drawable;
	}

	public Drawable loadItemIcon(PackageItemInfo itemInfo, ApplicationInfo appInfo) {
		return loadUnbadgedItemIcon(itemInfo, appInfo);
	}

	public Drawable loadUnbadgedItemIcon(PackageItemInfo itemInfo, ApplicationInfo appInfo) {
		Drawable icon = itemInfo.icon != 0 ? getDrawable(itemInfo.packageName, itemInfo.icon, appInfo) : null;
		return icon != null ? icon : itemInfo.loadDefaultIcon(this);
	}

	public boolean isDefaultApplicationIcon(Drawable drawable) {
		int id = drawable instanceof AdaptiveIconDrawable ? ((AdaptiveIconDrawable) drawable).getSourceDrawableResId() : Resources.ID_NULL;
		return id == com.android.internal.R.mipmap.sym_def_app_icon
		    || id == com.android.internal.R.drawable.sym_def_app_icon
		    || id == com.android.internal.R.drawable.sym_app_on_sd_unavailable_icon;
	}

	public int getUserId() {
		return UserHandle.myUserId();
	}

	public String getDefaultTextClassifierPackageName() {
		return null;
	}

	public static final int INSTALL_REQUEST_DOWNGRADE = 0x00000080;
	public static final int INSTALL_GRANT_RUNTIME_PERMISSIONS = 0x00000100;
	public static final int INSTALL_ALL_WHITELIST_RESTRICTED_PERMISSIONS = 0x00400000;
	public static final int INSTALL_FORCE_VOLUME_UUID = 0x00000200;
	public static final int INSTALL_FORCE_PERMISSION_PROMPT = 0x00000400;
	public static final int INSTALL_INSTANT_APP = 0x00000800;
	public static final int INSTALL_DONT_KILL_APP = 0x00001000;
	public static final int INSTALL_FULL_APP = 0x00004000;
	public static final int INSTALL_ALLOCATE_AGGRESSIVE = 0x00008000;
	public static final int INSTALL_VIRTUAL_PRELOAD = 0x00010000;
	public static final int INSTALL_APEX = 0x00020000;
	public static final int INSTALL_ENABLE_ROLLBACK = 0x00040000;
	public static final int INSTALL_DISABLE_VERIFICATION = 0x00080000;
	public static final int INSTALL_STAGED = 0x00200000;
	public static final int INSTALL_DISABLE_ALLOWED_APEX_UPDATE_CHECK = 0x00400000;
	public static final int INSTALL_REASON_UNKNOWN = 0;
	public static final int INSTALL_REASON_POLICY = 1;
	public static final int INSTALL_REASON_DEVICE_RESTORE = 2;
	public static final int INSTALL_REASON_DEVICE_SETUP = 3;
	public static final int INSTALL_REASON_USER = 4;
	public static final int INSTALL_REASON_ROLLBACK = 5;
	public static final int INSTALL_SCENARIO_DEFAULT = 0;
	public static final int INSTALL_SCENARIO_FAST = 1;
	public static final int INSTALL_SCENARIO_BULK = 2;
	public static final int INSTALL_SCENARIO_BULK_SECONDARY = 3;
	public static final int INSTALL_UNKNOWN = 0;
	public static final int INSTALL_FAILED_PERMISSION_MODEL_DOWNGRADE = -26;
	public static final int INSTALL_FAILED_SANDBOX_VERSION_DOWNGRADE = -27;
	public static final int INSTALL_FAILED_MISSING_SPLIT = -28;
	public static final int INSTALL_FAILED_DUPLICATE_PERMISSION = -112;
	public static final int INSTALL_FAILED_NO_MATCHING_ABIS = -113;
	public static final int INSTALL_FAILED_ABORTED = -115;
	public static final int INSTALL_FAILED_SESSION_INVALID = -116;
	public static final int INSTALL_FAILED_BAD_DEX_METADATA = -117;
	public static final int INSTALL_FAILED_BAD_SIGNATURE = -118;
	public static final int INSTALL_FAILED_OTHER_STAGED_SESSION_IN_PROGRESS = -119;
	public static final int INSTALL_FAILED_MULTIPACKAGE_INCONSISTENCY = -120;
	public static final int INSTALL_FAILED_WRONG_INSTALLED_VERSION = -121;
	public static final int INSTALL_FAILED_PROCESS_NOT_DEFINED = -122;
	public static final int INSTALL_PARSE_FAILED_ONLY_COREAPP_ALLOWED = -123;
	public static final int INSTALL_PARSE_FAILED_RESOURCES_ARSC_COMPRESSED = -124;
	public static final int INSTALL_PARSE_FAILED_SKIPPED = -125;
	public static final int INSTALL_FAILED_DUPLICATE_PERMISSION_GROUP = -126;
	public static final int INSTALL_FAILED_BAD_PERMISSION_GROUP = -127;
	public static final int DELETE_DONT_KILL_APP = 0x00000008;
	public static final int DELETE_CHATTY = 0x80000000;
	public static final int DELETE_FAILED_OWNER_BLOCKED = -4;
	public static final int DELETE_FAILED_ABORTED = -5;
	public static final int DELETE_FAILED_USED_SHARED_LIBRARY = -6;
	public static final int DELETE_FAILED_APP_PINNED = -7;

	@Retention(RetentionPolicy.SOURCE)
	public @interface DeleteFlags {}

	@Retention(RetentionPolicy.SOURCE)
	public @interface InstallReason {}

	@Retention(RetentionPolicy.SOURCE)
	public @interface InstallScenario {}

	public @interface RollbackDataPolicy {
		int RESTORE = 0;
		int WIPE = 1;
		int RETAIN = 2;
	}

	public static String installStatusToString(int status, @Nullable String msg) {
		final String str = installStatusToString(status);
		if (msg != null) {
			return str + ": " + msg;
		} else {
			return str;
		}
	}

	public static String installStatusToString(int status) {
		switch (status) {
			case INSTALL_SUCCEEDED: return "INSTALL_SUCCEEDED";
			case INSTALL_FAILED_ALREADY_EXISTS: return "INSTALL_FAILED_ALREADY_EXISTS";
			case INSTALL_FAILED_INVALID_APK: return "INSTALL_FAILED_INVALID_APK";
			case INSTALL_FAILED_INVALID_URI: return "INSTALL_FAILED_INVALID_URI";
			case INSTALL_FAILED_INSUFFICIENT_STORAGE: return "INSTALL_FAILED_INSUFFICIENT_STORAGE";
			case INSTALL_FAILED_DUPLICATE_PACKAGE: return "INSTALL_FAILED_DUPLICATE_PACKAGE";
			case INSTALL_FAILED_NO_SHARED_USER: return "INSTALL_FAILED_NO_SHARED_USER";
			case INSTALL_FAILED_UPDATE_INCOMPATIBLE: return "INSTALL_FAILED_UPDATE_INCOMPATIBLE";
			case INSTALL_FAILED_SHARED_USER_INCOMPATIBLE: return "INSTALL_FAILED_SHARED_USER_INCOMPATIBLE";
			case INSTALL_FAILED_MISSING_SHARED_LIBRARY: return "INSTALL_FAILED_MISSING_SHARED_LIBRARY";
			case INSTALL_FAILED_REPLACE_COULDNT_DELETE: return "INSTALL_FAILED_REPLACE_COULDNT_DELETE";
			case INSTALL_FAILED_DEXOPT: return "INSTALL_FAILED_DEXOPT";
			case INSTALL_FAILED_OLDER_SDK: return "INSTALL_FAILED_OLDER_SDK";
			case INSTALL_FAILED_CONFLICTING_PROVIDER: return "INSTALL_FAILED_CONFLICTING_PROVIDER";
			case INSTALL_FAILED_NEWER_SDK: return "INSTALL_FAILED_NEWER_SDK";
			case INSTALL_FAILED_TEST_ONLY: return "INSTALL_FAILED_TEST_ONLY";
			case INSTALL_FAILED_CPU_ABI_INCOMPATIBLE: return "INSTALL_FAILED_CPU_ABI_INCOMPATIBLE";
			case INSTALL_FAILED_MISSING_FEATURE: return "INSTALL_FAILED_MISSING_FEATURE";
			case INSTALL_FAILED_CONTAINER_ERROR: return "INSTALL_FAILED_CONTAINER_ERROR";
			case INSTALL_FAILED_INVALID_INSTALL_LOCATION: return "INSTALL_FAILED_INVALID_INSTALL_LOCATION";
			case INSTALL_FAILED_MEDIA_UNAVAILABLE: return "INSTALL_FAILED_MEDIA_UNAVAILABLE";
			case INSTALL_FAILED_VERIFICATION_TIMEOUT: return "INSTALL_FAILED_VERIFICATION_TIMEOUT";
			case INSTALL_FAILED_VERIFICATION_FAILURE: return "INSTALL_FAILED_VERIFICATION_FAILURE";
			case INSTALL_FAILED_PACKAGE_CHANGED: return "INSTALL_FAILED_PACKAGE_CHANGED";
			case INSTALL_FAILED_UID_CHANGED: return "INSTALL_FAILED_UID_CHANGED";
			case INSTALL_FAILED_VERSION_DOWNGRADE: return "INSTALL_FAILED_VERSION_DOWNGRADE";
			case INSTALL_PARSE_FAILED_NOT_APK: return "INSTALL_PARSE_FAILED_NOT_APK";
			case INSTALL_PARSE_FAILED_BAD_MANIFEST: return "INSTALL_PARSE_FAILED_BAD_MANIFEST";
			case INSTALL_PARSE_FAILED_UNEXPECTED_EXCEPTION: return "INSTALL_PARSE_FAILED_UNEXPECTED_EXCEPTION";
			case INSTALL_PARSE_FAILED_NO_CERTIFICATES: return "INSTALL_PARSE_FAILED_NO_CERTIFICATES";
			case INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES: return "INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES";
			case INSTALL_PARSE_FAILED_CERTIFICATE_ENCODING: return "INSTALL_PARSE_FAILED_CERTIFICATE_ENCODING";
			case INSTALL_PARSE_FAILED_BAD_PACKAGE_NAME: return "INSTALL_PARSE_FAILED_BAD_PACKAGE_NAME";
			case INSTALL_PARSE_FAILED_BAD_SHARED_USER_ID: return "INSTALL_PARSE_FAILED_BAD_SHARED_USER_ID";
			case INSTALL_PARSE_FAILED_MANIFEST_MALFORMED: return "INSTALL_PARSE_FAILED_MANIFEST_MALFORMED";
			case INSTALL_PARSE_FAILED_MANIFEST_EMPTY: return "INSTALL_PARSE_FAILED_MANIFEST_EMPTY";
			case INSTALL_FAILED_INTERNAL_ERROR: return "INSTALL_FAILED_INTERNAL_ERROR";
			case INSTALL_FAILED_USER_RESTRICTED: return "INSTALL_FAILED_USER_RESTRICTED";
			case INSTALL_FAILED_DUPLICATE_PERMISSION: return "INSTALL_FAILED_DUPLICATE_PERMISSION";
			case INSTALL_FAILED_NO_MATCHING_ABIS: return "INSTALL_FAILED_NO_MATCHING_ABIS";
			case INSTALL_FAILED_ABORTED: return "INSTALL_FAILED_ABORTED";
			case INSTALL_FAILED_BAD_DEX_METADATA: return "INSTALL_FAILED_BAD_DEX_METADATA";
			case INSTALL_FAILED_MISSING_SPLIT: return "INSTALL_FAILED_MISSING_SPLIT";
			case INSTALL_FAILED_BAD_SIGNATURE: return "INSTALL_FAILED_BAD_SIGNATURE";
			case INSTALL_FAILED_WRONG_INSTALLED_VERSION: return "INSTALL_FAILED_WRONG_INSTALLED_VERSION";
			case INSTALL_FAILED_PROCESS_NOT_DEFINED: return "INSTALL_FAILED_PROCESS_NOT_DEFINED";
			case INSTALL_FAILED_SESSION_INVALID: return "INSTALL_FAILED_SESSION_INVALID";
			default: return Integer.toString(status);
		}
	}

	public static int installStatusToPublicStatus(int status) {
		switch (status) {
			case INSTALL_SUCCEEDED: return PackageInstaller.STATUS_SUCCESS;
			case INSTALL_FAILED_ALREADY_EXISTS: return PackageInstaller.STATUS_FAILURE_CONFLICT;
			case INSTALL_FAILED_INVALID_APK: return PackageInstaller.STATUS_FAILURE_INVALID;
			case INSTALL_FAILED_INVALID_URI: return PackageInstaller.STATUS_FAILURE_INVALID;
			case INSTALL_FAILED_INSUFFICIENT_STORAGE: return PackageInstaller.STATUS_FAILURE_STORAGE;
			case INSTALL_FAILED_DUPLICATE_PACKAGE: return PackageInstaller.STATUS_FAILURE_CONFLICT;
			case INSTALL_FAILED_NO_SHARED_USER: return PackageInstaller.STATUS_FAILURE_CONFLICT;
			case INSTALL_FAILED_UPDATE_INCOMPATIBLE: return PackageInstaller.STATUS_FAILURE_CONFLICT;
			case INSTALL_FAILED_SHARED_USER_INCOMPATIBLE: return PackageInstaller.STATUS_FAILURE_CONFLICT;
			case INSTALL_FAILED_MISSING_SHARED_LIBRARY: return PackageInstaller.STATUS_FAILURE_INCOMPATIBLE;
			case INSTALL_FAILED_REPLACE_COULDNT_DELETE: return PackageInstaller.STATUS_FAILURE_CONFLICT;
			case INSTALL_FAILED_DEXOPT: return PackageInstaller.STATUS_FAILURE_INVALID;
			case INSTALL_FAILED_OLDER_SDK: return PackageInstaller.STATUS_FAILURE_INCOMPATIBLE;
			case INSTALL_FAILED_CONFLICTING_PROVIDER: return PackageInstaller.STATUS_FAILURE_CONFLICT;
			case INSTALL_FAILED_NEWER_SDK: return PackageInstaller.STATUS_FAILURE_INCOMPATIBLE;
			case INSTALL_FAILED_TEST_ONLY: return PackageInstaller.STATUS_FAILURE_INVALID;
			case INSTALL_FAILED_CPU_ABI_INCOMPATIBLE: return PackageInstaller.STATUS_FAILURE_INCOMPATIBLE;
			case INSTALL_FAILED_MISSING_FEATURE: return PackageInstaller.STATUS_FAILURE_INCOMPATIBLE;
			case INSTALL_FAILED_CONTAINER_ERROR: return PackageInstaller.STATUS_FAILURE_STORAGE;
			case INSTALL_FAILED_INVALID_INSTALL_LOCATION: return PackageInstaller.STATUS_FAILURE_STORAGE;
			case INSTALL_FAILED_MEDIA_UNAVAILABLE: return PackageInstaller.STATUS_FAILURE_STORAGE;
			case INSTALL_FAILED_VERIFICATION_TIMEOUT: return PackageInstaller.STATUS_FAILURE_ABORTED;
			case INSTALL_FAILED_VERIFICATION_FAILURE: return PackageInstaller.STATUS_FAILURE_ABORTED;
			case INSTALL_FAILED_PACKAGE_CHANGED: return PackageInstaller.STATUS_FAILURE_INVALID;
			case INSTALL_FAILED_UID_CHANGED: return PackageInstaller.STATUS_FAILURE_INVALID;
			case INSTALL_FAILED_VERSION_DOWNGRADE: return PackageInstaller.STATUS_FAILURE_INVALID;
			case INSTALL_FAILED_PERMISSION_MODEL_DOWNGRADE: return PackageInstaller.STATUS_FAILURE_INVALID;
			case INSTALL_PARSE_FAILED_NOT_APK: return PackageInstaller.STATUS_FAILURE_INVALID;
			case INSTALL_PARSE_FAILED_BAD_MANIFEST: return PackageInstaller.STATUS_FAILURE_INVALID;
			case INSTALL_PARSE_FAILED_UNEXPECTED_EXCEPTION: return PackageInstaller.STATUS_FAILURE_INVALID;
			case INSTALL_PARSE_FAILED_NO_CERTIFICATES: return PackageInstaller.STATUS_FAILURE_INVALID;
			case INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES: return PackageInstaller.STATUS_FAILURE_INVALID;
			case INSTALL_PARSE_FAILED_CERTIFICATE_ENCODING: return PackageInstaller.STATUS_FAILURE_INVALID;
			case INSTALL_PARSE_FAILED_BAD_PACKAGE_NAME: return PackageInstaller.STATUS_FAILURE_INVALID;
			case INSTALL_PARSE_FAILED_BAD_SHARED_USER_ID: return PackageInstaller.STATUS_FAILURE_INVALID;
			case INSTALL_PARSE_FAILED_MANIFEST_MALFORMED: return PackageInstaller.STATUS_FAILURE_INVALID;
			case INSTALL_PARSE_FAILED_MANIFEST_EMPTY: return PackageInstaller.STATUS_FAILURE_INVALID;
			case INSTALL_FAILED_BAD_DEX_METADATA: return PackageInstaller.STATUS_FAILURE_INVALID;
			case INSTALL_FAILED_BAD_SIGNATURE: return PackageInstaller.STATUS_FAILURE_INVALID;
			case INSTALL_FAILED_INTERNAL_ERROR: return PackageInstaller.STATUS_FAILURE;
			case INSTALL_FAILED_USER_RESTRICTED: return PackageInstaller.STATUS_FAILURE_INCOMPATIBLE;
			case INSTALL_FAILED_DUPLICATE_PERMISSION: return PackageInstaller.STATUS_FAILURE_CONFLICT;
			case INSTALL_FAILED_NO_MATCHING_ABIS: return PackageInstaller.STATUS_FAILURE_INCOMPATIBLE;
			case INSTALL_FAILED_ABORTED: return PackageInstaller.STATUS_FAILURE_ABORTED;
			case INSTALL_FAILED_MISSING_SPLIT: return PackageInstaller.STATUS_FAILURE_INCOMPATIBLE;
			default: return PackageInstaller.STATUS_FAILURE;
		}
	}

	public static String deleteStatusToString(int status, @Nullable String msg) {
		final String str = deleteStatusToString(status);
		if (msg != null) {
			return str + ": " + msg;
		} else {
			return str;
		}
	}

	public static String deleteStatusToString(int status) {
		switch (status) {
			case DELETE_SUCCEEDED: return "DELETE_SUCCEEDED";
			case DELETE_FAILED_INTERNAL_ERROR: return "DELETE_FAILED_INTERNAL_ERROR";
			case DELETE_FAILED_DEVICE_POLICY_MANAGER: return "DELETE_FAILED_DEVICE_POLICY_MANAGER";
			case DELETE_FAILED_USER_RESTRICTED: return "DELETE_FAILED_USER_RESTRICTED";
			case DELETE_FAILED_OWNER_BLOCKED: return "DELETE_FAILED_OWNER_BLOCKED";
			case DELETE_FAILED_ABORTED: return "DELETE_FAILED_ABORTED";
			case DELETE_FAILED_USED_SHARED_LIBRARY: return "DELETE_FAILED_USED_SHARED_LIBRARY";
			case DELETE_FAILED_APP_PINNED: return "DELETE_FAILED_APP_PINNED";
			default: return Integer.toString(status);
		}
	}

	public static int deleteStatusToPublicStatus(int status) {
		switch (status) {
			case DELETE_SUCCEEDED: return PackageInstaller.STATUS_SUCCESS;
			case DELETE_FAILED_INTERNAL_ERROR: return PackageInstaller.STATUS_FAILURE;
			case DELETE_FAILED_DEVICE_POLICY_MANAGER: return PackageInstaller.STATUS_FAILURE_BLOCKED;
			case DELETE_FAILED_USER_RESTRICTED: return PackageInstaller.STATUS_FAILURE_BLOCKED;
			case DELETE_FAILED_OWNER_BLOCKED: return PackageInstaller.STATUS_FAILURE_BLOCKED;
			case DELETE_FAILED_ABORTED: return PackageInstaller.STATUS_FAILURE_ABORTED;
			case DELETE_FAILED_USED_SHARED_LIBRARY: return PackageInstaller.STATUS_FAILURE_CONFLICT;
			case DELETE_FAILED_APP_PINNED: return PackageInstaller.STATUS_FAILURE_BLOCKED;
			default: return PackageInstaller.STATUS_FAILURE;
		}
	}

	/** @hide */
	public ApplicationInfo getApplicationInfoAsUser(String packageName, int flags, int userId) throws NameNotFoundException {
		return getApplicationInfo(packageName, flags);
	}
}
