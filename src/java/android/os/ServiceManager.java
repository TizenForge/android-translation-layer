/* Copyright (C) 2007 The Android Open Source Project */
package android.os;

import java.util.HashMap;

public final class ServiceManager {
	private static final HashMap<String, IBinder> services = new HashMap<>();

	private ServiceManager() {}

	// The services of the platform are objects of this process. A lookup makes the service.
	private static IBinder createService(String name) {
		switch (name) {
			case "window":
				return com.android.server.wm.AtlWindowManagerService.getInstance().asBinder();
			case "clipboard":
				return new com.android.server.clipboard.AtlClipboardService();
			case "input_method":
				return new com.android.server.inputmethod.AtlInputMethodManagerService().asBinder();
			case "media_session":
				return new com.android.server.media.AtlMediaSessionService().asBinder();
			case "media_communication":
				return new com.android.server.media.AtlMediaCommunicationService().asBinder();
			case "media_router":
				return new com.android.server.media.AtlMediaRouterService().asBinder();
			case "power":
				return new com.android.server.power.AtlPowerManagerService().asBinder();
			case "uimode":
				return com.android.server.AtlUiModeManagerService.getInstance().asBinder();
			case "thermalservice":
				return new com.android.server.power.AtlThermalService().asBinder();
			case "search":
				return new com.android.server.AtlSearchManagerService().asBinder();
			case "textservices":
				return new com.android.server.AtlTextServicesManagerService().asBinder();
			case "accessibility":
				return new com.android.server.accessibility.AtlAccessibilityManagerService().asBinder();
			case "notification":
				return com.android.server.notification.AtlNotificationManagerService.getInstance().asBinder();
			case "alarm":
				return new com.android.server.alarm.AtlAlarmManagerService().asBinder();
			case "appops":
				return new com.android.server.appop.AtlAppOpsService().asBinder();
			case "content":
				return new com.android.server.content.AtlContentService().asBinder();
			case "permission_checker":
				return new com.android.server.permission.AtlPermissionCheckerService().asBinder();
			case "uri_grants":
				return new com.android.server.uri.AtlUriGrantsManagerService().asBinder();
			case "location":
				return new com.android.server.location.AtlLocationManagerService().asBinder();
			default:
				return null;
		}
	}

	public static synchronized IBinder getService(String name) {
		IBinder service = services.get(name);
		if (service == null) {
			service = createService(name);
			if (service != null)
				services.put(name, service);
		}
		return service;
	}

	public static IBinder waitForService(String name) {
		return getService(name);
	}

	public static IBinder checkService(String name) {
		return getService(name);
	}

	public static synchronized void addService(String name, IBinder service) {
		services.put(name, service);
	}

	public static IBinder getServiceOrThrow(String name) throws ServiceNotFoundException {
		final IBinder binder = getService(name);
		if (binder != null) {
			return binder;
		} else {
			throw new ServiceNotFoundException(name);
		}
	}

	public static class ServiceNotFoundException extends Exception {
		public ServiceNotFoundException(String name) {
			super("No service published for: " + name);
		}
	}
}
