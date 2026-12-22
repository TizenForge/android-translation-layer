package test.junit;

import android.content.Context;
import android.os.Bundle;
import android.test.InstrumentationTestCase;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

public class ViewAccessibilityTest extends InstrumentationTestCase {
	private Context context;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
	}

	public void testDefaultsOfAView() {
		View view = new View(context);
		assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO, view.getImportantForAccessibility());
		assertEquals(View.ACCESSIBILITY_LIVE_REGION_NONE, view.getAccessibilityLiveRegion());
		assertEquals(View.NO_ID, view.getLabelFor());
		assertEquals(View.NO_ID, view.getAccessibilityTraversalBefore());
		assertEquals(View.NO_ID, view.getAccessibilityTraversalAfter());
		assertFalse(view.isAccessibilityHeading());
		assertFalse(view.isScreenReaderFocusable());
		assertNull(view.getAccessibilityPaneTitle());
		assertNull(view.getStateDescription());
		assertNull(view.getAccessibilityDelegate());
		assertNull(view.getAccessibilityNodeProvider());
	}

	public void testStateOfAView() {
		View view = new View(context);
		view.setAccessibilityHeading(true);
		view.setScreenReaderFocusable(true);
		view.setAccessibilityPaneTitle("pane");
		view.setStateDescription("state");
		view.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
		view.setLabelFor(17);
		assertTrue(view.isAccessibilityHeading());
		assertTrue(view.isScreenReaderFocusable());
		assertEquals("pane", view.getAccessibilityPaneTitle().toString());
		assertEquals("state", view.getStateDescription().toString());
		assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, view.getAccessibilityLiveRegion());
		assertEquals(17, view.getLabelFor());
	}

	public void testClassNames() {
		assertEquals("android.view.View", new View(context).getAccessibilityClassName().toString());
		assertEquals("android.widget.TextView", new TextView(context).getAccessibilityClassName().toString());
		assertEquals("android.widget.Button", new Button(context) {}.getAccessibilityClassName().toString());
		assertEquals("android.widget.CheckBox", new CheckBox(context).getAccessibilityClassName().toString());
		assertEquals("android.widget.Switch", new Switch(context).getAccessibilityClassName().toString());
		assertEquals("android.widget.SeekBar", new SeekBar(context).getAccessibilityClassName().toString());
		assertEquals("android.widget.ImageView", new ImageView(context).getAccessibilityClassName().toString());
		assertEquals("android.widget.FrameLayout", new FrameLayout(context) {}.getAccessibilityClassName().toString());
	}

	public void testClickListenerGetsTheClickAction() {
		final int[] clicks = {0};
		View view = new View(context);
		assertFalse(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null));
		view.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				clicks[0]++;
			}
		});
		view.setFocusable(true);
		assertTrue(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null));
		getInstrumentation().waitForIdleSync();
		assertEquals(1, clicks[0]);
	}

	public void testDelegateGetsTheCalls() {
		final StringBuilder calls = new StringBuilder();
		TextView view = new TextView(context);
		view.setText("text");
		view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
			@Override
			public boolean performAccessibilityAction(View host, int action, Bundle args) {
				calls.append("action ").append(action).append(' ');
				return super.performAccessibilityAction(host, action, args);
			}

			@Override
			public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
				super.onInitializeAccessibilityNodeInfo(host, info);
				calls.append("info ").append(info.getText()).append(' ');
				info.setText("changed");
			}

			@Override
			public void onInitializeAccessibilityEvent(View host, AccessibilityEvent event) {
				super.onInitializeAccessibilityEvent(host, event);
				calls.append("event ").append(event.getClassName()).append(' ');
			}
		});
		view.performAccessibilityAction(1234, null);
		AccessibilityNodeInfo info = AccessibilityNodeInfo.obtain();
		view.onInitializeAccessibilityNodeInfo(info);
		assertEquals("changed", info.getText().toString());
		assertNull(info.getClassName());
		view.onInitializeAccessibilityEvent(AccessibilityEvent.obtain(AccessibilityEvent.TYPE_VIEW_CLICKED));
		assertEquals("action 1234 info text event android.widget.TextView ", calls.toString());
	}

	public void testNodeInfoOfADetachedView() {
		CheckBox box = new CheckBox(context);
		box.setText("box");
		box.setChecked(true);
		box.setEnabled(false);
		box.setContentDescription("description");
		AccessibilityNodeInfo info = AccessibilityNodeInfo.obtain();
		box.onInitializeAccessibilityNodeInfo(info);
		assertTrue(info.isCheckable());
		assertTrue(info.isChecked());
		assertFalse(info.isEnabled());
		assertFalse(info.isClickable());
		assertEquals("box", info.getText().toString());
		assertNull(info.getContentDescription());
	}

	public void testActions() {
		AccessibilityNodeInfo info = AccessibilityNodeInfo.obtain();
		info.addAction(AccessibilityAction.ACTION_PRESS_AND_HOLD);
		info.addAction(new AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, "label"));
		info.addAction(new AccessibilityAction(android.R.id.custom, "custom"));
		assertEquals(3, info.getActionList().size());
		info.removeAction(AccessibilityAction.ACTION_CLICK);
		assertEquals(2, info.getActionList().size());
		assertTrue(info.getActionList().contains(AccessibilityAction.ACTION_PRESS_AND_HOLD));
		assertEquals(AccessibilityAction.ACTION_CLICK, new AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, "label"));
	}

	public void testEventFromAChildIsNotSentWhenAccessibilityIsOff() {
		AccessibilityManager manager = (AccessibilityManager)context.getSystemService(Context.ACCESSIBILITY_SERVICE);
		assertFalse(manager.isEnabled());
		assertFalse(manager.isTouchExplorationEnabled());
		final int[] requests = {0};
		ViewGroup parent = new FrameLayout(context) {
			@Override
			public boolean requestSendAccessibilityEvent(View child, AccessibilityEvent event) {
				requests[0]++;
				return super.requestSendAccessibilityEvent(child, event);
			}
		};
		View child = new View(context);
		parent.addView(child);
		child.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_FOCUSED);
		assertEquals(0, requests[0]);
	}
}
