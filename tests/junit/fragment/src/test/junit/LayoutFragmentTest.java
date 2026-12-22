package test.junit;

import android.app.Fragment;
import android.content.Context;
import android.os.Bundle;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

public class LayoutFragmentTest extends FragmentCase {
	private static final EventLog attached = new EventLog();
	private static final EventLog inflated = new EventLog();

	public static class MarkerView extends View {
		public MarkerView(Context context, AttributeSet attributes) {
			super(context, attributes);
		}
	}

	public static class LayoutActivity extends HostActivity {
		@Override
		View createContent() {
			return getLayoutInflater().inflate(find("layout", "layout_fragment"), null);
		}

		@Override
		public View onCreateView(View parent, String name, Context context, AttributeSet attributes) {
			if (name.equals(MarkerView.class.getName()))
				inflated.add("marker");
			return super.onCreateView(parent, name, context, attributes);
		}

		@Override
		public void onAttachFragment(Fragment fragment) {
			attached.add("activity:" + fragment.getTag());
		}
	}

	public static class NestFragment extends Fragment {
		@Override
		public void onAttachFragment(Fragment child) {
			attached.add("parent:" + child.getTag());
		}

		@Override
		public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle state) {
			return inflater.inflate(HostActivity.current.find("layout", "nested_fragment"), container, false);
		}
	}

	@Override
	Class<? extends HostActivity> activityClass() {
		return LayoutActivity.class;
	}

	@Override
	protected void setUp() throws Exception {
		attached.clear();
		inflated.clear();
		super.setUp();
	}

	public void testFragmentOfTheLayoutFollowsTheActivity() {
		PageFragment.events.await("inflate:layout:null," + prefix("layout", OPENED));
		Fragment fragment = manager.findFragmentById(android.R.id.primary);
		assertTrue(fragment.isInLayout());
		assertTrue(fragment.isResumed());
		assertNotNull(fragment.getView().getParent());
		assertEquals("activity:layout", attached.toString());
	}

	public void testRestoredFragmentIsInflatedWithItsState() {
		PageFragment.events.await("inflate:layout:null," + prefix("layout", OPENED));
		PageFragment.events.clear();
		recreate();
		PageFragment.events.await(prefix("layout", CLOSED) + ",inflate:layout:1," + prefix("layout", OPENED));
		assertEquals(1, ((PageFragment)manager.findFragmentByTag("layout")).saves);
	}

	public void testFragmentInflatedLaterResumesAtOnce() {
		PageFragment.events.await("inflate:layout:null," + prefix("layout", OPENED));
		PageFragment.events.clear();
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.getLayoutInflater().inflate(activity.find("layout", "nested_fragment"), (ViewGroup)activity.findViewById(android.R.id.widget_frame), true);
				assertEvents("inflate:nested:null," + prefix("nested", OPENED));
			}
		});
	}

	public void testFragmentInAFragmentLayoutIsAChild() {
		PageFragment.events.await("inflate:layout:null," + prefix("layout", OPENED));
		PageFragment.events.clear();
		final NestFragment parent = new NestFragment();
		onMain(new Runnable() {
			@Override
			public void run() {
				begin().add(android.R.id.widget_frame, parent, "parent").commit();
				flush();
			}
		});
		assertEvents("inflate:nested:null," + prefix("nested", OPENED));
		assertNull(manager.findFragmentById(android.R.id.icon));
		assertSame(parent, parent.getChildFragmentManager().findFragmentById(android.R.id.icon).getParentFragment());
		assertEquals("activity:layout,activity:parent,parent:nested", attached.toString());
		assertEquals("marker,marker", inflated.toString());
		onMain(new Runnable() {
			@Override
			public void run() {
				begin().remove(parent).commit();
				flush();
			}
		});
		assertEvents(prefix("nested", CLOSED));
	}
}
