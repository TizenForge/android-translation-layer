package android.content.pm;

import android.app.AppGlobals;
import android.os.RemoteException;
import com.android.server.pm.AtlPackageInstallerService;

// The part of the interface that the framework classes use.
public class IPackageManager {
	public void setSplashScreenTheme(String packageName, String themeName, int userId) throws RemoteException {}

	public IPackageInstaller getPackageInstaller() throws RemoteException {
		return AtlPackageInstallerService.getInstance();
	}

	public ApplicationInfo getApplicationInfo(String packageName, int flags, int userId) throws RemoteException {
		ApplicationInfo info = AppGlobals.getInitialApplication().getApplicationInfo();
		return info.packageName.equals(packageName) ? info : null;
	}
}
