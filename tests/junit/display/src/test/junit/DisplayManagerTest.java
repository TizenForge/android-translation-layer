package test.junit;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.test.AndroidTestCase;
import android.view.Display;
import java.util.Set;
import java.util.TreeSet;

public class DisplayManagerTest extends AndroidTestCase {
	private DisplayManager manager;
	private Display display;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		manager = (DisplayManager) getContext().getSystemService(Context.DISPLAY_SERVICE);
		display = manager.getDisplay(Display.DEFAULT_DISPLAY);
	}

	private static boolean sameSize(Display.Mode a, Display.Mode b) {
		return a.getPhysicalWidth() == b.getPhysicalWidth() && a.getPhysicalHeight() == b.getPhysicalHeight();
	}

	public void testHasOneDisplayThatIsOn() {
		assertEquals(1, manager.getDisplays().length);
		assertEquals(Display.DEFAULT_DISPLAY, manager.getDisplays()[0].getDisplayId());
		assertTrue(display.isValid());
		assertEquals(Display.STATE_ON, display.getState());
	}

	public void testKeepsTheDisplayObject() {
		assertSame(display, manager.getDisplay(Display.DEFAULT_DISPLAY));
	}

	public void testUnknownDisplayIsNull() {
		assertNull(manager.getDisplay(42));
	}

	public void testMatchesTheContentFrameRateOnlyWhenSeamless() {
		assertEquals(DisplayManager.MATCH_CONTENT_FRAMERATE_SEAMLESSS_ONLY, manager.getMatchContentFrameRateUserPreference());
	}

	public void testSupportedModesContainTheCurrentMode() {
		boolean found = false;
		for (Display.Mode mode : display.getSupportedModes())
			found |= mode.equals(display.getMode());
		assertTrue(found);
	}

	public void testSupportedModesAreACopy() {
		Display.Mode[] modes = display.getSupportedModes();
		Display.Mode first = modes[0];
		modes[0] = null;
		assertSame(first, display.getSupportedModes()[0]);
	}

	public void testModesHaveDifferentPositiveIds() {
		Set<Integer> ids = new TreeSet<Integer>();
		for (Display.Mode mode : display.getSupportedModes()) {
			assertTrue(mode.getModeId() > 0);
			assertTrue(ids.add(mode.getModeId()));
		}
	}

	public void testAlternativeRefreshRatesAreTheOtherModesOfTheSameSize() {
		for (Display.Mode mode : display.getSupportedModes()) {
			Set<Float> others = new TreeSet<Float>();
			for (Display.Mode other : display.getSupportedModes())
				if (sameSize(mode, other) && other.getRefreshRate() != mode.getRefreshRate())
					others.add(other.getRefreshRate());
			for (float rate : mode.getAlternativeRefreshRates())
				assertTrue(mode + " " + rate, others.contains(rate));
		}
	}

	public void testRefreshRatesComeFromTheModes() {
		Display.Mode current = display.getMode();
		assertEquals(current.getRefreshRate(), display.getRefreshRate());
		Set<Float> expected = new TreeSet<Float>();
		for (Display.Mode mode : display.getSupportedModes())
			if (sameSize(mode, current))
				expected.add(mode.getRefreshRate());
		Set<Float> rates = new TreeSet<Float>();
		for (float rate : display.getSupportedRefreshRates())
			rates.add(rate);
		assertEquals(expected, rates);
	}

	public void testHdrCapabilitiesAreConsistent() {
		Display.HdrCapabilities hdr = display.getHdrCapabilities();
		int[] types = hdr.getSupportedHdrTypes();
		assertEquals(types.length > 0, display.isHdr());
		for (int i = 1; i < types.length; i++)
			assertTrue(types[i - 1] < types[i]);
		assertTrue(hdr.getDesiredMaxLuminance() >= hdr.getDesiredMaxAverageLuminance());
		assertTrue(hdr.getDesiredMaxAverageLuminance() >= hdr.getDesiredMinLuminance());
	}
}
