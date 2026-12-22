package test.junit;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.test.InstrumentationTestCase;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class AccessibilityServiceTest extends InstrumentationTestCase {
	private static final String SETTING = "enabled_accessibility_services";

	public static class Page extends Activity {
		Button button;
		volatile boolean focused;

		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			button = new Button(this);
			button.setText("press");
			button.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View view) {
					button.setText("pressed");
				}
			});
			setContentView(button);
		}

		@Override
		public void onWindowFocusChanged(boolean hasFocus) {
			focused = hasFocus;
		}
	}

	public static class Events extends AccessibilityService {
		static volatile Events connected;
		static volatile boolean unbound;
		static final List<String> clicks = new CopyOnWriteArrayList<>();

		@Override
		protected void onServiceConnected() {
			unbound = false;
			connected = this;
		}

		@Override
		public void onAccessibilityEvent(AccessibilityEvent event) {
			if (event.getEventType() == AccessibilityEvent.TYPE_VIEW_CLICKED)
				clicks.add(event.getText() + " " + event.getClassName());
		}

		@Override
		public void onInterrupt() {}

		@Override
		public boolean onUnbind(Intent intent) {
			connected = null;
			unbound = true;
			return false;
		}
	}

	private Page page;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		Events.clicks.clear();
		Access.set(getInstrumentation(), SETTING, Events.class);
		assertTrue("connected", Access.waitFor(new Access.Condition() {
			@Override
			public boolean met() {
				return Events.connected != null;
			}
		}));
	}

	@Override
	protected void tearDown() throws Exception {
		if (page != null)
			page.finish();
		Access.set(getInstrumentation(), SETTING, null);
		assertTrue("disconnected", Access.waitFor(new Access.Condition() {
			@Override
			public boolean met() {
				return Events.connected == null;
			}
		}));
		super.tearDown();
	}

	private void open() {
		Context context = getInstrumentation().getTargetContext();
		page = (Page)getInstrumentation().startActivitySync(new Intent(context, Page.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
		assertTrue("focus", Access.waitFor(new Access.Condition() {
			@Override
			public boolean met() {
				return page.focused;
			}
		}));
	}

	public void testManagerShowsTheService() {
		AccessibilityManager manager = (AccessibilityManager)getInstrumentation().getContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
		assertTrue(Access.waitFor(new Access.Condition() {
			@Override
			public boolean met() {
				return manager.isEnabled();
			}
		}));
		assertFalse(manager.isTouchExplorationEnabled());
		String id = new ComponentName(getInstrumentation().getContext(), Events.class).flattenToShortString();
		int found = 0;
		for (AccessibilityServiceInfo info : manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_GENERIC)) {
			if (info.getId().equals(id))
				found++;
		}
		assertEquals(1, found);
	}

	public void testServiceInfo() {
		AccessibilityServiceInfo info = Events.connected.getServiceInfo();
		assertEquals(AccessibilityEvent.TYPE_VIEW_CLICKED | AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, info.eventTypes);
		assertTrue((info.getCapabilities() & AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT) != 0);
		assertFalse((info.getCapabilities() & AccessibilityServiceInfo.CAPABILITY_CAN_REQUEST_FILTER_KEY_EVENTS) != 0);
	}

	public void testClickGivesAnEvent() throws Throwable {
		open();
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				page.button.performClick();
			}
		});
		assertTrue(Access.waitFor(new Access.Condition() {
			@Override
			public boolean met() {
				return !Events.clicks.isEmpty();
			}
		}));
		assertEquals("[PRESSED] android.widget.Button", Events.clicks.get(0));
	}

	public void testServiceFindsAndClicksANode() {
		open();
		assertTrue(Access.waitFor(new Access.Condition() {
			@Override
			public boolean met() {
				return Events.connected.getRootInActiveWindow() != null;
			}
		}));
		AccessibilityNodeInfo root = Events.connected.getRootInActiveWindow();
		assertEquals(getInstrumentation().getTargetContext().getPackageName(), String.valueOf(root.getPackageName()));
		List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByText("press");
		assertEquals(1, nodes.size());
		assertTrue(nodes.get(0).isClickable());
		assertTrue(nodes.get(0).performAction(AccessibilityNodeInfo.ACTION_CLICK));
		assertTrue(Access.waitFor(new Access.Condition() {
			@Override
			public boolean met() {
				return "pressed".contentEquals(page.button.getText());
			}
		}));
	}

	public void testGlobalBackEndsTheActivity() {
		open();
		assertTrue(Events.connected.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK));
		assertTrue(Access.waitFor(new Access.Condition() {
			@Override
			public boolean met() {
				return page.isFinishing();
			}
		}));
	}

	private void waitForFocus(boolean focused) {
		assertTrue("focused " + focused, Access.waitFor(new Access.Condition() {
			@Override
			public boolean met() {
				return page.focused == focused;
			}
		}));
	}

	public void testGlobalPowerDialogCoversTheActivity() {
		open();
		assertTrue(Events.connected.performGlobalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG));
		waitForFocus(false);
		assertTrue(Events.connected.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK));
		waitForFocus(true);
		assertFalse(page.isFinishing());
	}

	public void testDisableSelfEndsTheService() {
		Events.connected.disableSelf();
		assertTrue(Access.waitFor(new Access.Condition() {
			@Override
			public boolean met() {
				return Events.unbound;
			}
		}));
	}
}
