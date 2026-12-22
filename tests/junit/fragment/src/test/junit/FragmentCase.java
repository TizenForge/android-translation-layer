package test.junit;

import android.app.Fragment;
import android.app.FragmentManager;
import android.app.FragmentTransaction;
import android.content.Intent;
import android.test.InstrumentationTestCase;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

public abstract class FragmentCase extends InstrumentationTestCase {
	static final String OPENED = "create,view,start,resume";
	static final String CLOSED = "pause,stop,destroyView,destroy,detach";
	static final String STATE_SAVED = "Can not perform this action after onSaveInstanceState";
	HostActivity activity;
	FragmentManager manager;

	Class<? extends HostActivity> activityClass() {
		return HostActivity.class;
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		PageFragment.events.clear();
		Intent intent = new Intent(getInstrumentation().getTargetContext(), activityClass());
		intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
		use((HostActivity)getInstrumentation().startActivitySync(intent));
	}

	@Override
	protected void tearDown() throws Exception {
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.finish();
			}
		});
		awaitDestroyed(activity);
		super.tearDown();
	}

	private void use(HostActivity used) {
		activity = used;
		manager = used.getFragmentManager();
	}

	void awaitDestroyed(final HostActivity destroyed) {
		new Condition() {
			@Override
			boolean met() {
				return destroyed.isDestroyed();
			}
		}.await();
	}

	void recreate() {
		final HostActivity old = activity;
		onMain(new Runnable() {
			@Override
			public void run() {
				old.recreate();
			}
		});
		new Condition() {
			@Override
			boolean met() {
				return HostActivity.current != old && HostActivity.current.resumed;
			}
		}.await();
		use(HostActivity.current);
		getInstrumentation().waitForIdleSync();
	}

	void onMain(Runnable action) {
		getInstrumentation().runOnMainSync(action);
	}

	static String prefix(String label, String events) {
		return label + "." + events.replace(",", "," + label + ".");
	}

	static void assertEvents(String expected) {
		assertEquals(expected, PageFragment.events.toString());
		PageFragment.events.clear();
	}

	FragmentTransaction begin() {
		return manager.beginTransaction();
	}

	void flush() {
		manager.executePendingTransactions();
	}

	PageFragment addPage(String label) {
		PageFragment page = PageFragment.of(label);
		begin().add(android.R.id.widget_frame, page, label).commit();
		flush();
		PageFragment.events.clear();
		return page;
	}

	int replacePage(String label, String entry) {
		int id = begin().replace(android.R.id.widget_frame, PageFragment.of(label), label).addToBackStack(entry).commit();
		flush();
		PageFragment.events.clear();
		return id;
	}

	String shown() {
		ViewGroup container = (ViewGroup)activity.findViewById(android.R.id.widget_frame);
		StringBuilder labels = new StringBuilder();
		for (int i = 0; i < container.getChildCount(); i++) {
			View child = container.getChildAt(i);
			labels.append(i == 0 ? "" : ",").append(child instanceof TextView ? ((TextView)child).getText() : "?");
		}
		return labels.toString();
	}

	String entries() {
		StringBuilder entries = new StringBuilder();
		for (int i = 0; i < manager.getBackStackEntryCount(); i++) {
			FragmentManager.BackStackEntry entry = manager.getBackStackEntryAt(i);
			entries.append(i == 0 ? "" : ",").append(entry.getId()).append('=').append(entry.getName());
		}
		return entries.toString();
	}

	String added() {
		StringBuilder tags = new StringBuilder();
		for (Fragment fragment : manager.getFragments())
			tags.append(tags.length() == 0 ? "" : ",").append(fragment.getTag());
		return tags.toString();
	}

	static String failure(Runnable action) {
		try {
			action.run();
			return "none";
		} catch (RuntimeException e) {
			return e.getClass().getSimpleName() + ": " + e.getMessage();
		}
	}
}
