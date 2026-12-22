package test.junit;

import android.media.RouteDiscoveryPreference;
import java.util.Arrays;
import java.util.Collections;
import junit.framework.TestCase;

public class RouteDiscoveryPreferenceTest extends TestCase {
	public void testBuilder() {
		RouteDiscoveryPreference preference = new RouteDiscoveryPreference.Builder(Arrays.asList("a", "b"), true).build();
		assertEquals(Arrays.asList("a", "b"), preference.getPreferredFeatures());
		assertTrue(preference.shouldPerformActiveScan());
	}

	public void testEmpty() {
		RouteDiscoveryPreference preference = new RouteDiscoveryPreference.Builder(Collections.<String>emptyList(), false).build();
		assertTrue(preference.getPreferredFeatures().isEmpty());
		assertFalse(preference.shouldPerformActiveScan());
	}

	public void testEquality() {
		RouteDiscoveryPreference a = new RouteDiscoveryPreference.Builder(Arrays.asList("x"), false).build();
		RouteDiscoveryPreference b = new RouteDiscoveryPreference.Builder(a).build();
		assertEquals(a, b);
		assertEquals(a.hashCode(), b.hashCode());
	}
}
