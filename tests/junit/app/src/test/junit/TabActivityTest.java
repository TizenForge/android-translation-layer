package test.junit;

import android.app.TabActivity;
import android.content.Intent;
import android.test.InstrumentationTestCase;
import android.view.View;
import android.widget.TabHost;
import android.widget.TextView;

public class TabActivityTest extends InstrumentationTestCase {
	public static class TabsActivity extends TabActivity {}

	private final EventLog made = new EventLog();
	private TabsActivity activity;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		Intent intent = new Intent(getInstrumentation().getTargetContext(), TabsActivity.class);
		activity = (TabsActivity)getInstrumentation().startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
	}

	@Override
	protected void tearDown() throws Exception {
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				activity.finish();
			}
		});
		super.tearDown();
	}

	private void addTab(String tag) {
		TabHost host = activity.getTabHost();
		host.addTab(host.newTabSpec(tag).setIndicator(tag).setContent(new TabHost.TabContentFactory() {
			@Override
			public View createTabContent(String tag) {
				made.add(tag);
				return new View(activity);
			}
		}));
	}

	public void testLayoutOfTheFrameworkHasTheHostAndTheWidget() {
		TabHost host = activity.getTabHost();
		assertEquals(android.R.id.tabhost, host.getId());
		assertNotNull(activity.getTabWidget());
		assertSame(host.getTabWidget(), activity.getTabWidget());
	}

	public void testContentIsMadeWhenItsTabOpens() {
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				addTab("one");
				addTab("two");
				made.add("added");
				activity.getTabHost().setCurrentTabByTag("two");
			}
		});
		assertEquals("one,added,two", made.toString());
		assertEquals(2, activity.getTabWidget().getTabCount());
		assertEquals(1, activity.getTabHost().getCurrentTab());
		TextView title = (TextView)activity.getTabWidget().getChildTabViewAt(0).findViewById(android.R.id.title);
		assertEquals("one", title.getText().toString());
	}

	public void testEmbeddedActivityGetsItsResult() {
		LogActivity.reset();
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				TabHost host = activity.getTabHost();
				host.addTab(host.newTabSpec("inner").setIndicator("inner").setContent(LogActivity.intent(activity, LogActivity.class, "inner")));
			}
		});
		LogActivity.log("inner").await(ActivityCase.CREATED);
		LogActivity.log("inner").clear();
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				LogActivity inner = LogActivity.last("inner");
				inner.startActivityForResult(LogActivity.intent(inner, ActivityResultTest.ResultActivity.class, "child"), 7);
			}
		});
		LogActivity.log("inner").await("pause,result:7:2:2,resume");
	}
}
