package test.junit;

import android.os.Bundle;
import android.preference.Preference;
import android.preference.PreferenceFragment;
import android.preference.PreferenceScreen;
import android.view.View;
import android.widget.ListView;

public class PreferenceFragmentTest extends FragmentCase {
	private static final EventLog clicks = new EventLog();
	private static final EventLog results = new EventLog();

	public static class SettingsActivity extends HostActivity implements PreferenceFragment.OnPreferenceStartFragmentCallback {
		@Override
		public boolean onPreferenceStartFragment(PreferenceFragment caller, Preference preference) {
			clicks.add("start:" + preference.getKey() + ":" + preference.getFragment());
			return true;
		}

		@Override
		public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
			results.add("activity:" + request);
		}
	}

	public static class SettingsFragment extends PreferenceFragment {
		@Override
		public void onCreate(Bundle state) {
			super.onCreate(state);
			addPreferencesFromResource(((HostActivity)getActivity()).find("xml", "preferences"));
		}

		@Override
		public boolean onPreferenceTreeClick(PreferenceScreen screen, Preference preference) {
			boolean handled = super.onPreferenceTreeClick(screen, preference);
			clicks.add(preference.getKey() + ":" + handled);
			return handled;
		}

		@Override
		public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
			results.add("fragment:" + request + ":" + permissions[0] + ":" + grants[0]);
		}
	}

	private final SettingsFragment fragment = new SettingsFragment();

	@Override
	Class<? extends HostActivity> activityClass() {
		return SettingsActivity.class;
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		clicks.clear();
		results.clear();
		onMain(new Runnable() {
			@Override
			public void run() {
				begin().add(android.R.id.widget_frame, fragment, "settings").commit();
				flush();
			}
		});
		getInstrumentation().waitForIdleSync();
	}

	public void testClickOfAPreferenceWithAFragment() {
		onMain(new Runnable() {
			@Override
			public void run() {
				ListView list = (ListView)fragment.getView().findViewById(android.R.id.list);
				for (int i = 0; i < list.getAdapter().getCount(); i++)
					list.performItemClick(new View(activity), i, list.getAdapter().getItemId(i));
			}
		});
		clicks.await("start:frag:test.junit.PageFragment,frag:true,plain:false");
	}

	public void testPermissionResultGoesToTheFragment() {
		onMain(new Runnable() {
			@Override
			public void run() {
				fragment.requestPermissions(new String[] {android.Manifest.permission.INTERNET}, 7);
			}
		});
		results.await("fragment:7:android.permission.INTERNET:0");
	}
}
