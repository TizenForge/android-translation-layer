package test.junit;

import android.database.CursorWindow;
import android.database.sqlite.SQLiteException;
import android.test.InstrumentationTestCase;

public class CursorWindowTest extends InstrumentationTestCase {
	private static CursorWindow strings(String... values) {
		CursorWindow window = new CursorWindow("test");
		window.setNumColumns(1);
		for (int i = 0; i < values.length; i++) {
			window.allocRow();
			window.putString(values[i], i, 0);
		}
		return window;
	}

	private static void assertLongs(long expected, String... values) {
		CursorWindow window = strings(values);
		for (int i = 0; i < values.length; i++) {
			assertEquals(values[i], expected, window.getLong(i, 0));
			assertEquals(values[i], (int)expected, window.getInt(i, 0));
		}
		window.close();
	}

	private static void assertDoubles(double expected, String... values) {
		CursorWindow window = strings(values);
		for (int i = 0; i < values.length; i++) {
			assertEquals(values[i], expected, window.getDouble(i, 0));
			assertEquals(values[i], (float)expected, window.getFloat(i, 0));
		}
		window.close();
	}

	public void testStringBecomesALong() {
		assertLongs(42, "42", " 42");
		assertLongs(-7, "\t\n-7", "-7abc");
		assertLongs(5, "+5");
		assertLongs(31, "0x1F", "0X1f");
		assertLongs(8, "010");
		assertLongs(12, "12.5");
		assertLongs(0, "08", "abc", "", "0x", "- 3", "0xG");
	}

	public void testStringOutsideTheRangeBecomesTheLimit() {
		assertLongs(Long.MAX_VALUE, "9223372036854775807", "9223372036854775808", "99999999999999999999");
		assertLongs(Long.MIN_VALUE, "-9223372036854775809");
	}

	public void testStringBecomesADouble() {
		assertDoubles(3.5, "3.5", " 3.5");
		assertDoubles(1000, "1e3x");
		assertDoubles(0.5, ".5");
		assertDoubles(5, "5.");
		assertDoubles(1, "1e", "1e+", "0x.8p1");
		assertDoubles(-0.25, "-2.5e-1zz");
		assertDoubles(16, "0x1p4");
		assertDoubles(1.5, "0x1.8");
		assertDoubles(12, " 0012");
		assertDoubles(0, "abc", "", "0x", "+.e1", "1e-400");
	}

	public void testStringBecomesASpecialDouble() {
		assertDoubles(Double.POSITIVE_INFINITY, "inf", "INFINITYx", "1e400");
		assertDoubles(Double.NEGATIVE_INFINITY, "-Infinity");
		assertDoubles(Double.NaN, "nan");
	}

	public void testDoubleBecomesAShortString() {
		double[] values = {1, 1e20, 0.1, 123456789, 1e-5, -2.5, 100000, 1234567, 0.0001, 3.14159265};
		String[] texts = {"1", "1e+20", "0.1", "1.23457e+08", "1e-05", "-2.5", "100000", "1.23457e+06", "0.0001", "3.14159"};
		CursorWindow window = new CursorWindow("test");
		window.setNumColumns(values.length);
		window.allocRow();
		for (int i = 0; i < values.length; i++) {
			window.putDouble(values[i], 0, i);
			assertEquals(texts[i], window.getString(0, i));
		}
		window.close();
	}

	public void testBlobIsNoString() {
		CursorWindow window = new CursorWindow("test");
		window.setNumColumns(1);
		window.allocRow();
		window.putBlob(new byte[] {1, 2}, 0, 0);
		try {
			window.getString(0, 0);
			fail();
		} catch (SQLiteException e) {
			assertEquals("unknown error (code 0 SQLITE_OK): Unable to convert BLOB to string", e.getMessage());
		}
		window.close();
	}
}
