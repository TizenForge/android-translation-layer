package test.junit;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import android.view.accessibility.AccessibilityManager;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

// On the desktop build, actions.txt switches the Voice Guide on and then off at fixed times.
// The emulator has no Voice Guide, so the test does nothing there.
public class VoiceGuideTest extends InstrumentationTestCase {
	private static final int WAIT_MILLIS = 40000;

	private static boolean hasVoiceGuide() {
		try {
			Class.forName("com.android.server.accessibility.AtlAccessibilityManagerService");
			return true;
		} catch (ClassNotFoundException e) {
			return false;
		}
	}

	private static void waitFor(List<Boolean> states, Boolean... expected) {
		long end = SystemClock.uptimeMillis() + WAIT_MILLIS;
		while (states.size() < expected.length && SystemClock.uptimeMillis() < end)
			SystemClock.sleep(20);
		assertEquals(Arrays.asList(expected), new ArrayList<Boolean>(states));
	}

	private static int services(AccessibilityManager manager) {
		return manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_SPOKEN).size();
	}

	public void testChangeReachesTheRunningApp() {
		if (!hasVoiceGuide())
			return;
		Context context = getInstrumentation().getTargetContext();
		AccessibilityManager manager = (AccessibilityManager)context.getSystemService(Context.ACCESSIBILITY_SERVICE);
		final List<Boolean> enabled = Collections.synchronizedList(new ArrayList<Boolean>());
		final List<Boolean> exploration = Collections.synchronizedList(new ArrayList<Boolean>());
		AccessibilityManager.AccessibilityStateChangeListener stateListener = new AccessibilityManager.AccessibilityStateChangeListener() {
			@Override
			public void onAccessibilityStateChanged(boolean on) {
				enabled.add(on);
			}
		};
		AccessibilityManager.TouchExplorationStateChangeListener explorationListener = new AccessibilityManager.TouchExplorationStateChangeListener() {
			@Override
			public void onTouchExplorationStateChanged(boolean on) {
				exploration.add(on);
			}
		};
		manager.addAccessibilityStateChangeListener(stateListener);
		manager.addTouchExplorationStateChangeListener(explorationListener);
		try {
			assertFalse(manager.isEnabled());
			assertEquals(0, services(manager));

			waitFor(enabled, true);
			waitFor(exploration, true);
			assertTrue(manager.isEnabled());
			assertTrue(manager.isTouchExplorationEnabled());
			assertEquals(1, services(manager));

			waitFor(enabled, true, false);
			waitFor(exploration, true, false);
			assertFalse(manager.isEnabled());
			assertFalse(manager.isTouchExplorationEnabled());
			assertEquals(0, services(manager));
		} finally {
			manager.removeAccessibilityStateChangeListener(stateListener);
			manager.removeTouchExplorationStateChangeListener(explorationListener);
		}
	}
}
