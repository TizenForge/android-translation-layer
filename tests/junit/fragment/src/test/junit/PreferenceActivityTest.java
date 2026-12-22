package test.junit;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.preference.PreferenceActivity;
import android.preference.PreferenceFragment;
import android.test.InstrumentationTestCase;

public class PreferenceActivityTest extends InstrumentationTestCase {
	public static class HeaderActivity extends PreferenceActivity {
		@Override
		protected boolean isValidFragment(String name) {
			return true;
		}
	}

	public static class HeaderFragment extends PreferenceFragment {
	}

	private Activity start(Class<? extends Activity> type) {
		Context context = getInstrumentation().getTargetContext();
		return getInstrumentation().startActivitySync(new Intent(context, type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
	}

	public void testHeaderCannotChangeAfterTheStateIsSaved() {
		final PreferenceActivity activity = (PreferenceActivity)start(HeaderActivity.class);
		final Activity cover = start(HostActivity.class);
		new Condition() {
			@Override
			boolean met() {
				return activity.getFragmentManager().isStateSaved();
			}
		}.await();
		final String[] failure = {null};
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				failure[0] = FragmentCase.failure(new Runnable() {
					@Override
					public void run() {
						activity.switchToHeader(HeaderFragment.class.getName(), null);
					}
				});
				cover.finish();
				activity.finish();
			}
		});
		assertEquals("IllegalStateException: " + FragmentCase.STATE_SAVED, failure[0]);
	}
}
