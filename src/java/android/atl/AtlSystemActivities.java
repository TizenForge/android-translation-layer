package android.atl;

import android.app.Application;
import android.app.ContextImpl;
import android.app.role.RoleManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

/** The activities that system apps supply on Android. */
public final class AtlSystemActivities {
	private static final String PACKAGE = "atl";
	private static final String BROWSER = "atl.browser";
	private static final String SETTINGS = "atl.settings";
	private static final String HOME = "atl.home";

	private AtlSystemActivities() {}

	/** The class of the page that ATL shows for the intent, or null. */
	public static String classFor(Context context, Intent intent) {
		if (AtlDocumentPicker.handles(intent))
			return AtlDocumentPicker.class.getName();
		if (AtlHomeAccess.handles(intent))
			return AtlHomeAccess.class.getName();
		if (AtlServiceAccess.handles(context, intent))
			return AtlServiceAccess.class.getName();
		if (AtlPackageInstaller.handles(intent))
			return AtlPackageInstaller.class.getName();
		if (AtlPowerDialog.handles(intent))
			return AtlPowerDialog.class.getName();
		return null;
	}

	/** These pages leave the app behind them visible. */
	public static boolean isTranslucent(String className, Intent intent) {
		return className.equals(AtlPackageInstaller.class.getName()) || className.equals(AtlPowerDialog.class.getName())
		    || (className.equals(AtlHomeAccess.class.getName()) && RoleManager.ACTION_REQUEST_ROLE.equals(intent.getAction()));
	}

	/** The intent asks for the Home app. On a TV the Home app is a Tizen app, and ATL gives its label. */
	private static boolean isHome(Intent intent) {
		return Intent.ACTION_MAIN.equals(intent.getAction()) && intent.hasCategory(Intent.CATEGORY_HOME);
	}

	/** An app can start the component that {@link #resolve} gave it. */
	public static Intent withoutPackage(Intent intent) {
		ComponentName component = intent.getComponent();
		if (!PACKAGE.equals(component != null ? component.getPackageName() : intent.getPackage()))
			return intent;
		return new Intent(intent).setComponent(null).setPackage(null);
	}

	public static ResolveInfo resolve(Intent original, int flags) {
		Intent intent = withoutPackage(original);
		Application application = AtlLoadedApp.getPrimaryApplication().getApplication();
		if (application == null || intent.getComponent() != null || intent.getPackage() != null)
			return null;
		String label = null;
		String name = classFor(application, intent);
		if (name == null && ContextImpl.isWebIntent(intent)) {
			name = BROWSER;
			label = "Browser";
		} else if (name == null && ContextImpl.isSettingsIntent(intent)) {
			name = SETTINGS;
			label = "Settings";
		} else if (name == null && isHome(intent)) {
			name = HOME;
			label = AtlTizenApps.homeLabel();
		}
		if (name == null)
			return null;
		ResolveInfo info = new ResolveInfo();
		info.isDefault = true;
		if (name.equals(BROWSER)) {
			info.match = IntentFilter.MATCH_CATEGORY_SCHEME;
			info.handleAllWebDataURI = true;
			if ((flags & PackageManager.GET_RESOLVED_FILTER) != 0) {
				info.filter = new IntentFilter(Intent.ACTION_VIEW);
				info.filter.addCategory(Intent.CATEGORY_DEFAULT);
				info.filter.addCategory(Intent.CATEGORY_BROWSABLE);
				info.filter.addDataScheme("http");
				info.filter.addDataScheme("https");
			}
		}
		info.activityInfo = new ActivityInfo();
		info.activityInfo.applicationInfo = new ApplicationInfo(AtlLoadedApp.getSystemApplication().pkg.applicationInfo);
		info.activityInfo.applicationInfo.packageName = PACKAGE;
		info.activityInfo.packageName = PACKAGE;
		info.activityInfo.processName = PACKAGE;
		info.activityInfo.name = name;
		info.activityInfo.nonLocalizedLabel = label;
		info.activityInfo.exported = true;
		info.activityInfo.enabled = true;
		return info;
	}
}
