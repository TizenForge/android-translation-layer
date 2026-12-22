package test.junit;

import android.renderscript.Element;
import android.renderscript.Type;

public class ElementTest extends RenderScriptTestCase {
	private static void assertElement(Element element, int bytes, int vector, Element.DataKind kind) {
		assertEquals(bytes, element.getBytesSize());
		assertEquals(vector, element.getVectorSize());
		assertEquals(Element.DataType.UNSIGNED_8, element.getDataType());
		assertEquals(kind, element.getDataKind());
	}

	public void testByteElements() {
		assertElement(Element.U8_4(rs), 4, 4, Element.DataKind.USER);
		assertElement(Element.U8(rs), 1, 1, Element.DataKind.USER);
		assertElement(Element.RGBA_8888(rs), 4, 4, Element.DataKind.PIXEL_RGBA);
		assertElement(Element.A_8(rs), 1, 1, Element.DataKind.PIXEL_A);
		assertSame(Element.U8_4(rs), Element.U8_4(rs));
	}

	public void testElementsWithTheSameDataAreCompatible() {
		assertTrue(Element.U8_4(rs).isCompatible(Element.RGBA_8888(rs)));
		assertTrue(Element.U8(rs).isCompatible(Element.A_8(rs)));
		assertFalse(Element.U8_4(rs).isCompatible(Element.U8(rs)));
	}

	public void testVectorOfThreeTakesTheSpaceOfFour() {
		assertEquals(16, Element.F32_3(rs).getBytesSize());
		assertEquals(3, Element.F32_3(rs).getVectorSize());
	}

	public void testStructElement() {
		Element struct = new Element.Builder(rs).add(Element.F32(rs), "x").add(Element.U8_4(rs), "c", 2).create();
		assertEquals(12, struct.getBytesSize());
		assertEquals(2, struct.getSubElementCount());
		assertEquals("c", struct.getSubElementName(1));
		assertEquals(2, struct.getSubElementArraySize(1));
		assertEquals(4, struct.getSubElementOffsetBytes(1));
		assertFalse(struct.isComplex());
	}

	public void testTypeSizes() {
		Type type = Type.createXY(rs, Element.U8_4(rs), 17, 9);
		assertEquals(17, type.getX());
		assertEquals(9, type.getY());
		assertEquals(0, type.getZ());
		assertEquals(153, type.getCount());
		assertFalse(type.hasMipmaps());
		assertFalse(type.hasFaces());
		Type mipmaps = new Type.Builder(rs, Element.U8(rs)).setX(8).setY(4).setMipmaps(true).create();
		assertTrue(mipmaps.hasMipmaps());
		assertEquals(43, mipmaps.getCount());
	}
}
