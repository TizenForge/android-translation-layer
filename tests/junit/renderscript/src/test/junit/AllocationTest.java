package test.junit;

import android.graphics.Bitmap;
import android.renderscript.Allocation;
import android.renderscript.Element;
import android.renderscript.RSIllegalArgumentException;
import android.renderscript.RenderScript;
import android.renderscript.Type;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

public class AllocationTest extends RenderScriptTestCase {
	private static Bitmap copy(Allocation allocation) {
		Bitmap bitmap = Bitmap.createBitmap(allocation.getType().getX(), allocation.getType().getY(), Bitmap.Config.ARGB_8888);
		allocation.copyTo(bitmap);
		return bitmap;
	}

	public void testContextBelongsToTheApplication() {
		assertSame(getContext().getApplicationContext(), rs.getApplicationContext());
		rs.finish();
	}

	public void testFloatsMakeARoundTrip() {
		Allocation allocation = Allocation.createTyped(rs, Type.createX(rs, Element.F32(rs), 5));
		assertEquals(20, allocation.getBytesSize());
		assertEquals(Allocation.USAGE_SCRIPT, allocation.getUsage());
		float[] values = {1.5f, -2f, 3.25f, 0f, 9f};
		allocation.copyFrom(values);
		float[] result = new float[5];
		allocation.copyTo(result);
		assertTrue(Arrays.equals(values, result));
	}

	public void testBitmapMakesARoundTrip() {
		Bitmap bitmap = pattern(19, 7, false, 4);
		Allocation shared = Allocation.createFromBitmap(rs, bitmap);
		assertEquals(Allocation.USAGE_SHARED | Allocation.USAGE_SCRIPT | Allocation.USAGE_GRAPHICS_TEXTURE, shared.getUsage());
		assertEquals(Element.DataKind.PIXEL_RGBA, shared.getElement().getDataKind());
		assertEquals(19, shared.getType().getX());
		assertEquals(7, shared.getType().getY());
		assertFalse(shared.getType().hasMipmaps());
		assertEquals(crc(bitmap), crc(copy(shared)));
		Allocation script = Allocation.createFromBitmap(rs, bitmap, Allocation.MipmapControl.MIPMAP_NONE, Allocation.USAGE_SCRIPT);
		assertEquals(Allocation.USAGE_SCRIPT, script.getUsage());
		assertEquals(crc(bitmap), crc(copy(script)));
	}

	public void testBitmapGivesPremultipliedBytes() {
		byte[] bytes = new byte[19 * 7 * 4];
		Allocation.createFromBitmap(rs, pattern(19, 7, false, 4)).copyTo(bytes);
		assertEquals("[6, 0, -26, -1]", Arrays.toString(Arrays.copyOf(bytes, 4)));
		assertEquals("13a28640", crc(bytes));
	}

	public void testBitmapMustHaveTheSameSize() {
		Allocation allocation = Allocation.createFromBitmap(rs, pattern(19, 7, false, 4));
		try {
			allocation.copyTo(Bitmap.createBitmap(18, 7, Bitmap.Config.ARGB_8888));
			fail();
		} catch (RSIllegalArgumentException e) {
			assertEquals("Cannot update allocation from bitmap, sizes mismatch", e.getMessage());
		}
	}

	public void testAutoPaddingPacksVectorsOfThree() {
		Allocation allocation = Allocation.createTyped(rs, Type.createXY(rs, Element.F32_3(rs), 4, 3));
		allocation.setAutoPadding(true);
		byte[] bytes = new byte[4 * 3 * 12];
		for (int i = 0; i < bytes.length; i++)
			bytes[i] = (byte)(i * 7 + 1);
		allocation.copyFromUnchecked(bytes);
		float[] all = new float[4 * 3 * 3];
		allocation.copyTo(all);
		assertFloats(bytes, 0, all);
		float[] range = new float[2 * 3];
		allocation.copy2DRangeTo(1, 1, 2, 1, range);
		assertFloats(bytes, 5 * 12, range);
		try {
			allocation.copyFromUnchecked(new byte[bytes.length - 1]);
			fail();
		} catch (RSIllegalArgumentException e) {
			assertEquals("Array too small for allocation type.", e.getMessage());
		}
	}

	private static void assertFloats(byte[] bytes, int offset, float[] values) {
		ByteBuffer expected = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
		for (int i = 0; i < values.length; i++)
			assertEquals(expected.getInt(offset + i * 4), Float.floatToRawIntBits(values[i]));
	}

	public void testObjectsOfADestroyedContextDoNotThrow() {
		RenderScript destroyed = RenderScript.create(getContext());
		Allocation allocation = Allocation.createTyped(destroyed, Type.createX(destroyed, Element.U8(destroyed), 4));
		destroyed.destroy();
		allocation.copyFrom(new byte[4]);
		Element.U8(destroyed);
	}
}
