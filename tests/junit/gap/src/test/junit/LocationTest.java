package test.junit;

import android.location.Location;
import android.os.Bundle;
import android.os.Parcel;
import junit.framework.TestCase;

public class LocationTest extends TestCase {
	private static Location roundTrip(Location location) {
		Parcel parcel = Parcel.obtain();
		try {
			location.writeToParcel(parcel, 0);
			parcel.setDataPosition(0);
			return Location.CREATOR.createFromParcel(parcel);
		} finally {
			parcel.recycle();
		}
	}

	public void testMinimal() {
		Location location = new Location("gps");
		location.setLatitude(48.1);
		location.setLongitude(11.5);
		location.setTime(1234);
		Location copy = roundTrip(location);
		assertEquals("gps", copy.getProvider());
		assertEquals(48.1, copy.getLatitude());
		assertEquals(11.5, copy.getLongitude());
		assertEquals(1234, copy.getTime());
		assertFalse(copy.hasAltitude());
		assertFalse(copy.hasSpeed());
		assertFalse(copy.hasAccuracy());
		assertNull(copy.getExtras());
	}

	public void testAllFields() {
		Location location = new Location("network");
		location.setLatitude(-33.9);
		location.setLongitude(151.2);
		location.setElapsedRealtimeNanos(5000);
		location.setElapsedRealtimeUncertaintyNanos(70.5);
		location.setAltitude(120.5);
		location.setSpeed(3.5f);
		location.setBearing(90f);
		location.setAccuracy(10f);
		location.setVerticalAccuracyMeters(4f);
		location.setSpeedAccuracyMetersPerSecond(0.5f);
		location.setBearingAccuracyDegrees(2f);
		Bundle extras = new Bundle();
		extras.putInt("satellites", 7);
		location.setExtras(extras);
		Location copy = roundTrip(location);
		assertEquals(5000, copy.getElapsedRealtimeNanos());
		assertTrue(copy.hasElapsedRealtimeUncertaintyNanos());
		assertEquals(70.5, copy.getElapsedRealtimeUncertaintyNanos());
		assertEquals(120.5, copy.getAltitude());
		assertEquals(3.5f, copy.getSpeed());
		assertEquals(90f, copy.getBearing());
		assertEquals(10f, copy.getAccuracy());
		assertEquals(4f, copy.getVerticalAccuracyMeters());
		assertEquals(0.5f, copy.getSpeedAccuracyMetersPerSecond());
		assertEquals(2f, copy.getBearingAccuracyDegrees());
		assertEquals(7, copy.getExtras().getInt("satellites"));
	}

	public void testNewArray() {
		assertEquals(3, Location.CREATOR.newArray(3).length);
		assertEquals(0, new Location("gps").describeContents());
	}
}
