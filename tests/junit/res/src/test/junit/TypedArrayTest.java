package test.junit;

import android.content.res.TypedArray;
import android.util.TypedValue;

public class TypedArrayTest extends ResourceTestCase {
	private static final int[] TEXT = {android.R.attr.text};

	private static void assertItem(TypedArray array, int index, boolean hasValue, boolean hasValueOrEmpty, int type) {
		assertEquals(hasValue, array.hasValue(index));
		assertEquals(hasValueOrEmpty, array.hasValueOrEmpty(index));
		assertEquals(type, array.getType(index));
	}

	public void testNullAndEmptyItemsHaveNoValue() {
		TypedArray array = resources().obtainTypedArray(id("array", "with_null"));
		assertEquals(4, array.length());
		assertItem(array, 0, false, false, TypedValue.TYPE_NULL);
		assertNull(array.peekValue(0));
		assertNull(array.getDrawable(0));
		assertEquals(0x11223344, array.getColor(0, 0x11223344));
		assertItem(array, 2, false, true, TypedValue.TYPE_NULL);
		assertNull(array.peekValue(2));
		array.recycle();
	}

	public void testItemsHaveTheirTypeAndResource() {
		TypedArray array = resources().obtainTypedArray(id("array", "with_null"));
		assertItem(array, 1, true, true, TypedValue.TYPE_INT_COLOR_ARGB8);
		assertEquals(0xff00ff00, array.getColor(1, 0));
		assertEquals(0xff00ff00, array.peekValue(1).data);
		assertEquals(id("color", "green"), array.getResourceId(1, -1));
		assertItem(array, 3, true, true, TypedValue.TYPE_INT_DEC);
		assertEquals(7, array.peekValue(3).data);
		assertEquals(-1, array.getResourceId(3, -1));
		array.recycle();
	}

	public void testEmptyStringIsNoNumber() {
		TypedArray array = context().obtainStyledAttributes(id("style", "EmptyText"), TEXT);
		TypedValue value = new TypedValue();
		assertTrue(array.getValue(0, value));
		assertEquals(TypedValue.TYPE_STRING, value.type);
		assertEquals("", value.string.toString());
		assertEquals(7, array.getInt(0, 7));
		assertTrue(array.getBoolean(0, true));
		try {
			array.getInteger(0, 7);
			fail();
		} catch (UnsupportedOperationException expected) {
		}
		array.recycle();
	}
}
