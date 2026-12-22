package test.junit;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.test.AndroidTestCase;
import java.util.Arrays;

public class AppWidgetTest extends AndroidTestCase {
	private final StringBuilder calls = new StringBuilder();

	private final AppWidgetProvider provider = new AppWidgetProvider() {
		@Override
		public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
			assertNotNull(manager);
			calls.append("update").append(Arrays.toString(ids));
		}

		@Override
		public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
			assertNotNull(manager);
			calls.append("options").append(id).append('=').append(options.getInt("k"));
		}

		@Override
		public void onDeleted(Context context, int[] ids) {
			calls.append("deleted").append(Arrays.toString(ids));
		}

		@Override
		public void onEnabled(Context context) {
			calls.append("enabled");
		}

		@Override
		public void onDisabled(Context context) {
			calls.append("disabled");
		}

		@Override
		public void onRestored(Context context, int[] oldIds, int[] ids) {
			calls.append("restored").append(Arrays.toString(oldIds)).append(Arrays.toString(ids));
		}
	};

	private void check(String expected, Intent intent) {
		calls.setLength(0);
		provider.onReceive(getContext(), intent);
		assertEquals(expected, calls.toString());
	}

	private static Intent intent(String action) {
		return new Intent("android.appwidget.action.APPWIDGET_" + action);
	}

	public void testProviderGetsACallForEachAction() {
		Bundle options = new Bundle();
		options.putInt("k", 9);
		check("update[1, 2]", intent("UPDATE").putExtra("appWidgetIds", new int[] {1, 2}));
		check("deleted[5]", intent("DELETED").putExtra("appWidgetId", 5));
		check("options6=9", intent("UPDATE_OPTIONS").putExtra("appWidgetId", 6).putExtra("appWidgetOptions", options));
		check("enabled", intent("ENABLED"));
		check("disabled", intent("DISABLED"));
		check("restored[3][4]update[4]", intent("RESTORED").putExtra("appWidgetOldIds", new int[] {3}).putExtra("appWidgetIds", new int[] {4}));
	}

	public void testIntentWithoutWidgetsIsIgnored() {
		check("", intent("UPDATE"));
		check("", intent("DELETED"));
		check("", intent("UPDATE_OPTIONS").putExtra("appWidgetId", 7));
		check("", intent("RESTORED"));
		check("", new Intent("other"));
	}

	public void testUnknownWidgetHasNoOptions() {
		assertTrue(AppWidgetManager.getInstance(getContext()).getAppWidgetOptions(424242).isEmpty());
	}
}
