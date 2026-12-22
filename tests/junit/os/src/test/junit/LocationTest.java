package test.junit;

import android.location.Location;
import junit.framework.TestCase;

public class LocationTest extends TestCase {
	private static Location full() {
		Location l = new Location("gps");
		l.setLatitude(48.5);
		l.setLongitude(9.25);
		l.setAltitude(12.5);
		l.setSpeed(3.5f);
		l.setBearing(370f);
		l.setAccuracy(4f);
		l.setVerticalAccuracyMeters(5f);
		l.setSpeedAccuracyMetersPerSecond(0.5f);
		l.setBearingAccuracyDegrees(2f);
		l.setTime(1234L);
		return l;
	}

	private static String dump(Location l) {
		return l.getProvider() + " " + l.getLatitude() + " " + l.getLongitude() + " " + l.getTime()
			+ " altitude=" + (l.hasAltitude() ? "" : "no ") + l.getAltitude()
			+ " speed=" + (l.hasSpeed() ? "" : "no ") + l.getSpeed()
			+ " bearing=" + (l.hasBearing() ? "" : "no ") + l.getBearing()
			+ " accuracy=" + (l.hasAccuracy() ? "" : "no ") + l.getAccuracy()
			+ " vertical=" + (l.hasVerticalAccuracy() ? "" : "no ") + l.getVerticalAccuracyMeters()
			+ " speedAccuracy=" + (l.hasSpeedAccuracy() ? "" : "no ") + l.getSpeedAccuracyMetersPerSecond()
			+ " bearingAccuracy=" + (l.hasBearingAccuracy() ? "" : "no ") + l.getBearingAccuracyDegrees();
	}

	private static final String EMPTY = " 0.0 0.0 0 altitude=no 0.0 speed=no 0.0 bearing=no 0.0 accuracy=no 0.0"
		+ " vertical=no 0.0 speedAccuracy=no 0.0 bearingAccuracy=no 0.0";
	private static final String FULL = "gps 48.5 9.25 1234 altitude=12.5 speed=3.5 bearing=10.0 accuracy=4.0"
		+ " vertical=5.0 speedAccuracy=0.5 bearingAccuracy=2.0";

	public void testNewLocationIsEmpty() {
		assertEquals("gps" + EMPTY, dump(new Location("gps")));
	}

	public void testSettersSetTheHasFlags() {
		assertEquals(FULL, dump(full()));
	}

	public void testCopiesAreEqual() {
		Location set = new Location("x");
		set.set(full());
		assertEquals(FULL, dump(set));
		assertEquals(FULL, dump(new Location(full())));
	}

	public void testRemovedValuesReadAsZero() {
		Location l = full();
		l.removeAltitude();
		l.removeSpeed();
		l.removeBearing();
		l.removeAccuracy();
		assertEquals("gps 48.5 9.25 1234 altitude=no 0.0 speed=no 0.0 bearing=no 0.0 accuracy=no 0.0"
			+ " vertical=5.0 speedAccuracy=0.5 bearingAccuracy=2.0", dump(l));
	}

	public void testResetClearsAllValues() {
		Location l = full();
		l.reset();
		assertEquals("null" + EMPTY, dump(l));
	}

	public void testBearingIsInTheFullCircle() {
		float[][] bearings = {{-30, 330}, {720, 0}, {360, 0}, {45, 45}};
		for (float[] b : bearings) {
			Location l = new Location("gps");
			l.setBearing(b[0]);
			assertEquals(b[1], l.getBearing());
		}
	}

	public void testUncertaintyIsKept() {
		Location l = new Location("gps");
		assertFalse(l.hasElapsedRealtimeUncertaintyNanos());
		l.setElapsedRealtimeUncertaintyNanos(7);
		assertTrue(l.hasElapsedRealtimeUncertaintyNanos());
		assertEquals(7.0, l.getElapsedRealtimeUncertaintyNanos());
	}
}
