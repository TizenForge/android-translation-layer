package test.junit;

import android.opengl.GLES20;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import junit.framework.TestCase;

public class GlesBufferTest extends TestCase {
	public void testVertexPointerNeedsADirectBuffer() {
		GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer());
		try {
			GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, FloatBuffer.allocate(8));
			fail();
		} catch (IllegalArgumentException expected) {
			assertEquals("Must use a native order direct Buffer", expected.getMessage());
		}
	}
}
