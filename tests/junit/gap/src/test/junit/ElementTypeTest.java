package test.junit;

import java.lang.annotation.ElementType;
import junit.framework.TestCase;

public class ElementTypeTest extends TestCase {
	public void testModule() {
		assertEquals("MODULE", ElementType.MODULE.name());
		assertSame(ElementType.MODULE, ElementType.valueOf("MODULE"));
		assertEquals(ElementType.TYPE_USE.ordinal() + 1, ElementType.MODULE.ordinal());
	}

	public void testValues() {
		ElementType[] values = ElementType.values();
		assertEquals(ElementType.MODULE, values[values.length - 1]);
	}
}
