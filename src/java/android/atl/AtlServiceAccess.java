package android.atl;

import android.accessibilityservice.AccessibilityService;
import android.app.Activity;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import com.android.server.accessibility.AtlAccessibilityManagerService;
import com.android.server.notification.AtlNotificationListeners;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The page of the Android settings on which the user gives an app service access to the accessibility events or to the
 * notifications. The TV has no such page. The choice is in Settings.Secure, as on Android.
 */
public final class AtlServiceAccess extends Activity {
	public static final String ACCESSIBILITY_SERVICES = "enabled_accessibility_services";
	public static final String NOTIFICATION_LISTENERS = "enabled_notification_listeners";

	private static final String ACCESSIBILITY_DETAILS = "android.settings.ACCESSIBILITY_DETAILS_SETTINGS";
	private static final String LISTENERS = "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS";
	private static final String LISTENER_DETAIL = "android.settings.NOTIFICATION_LISTENER_DETAIL_SETTINGS";

	private String setting;
	private List<ResolveInfo> services;
	private ArrayAdapter<ResolveInfo> adapter;

	private static String settingOf(Intent intent) {
		if (intent.getAction() == null)
			return null;
		switch (intent.getAction()) {
			case Settings.ACTION_ACCESSIBILITY_SETTINGS:
			case ACCESSIBILITY_DETAILS:
				return ACCESSIBILITY_SERVICES;
			case LISTENERS:
			case LISTENER_DETAIL:
				return NOTIFICATION_LISTENERS;
			default:
				return null;
		}
	}

	/** Gives false for an app without such a service. Its user wants the settings of the TV. */
	public static boolean handles(Context context, Intent intent) {
		String setting = intent.getComponent() == null ? settingOf(intent) : null;
		return setting != null && !installed(context, setting).isEmpty();
	}

	/** The services of this app, because a service of another app does not run in this process. */
	public static List<ResolveInfo> installed(Context context, String setting) {
		boolean accessibility = setting.equals(ACCESSIBILITY_SERVICES);
		String action = accessibility ? AccessibilityService.SERVICE_INTERFACE : NotificationListenerService.SERVICE_INTERFACE;
		String permission = accessibility ? "android.permission.BIND_ACCESSIBILITY_SERVICE" : "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE";
		List<ResolveInfo> result = new ArrayList<>();
		for (ResolveInfo info : context.getPackageManager().queryIntentServices(new Intent(action).setPackage(context.getPackageName()), PackageManager.GET_META_DATA)) {
			if (permission.equals(info.serviceInfo.permission))
				result.add(info);
		}
		return result;
	}

	private static ComponentName componentOf(ResolveInfo info) {
		return new ComponentName(info.serviceInfo.packageName, info.serviceInfo.name);
	}

	public static Set<ComponentName> enabled(Context context, String setting) {
		Set<ComponentName> result = new LinkedHashSet<>();
		String value = Settings.Secure.getString(context.getContentResolver(), setting);
		if (!TextUtils.isEmpty(value)) {
			for (String name : value.split(":")) {
				ComponentName component = ComponentName.unflattenFromString(name);
				if (component != null)
					result.add(component);
			}
		}
		return result;
	}

	/** The installed services that the user enabled. */
	public static List<ResolveInfo> active(Context context, String setting) {
		Set<ComponentName> enabled = enabled(context, setting);
		List<ResolveInfo> result = installed(context, setting);
		result.removeIf(info -> !enabled.contains(componentOf(info)));
		return result;
	}

	public static void setEnabled(Context context, String setting, ComponentName component, boolean on) {
		Set<ComponentName> enabled = enabled(context, setting);
		if (!(on ? enabled.add(component) : enabled.remove(component)))
			return;
		List<String> names = new ArrayList<>();
		for (ComponentName name : enabled)
			names.add(name.flattenToString());
		ContentResolver resolver = context.getContentResolver();
		if (setting.equals(ACCESSIBILITY_SERVICES))
			Settings.Secure.putString(resolver, "accessibility_enabled", names.isEmpty() ? "0" : "1");
		Settings.Secure.putString(resolver, setting, TextUtils.join(":", names));
	}

	/** Connects the enabled services when the app starts. */
	public static void start(Context context) {
		if (!installed(context, ACCESSIBILITY_SERVICES).isEmpty())
			AtlAccessibilityManagerService.getInstance().watchServices(context);
		if (!installed(context, NOTIFICATION_LISTENERS).isEmpty())
			AtlNotificationListeners.watch(context);
	}

	private static TextView text(Context context, float size, boolean strong, int color) {
		TextView view = new TextView(context);
		view.setTextSize(size);
		AtlBar.style(view, strong, color);
		return view;
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		setting = settingOf(getIntent());
		services = setting == null ? new ArrayList<>() : installed(this, setting);

		LinearLayout layout = new LinearLayout(this);
		layout.setOrientation(LinearLayout.VERTICAL);
		layout.setBackgroundColor(AtlBar.PAGE);
		layout.setPadding(48, 32, 48, 32);
		TextView title = text(this, 26, true, Color.WHITE);
		title.setText(NOTIFICATION_LISTENERS.equals(setting) ? "Notification access" : "Accessibility services");
		title.setPadding(32, 0, 32, 24);
		layout.addView(title);

		adapter = new ArrayAdapter<ResolveInfo>(this, 0, services) {
			@Override
			public View getView(int position, View convertView, ViewGroup parent) {
				ResolveInfo info = getItem(position);
				LinearLayout row = new LinearLayout(AtlServiceAccess.this);
				row.setOrientation(LinearLayout.VERTICAL);
				row.setPadding(32, 20, 32, 20);
				TextView name = text(AtlServiceAccess.this, 20, false, Color.WHITE);
				boolean on = enabled(AtlServiceAccess.this, setting).contains(componentOf(info));
				name.setText(info.loadLabel(getPackageManager()) + ": " + (on ? "On" : "Off"));
				row.addView(name);
				TextView detail = text(AtlServiceAccess.this, 14, false, AtlBar.SOFT);
				detail.setText(describe(info));
				row.addView(detail);
				return row;
			}
		};
		ListView list = new ListView(this);
		list.setAdapter(adapter);
		list.setOnItemClickListener((parent, view, position, id) -> {
			ComponentName component = componentOf(services.get(position));
			setEnabled(this, setting, component, !enabled(this, setting).contains(component));
			adapter.notifyDataSetChanged();
		});
		layout.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
		setContentView(layout);
		list.requestFocus();
	}

	private String describe(ResolveInfo info) {
		if (NOTIFICATION_LISTENERS.equals(setting))
			return "The service can read and dismiss the notifications of this app.";
		return AtlAccessibilityManagerService.getInstance().describe(this, info);
	}
}
