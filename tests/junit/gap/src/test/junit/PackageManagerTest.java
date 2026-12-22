package test.junit;

import android.content.Context;
import android.content.pm.PackageManager;
import android.test.InstrumentationTestCase;

public class PackageManagerTest extends InstrumentationTestCase {
	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	public void testBooleanProperty() throws Exception {
		PackageManager.Property property = context().getPackageManager().getProperty("test.junit.FLAG", context().getPackageName());
		assertTrue(property.isBoolean());
		assertTrue(property.getBoolean());
		assertFalse(property.isString());
		assertEquals("test.junit.FLAG", property.getName());
		assertEquals(context().getPackageName(), property.getPackageName());
		assertNull(property.getClassName());
	}

	public void testStringProperty() throws Exception {
		PackageManager.Property property = context().getPackageManager().getProperty("test.junit.TEXT", context().getPackageName());
		assertTrue(property.isString());
		assertEquals("text", property.getString());
		assertFalse(property.isBoolean());
		assertFalse(property.getBoolean());
	}

	public void testIntegerProperty() throws Exception {
		PackageManager.Property property = context().getPackageManager().getProperty("test.junit.NUMBER", context().getPackageName());
		assertTrue(property.isInteger());
		assertEquals(7, property.getInteger());
	}

	public void testMissingPropertyThrows() {
		try {
			context().getPackageManager().getProperty("test.junit.MISSING", context().getPackageName());
			fail();
		} catch (PackageManager.NameNotFoundException expected) {
		}
	}

	public void testPropertyOfAnUnknownPackageThrows() {
		try {
			context().getPackageManager().getProperty("test.junit.FLAG", "test.junit.no.such.package");
			fail();
		} catch (PackageManager.NameNotFoundException expected) {
		}
	}
}
