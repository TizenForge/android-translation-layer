package android.app.role;

import android.content.Context;
import android.content.Intent;

/** The TV has one Home app and no other roles. {@link android.atl.AtlHomeAccess} changes it. */
public final class RoleManager {
	public static final String ROLE_ASSISTANT = "android.app.role.ASSISTANT";
	public static final String ROLE_BROWSER = "android.app.role.BROWSER";
	public static final String ROLE_CALL_REDIRECTION = "android.app.role.CALL_REDIRECTION";
	public static final String ROLE_CALL_SCREENING = "android.app.role.CALL_SCREENING";
	public static final String ROLE_DIALER = "android.app.role.DIALER";
	public static final String ROLE_EMERGENCY = "android.app.role.EMERGENCY";
	public static final String ROLE_HOME = "android.app.role.HOME";
	public static final String ROLE_SMS = "android.app.role.SMS";
	public static final String ACTION_REQUEST_ROLE = "android.app.role.action.REQUEST_ROLE";

	public RoleManager(Context context) {}

	public boolean isRoleAvailable(String roleName) {
		return ROLE_HOME.equals(roleName);
	}

	public boolean isRoleHeld(String roleName) {
		return ROLE_HOME.equals(roleName) && isHome();
	}

	public Intent createRequestRoleIntent(String roleName) {
		return new Intent(ACTION_REQUEST_ROLE).setPackage("com.android.permissioncontroller").putExtra(Intent.EXTRA_ROLE_NAME, roleName);
	}

	/** @hide */
	public static boolean isHome() {
		return native_is_home();
	}

	private static native boolean native_is_home();
}
