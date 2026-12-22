package test.junit;

import android.test.AndroidTestCase;
import android.util.Log;

public class Time64Test extends AndroidTestCase {
	static {
		System.loadLibrary("confnative");
	}

	private static native boolean hasTimegm64();

	private static native long timegm(int year, int month, int day, int hour, int minute, int second);

	private static native int localYear(long time);

	private static native long localOffsetCheck(long time);

	private static native long mktimeRoundTrip(long time);

	private static final long[][] DATES = {
		{1970, 1, 1, 0, 0, 0, 0L},
		{1969, 12, 31, 23, 59, 59, -1L},
		{1901, 12, 13, 20, 45, 52, -2147483648L},
		{1900, 1, 1, 0, 0, 0, -2208988800L},
		{2000, 2, 29, 12, 34, 56, 951827696L},
		{2038, 1, 19, 3, 14, 7, 2147483647L},
		{2038, 1, 19, 3, 14, 8, 2147483648L},
		{2100, 3, 1, 0, 0, 0, 4107542400L},
		{2400, 12, 31, 23, 59, 59, 13601087999L},
		{9999, 12, 31, 23, 59, 59, 253402300799L},
	};

	public void testTimegm64() {
		Log.i("Time64Test", "timegm64 " + (hasTimegm64() ? "found" : "missing"));
		for (long[] d : DATES)
			assertEquals(d[0] + "-" + d[1] + "-" + d[2], d[6], timegm((int)d[0], (int)d[1], (int)d[2], (int)d[3], (int)d[4], (int)d[5]));
	}

	public void testLocaltime64AndMktime64() {
		for (long[] d : DATES) {
			String date = d[0] + "-" + d[1] + "-" + d[2];
			int year = localYear(d[6]);
			assertTrue(date + " gives " + year, Math.abs(year - d[0]) <= 1);
			assertEquals(date, d[6], localOffsetCheck(d[6]));
			assertEquals(date, d[6], mktimeRoundTrip(d[6]));
		}
	}
}
