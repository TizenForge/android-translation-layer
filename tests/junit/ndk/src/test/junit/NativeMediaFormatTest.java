package test.junit;

import junit.framework.TestCase;

public class NativeMediaFormatTest extends TestCase {
	static {
		System.loadLibrary("confnative");
	}

	private static native String int32();
	private static native String int64();
	private static native String size();
	private static native String floats();
	private static native String doubles();
	private static native String rect();
	private static native String string();
	private static native String buffer();
	private static native String replace();
	private static native String describe();
	private static native String clear();
	private static native String copy();

	public void testInt32IsOnlyAnInt32() {
		assertEquals("1 5 0 -1 0 -1 -7 0", int32());
	}

	public void testInt64KeepsTheFullRange() {
		assertEquals("1 9223372036854775807 0 -1 0 -1", int64());
	}

	public void testSizeIsItsOwnType() {
		assertEquals("1 10 1 1 0 -1", size());
	}

	public void testFloatIsNotADouble() {
		assertEquals("1 1.50 1 1 0 -1.00", floats());
	}

	public void testDoubleKeepsTheFullPrecision() {
		assertEquals("1 100.50 1 1 0 -1.00", doubles());
	}

	public void testRectGivesFourEdges() {
		assertEquals("1 1 -2 300 400 0 -1 -1 -1 -1 0", rect());
	}

	public void testStringStaysValidUntilTheNextGetOfItsName() {
		assertEquals("1 1 This is my test string 1 new o 0 1 0 1 []", string());
	}

	public void testBufferIsACopy() {
		assertEquals("1 1 408 1 2 1 0 0", buffer());
	}

	public void testSetWithAnotherTypeReplacesTheValue() {
		assertEquals("0 -1 1 x key: string(x)}", replace());
	}

	public void testToStringListsTheEntriesInTheOrderOfTheFirstSet() {
		assertEquals("} a: int32(7), b: int64(-2), c: size_t(3), d: float(1.500000), e: double(2.250000), f: Rect(1, 2, 3, 4), g: string(text), h: data}", describe());
	}

	public void testClearRemovesAllEntries() {
		assertEquals("0 0 0 } 1 6", clear());
	}

	public void testCopyReplacesTheEntriesAndSharesTheBuffers() {
		assertEquals("0 0 1 100.5 1 -10004 -10004 0 0 100.5 trouble: double(100.500000), data: data} 0 }", copy());
	}
}
