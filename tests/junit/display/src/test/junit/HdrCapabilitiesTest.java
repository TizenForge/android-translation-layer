package test.junit;

import android.os.Parcel;
import android.view.Display.HdrCapabilities;
import java.util.Arrays;
import junit.framework.TestCase;

public class HdrCapabilitiesTest extends TestCase {
	private static HdrCapabilities capabilities(int... types) {
		Parcel parcel = Parcel.obtain();
		parcel.writeInt(types.length);
		for (int type : types)
			parcel.writeInt(type);
		parcel.writeFloat(1000f);
		parcel.writeFloat(400f);
		parcel.writeFloat(0.05f);
		parcel.setDataPosition(0);
		HdrCapabilities capabilities = HdrCapabilities.CREATOR.createFromParcel(parcel);
		parcel.recycle();
		return capabilities;
	}

	public void testReadsItsFieldsFromAParcel() {
		HdrCapabilities capabilities = capabilities(3, 2);
		assertEquals("[3, 2]", Arrays.toString(capabilities.getSupportedHdrTypes()));
		assertEquals(1000f, capabilities.getDesiredMaxLuminance());
		assertEquals(400f, capabilities.getDesiredMaxAverageLuminance());
		assertEquals(0.05f, capabilities.getDesiredMinLuminance());
	}

	public void testEqualsComparesTheTypesInTheirOrder() {
		assertEquals(capabilities(3, 2), capabilities(3, 2));
		assertEquals(capabilities(3, 2).hashCode(), capabilities(3, 2).hashCode());
		assertFalse(capabilities(3, 2).equals(capabilities(2, 3)));
	}

	public void testKeepsItsFieldsInAParcel() {
		Parcel parcel = Parcel.obtain();
		capabilities(3, 2).writeToParcel(parcel, 0);
		parcel.setDataPosition(0);
		assertEquals(capabilities(3, 2), HdrCapabilities.CREATOR.createFromParcel(parcel));
		parcel.recycle();
	}

	public void testToStringNamesEachField() {
		assertEquals("HdrCapabilities{mSupportedHdrTypes=[3, 2], mMaxLuminance=1000.0, mMaxAverageLuminance=400.0, mMinLuminance=0.05}",
		    capabilities(3, 2).toString());
	}
}
