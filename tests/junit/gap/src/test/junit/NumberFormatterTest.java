package test.junit;

import android.icu.number.Notation;
import android.icu.number.NumberFormatter;
import android.icu.number.Precision;
import android.icu.util.MeasureUnit;
import java.util.Locale;
import junit.framework.TestCase;

public class NumberFormatterTest extends TestCase {
	public void testPrecision() {
		assertEquals("1,234.57", NumberFormatter.withLocale(Locale.US).precision(Precision.fixedFraction(2)).format(1234.567).toString());
		assertEquals("1.234,57", NumberFormatter.with().precision(Precision.fixedFraction(2)).locale(Locale.GERMANY).format(1234.567).toString());
	}

	public void testCompactNotation() {
		assertEquals("12K", NumberFormatter.withLocale(Locale.US).notation(Notation.compactShort()).format(12345).toString());
	}

	public void testUnit() {
		assertEquals("5 m", NumberFormatter.withLocale(Locale.US).unit(MeasureUnit.METER).format(5).toString());
	}
}
