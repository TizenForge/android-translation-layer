package test.junit;

import android.os.Parcel;
import android.view.Display;
import java.util.Arrays;
import junit.framework.TestCase;

public class DisplayModeTest extends TestCase {
	private static Display.Mode mode(int id, float... alternatives) {
		Parcel parcel = Parcel.obtain();
		parcel.writeInt(id);
		parcel.writeInt(3840);
		parcel.writeInt(2160);
		parcel.writeFloat(23.976f);
		parcel.writeFloatArray(alternatives);
		parcel.setDataPosition(0);
		Display.Mode mode = Display.Mode.CREATOR.createFromParcel(parcel);
		parcel.recycle();
		return mode;
	}

	public void testReadsItsFieldsFromAParcel() {
		Display.Mode mode = mode(7, 60f, 30f);
		assertEquals(7, mode.getModeId());
		assertEquals(3840, mode.getPhysicalWidth());
		assertEquals(2160, mode.getPhysicalHeight());
		assertEquals(23.976f, mode.getRefreshRate());
	}

	public void testSortsTheAlternativeRefreshRates() {
		assertEquals("[30.0, 60.0]", Arrays.toString(mode(7, 60f, 30f).getAlternativeRefreshRates()));
	}

	public void testEqualsComparesTheFieldsButNotTheOrderOfTheRates() {
		Display.Mode mode = mode(7, 60f, 30f);
		assertEquals(mode, mode(7, 30f, 60f));
		assertEquals(mode.hashCode(), mode(7, 30f, 60f).hashCode());
		assertFalse(mode.equals(mode(8, 30f, 60f)));
	}

	public void testKeepsItsFieldsInAParcel() {
		Display.Mode mode = mode(7, 60f, 30f);
		Parcel parcel = Parcel.obtain();
		mode.writeToParcel(parcel, 0);
		parcel.setDataPosition(0);
		assertEquals(mode, Display.Mode.CREATOR.createFromParcel(parcel));
		parcel.recycle();
	}

	public void testToStringNamesEachField() {
		assertEquals("{id=7, width=3840, height=2160, fps=23.976, alternativeRefreshRates=[30.0, 60.0]}",
		    mode(7, 60f, 30f).toString());
	}
}
