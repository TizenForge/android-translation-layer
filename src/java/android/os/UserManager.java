package android.os;

import android.annotation.UserIdInt;

public class UserManager {
	public static final String DISALLOW_MODIFY_ACCOUNTS = "no_modify_accounts";
	public static final String DISALLOW_CONFIG_WIFI = "no_config_wifi";
	public static final String DISALLOW_CONFIG_LOCALE = "no_config_locale";
	public static final String DISALLOW_INSTALL_APPS = "no_install_apps";
	public static final String DISALLOW_UNINSTALL_APPS = "no_uninstall_apps";
	public static final String DISALLOW_SHARE_LOCATION = "no_share_location";
	public static final String DISALLOW_AIRPLANE_MODE = "no_airplane_mode";
	public static final String DISALLOW_CONFIG_BRIGHTNESS = "no_config_brightness";
	public static final String DISALLOW_AMBIENT_DISPLAY = "no_ambient_display";
	public static final String DISALLOW_CONFIG_SCREEN_TIMEOUT = "no_config_screen_timeout";
	public static final String DISALLOW_INSTALL_UNKNOWN_SOURCES = "no_install_unknown_sources";
	public static final String DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY = "no_install_unknown_sources_globally";
	public static final String DISALLOW_CONFIG_BLUETOOTH = "no_config_bluetooth";
	public static final String DISALLOW_BLUETOOTH = "no_bluetooth";
	public static final String DISALLOW_BLUETOOTH_SHARING = "no_bluetooth_sharing";
	public static final String DISALLOW_USB_FILE_TRANSFER = "no_usb_file_transfer";
	public static final String DISALLOW_CONFIG_CREDENTIALS = "no_config_credentials";
	public static final String DISALLOW_REMOVE_USER = "no_remove_user";
	public static final String DISALLOW_REMOVE_MANAGED_PROFILE = "no_remove_managed_profile";
	public static final String DISALLOW_DEBUGGING_FEATURES = "no_debugging_features";
	public static final String DISALLOW_CONFIG_VPN = "no_config_vpn";
	public static final String DISALLOW_CONFIG_LOCATION = "no_config_location";
	public static final String DISALLOW_CONFIG_DATE_TIME = "no_config_date_time";
	public static final String DISALLOW_CONFIG_TETHERING = "no_config_tethering";
	public static final String DISALLOW_NETWORK_RESET = "no_network_reset";
	public static final String DISALLOW_FACTORY_RESET = "no_factory_reset";
	public static final String DISALLOW_ADD_USER = "no_add_user";
	public static final String DISALLOW_ADD_MANAGED_PROFILE = "no_add_managed_profile";
	public static final String DISALLOW_CONFIG_CELL_BROADCASTS = "no_config_cell_broadcasts";
	public static final String DISALLOW_CONFIG_MOBILE_NETWORKS = "no_config_mobile_networks";
	public static final String DISALLOW_APPS_CONTROL = "no_control_apps";
	public static final String DISALLOW_MOUNT_PHYSICAL_MEDIA = "no_physical_media";
	public static final String DISALLOW_UNMUTE_MICROPHONE = "no_unmute_microphone";
	public static final String DISALLOW_ADJUST_VOLUME = "no_adjust_volume";
	public static final String DISALLOW_OUTGOING_CALLS = "no_outgoing_calls";
	public static final String DISALLOW_SMS = "no_sms";
	public static final String DISALLOW_FUN = "no_fun";
	public static final String DISALLOW_CREATE_WINDOWS = "no_create_windows";
	public static final String DISALLOW_SYSTEM_ERROR_DIALOGS = "no_system_error_dialogs";
	public static final String DISALLOW_CROSS_PROFILE_COPY_PASTE = "no_cross_profile_copy_paste";
	public static final String DISALLOW_OUTGOING_BEAM = "no_outgoing_beam";
	public static final String DISALLOW_WALLPAPER = "no_wallpaper";
	public static final String DISALLOW_SET_WALLPAPER = "no_set_wallpaper";
	public static final String DISALLOW_SAFE_BOOT = "no_safe_boot";
	public static final String DISALLOW_RECORD_AUDIO = "no_record_audio";
	public static final String DISALLOW_RUN_IN_BACKGROUND = "no_run_in_background";
	public static final String DISALLOW_CAMERA = "no_camera";
	public static final String DISALLOW_UNMUTE_DEVICE = "disallow_unmute_device";
	public static final String DISALLOW_DATA_ROAMING = "no_data_roaming";
	public static final String DISALLOW_SET_USER_ICON = "no_set_user_icon";
	public static final String DISALLOW_OEM_UNLOCK = "no_oem_unlock";
	public static final String DISALLOW_UNIFIED_PASSWORD = "no_unified_password";
	public static final String DISALLOW_AUTOFILL = "no_autofill";
	public static final String DISALLOW_CONTENT_CAPTURE = "no_content_capture";
	public static final String DISALLOW_CONTENT_SUGGESTIONS = "no_content_suggestions";
	public static final String DISALLOW_USER_SWITCH = "no_user_switch";
	public static final String DISALLOW_SHARE_INTO_MANAGED_PROFILE = "no_sharing_into_profile";
	public static final String DISALLOW_PRINTING = "no_printing";
	public static final String DISALLOW_CONFIG_PRIVATE_DNS = "disallow_config_private_dns";
	public static final String DISALLOW_MICROPHONE_TOGGLE = "disallow_microphone_toggle";
	public static final String DISALLOW_CAMERA_TOGGLE = "disallow_camera_toggle";
	public static final String DISALLOW_BIOMETRIC = "disallow_biometric";

	public boolean isUserUnlocked() {
		return true;
	}
	public static boolean supportsMultipleUsers() {
		return false;
	}

	public long getSerialNumberForUser(UserHandle user) {
		return user.getIdentifier();
	}

	public Bundle getApplicationRestrictions(String packageName) {
		return new Bundle();
	}

	public boolean isUserRunning(UserHandle user) {
		return user.getIdentifier() == UserHandle.myUserId();
	}

	public boolean hasUserRestriction(String restrictionKey) {
		return false;
	}

	public Bundle getUserRestrictions() {
		return new Bundle();
	}

	// generated stubs
	public boolean isDemoUser() { return false; }
	public boolean isSystemUser() { return true; }

	public boolean hasBadge(@UserIdInt int userId) {
		return false;
	}

	public int getUserIconBadgeResId(@UserIdInt int userId) {
		return 0;
	}

	public int getUserBadgeColor(@UserIdInt int userId) {
		return 0;
	}
}
