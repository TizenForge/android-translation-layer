package test.junit;

import android.opengl.GLES20;
import android.opengl.GLES30;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.LongBuffer;

public class Gles30Test extends GlTestCase {
	private static final String VERTEX = "#version 300 es\nuniform Block { vec4 a; vec4 b; } blk;\nuniform vec4 u;\nout vec4 v;\n"
			+ "void main() { v = blk.a + blk.b + u; gl_Position = vec4(0.0); }\n";
	private static final String FRAGMENT = "#version 300 es\nprecision mediump float;\nin vec4 v;\nout vec4 o;\nvoid main() { o = v; }\n";

	private int buffer;

	@Override
	protected void setUp() {
		super.setUp();
		int[] id = new int[1];
		GLES20.glGenBuffers(1, id, 0);
		buffer = id[0];
		GLES20.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, buffer);
		ByteBuffer data = direct(64);
		for (int i = 0; i < 64; i++)
			data.put(i, (byte)i);
		GLES20.glBufferData(GLES30.GL_UNIFORM_BUFFER, 64, data, GLES20.GL_STATIC_DRAW);
		GLES30.glBindBufferRange(GLES30.GL_UNIFORM_BUFFER, 0, buffer, 0, 32);
		assertNoGlError();
	}

	private static ByteBuffer direct(int size) {
		return ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder());
	}

	private static void attach(int program, int type, String source) {
		int shader = GLES20.glCreateShader(type);
		GLES20.glShaderSource(shader, source);
		GLES20.glCompileShader(shader);
		GLES20.glAttachShader(program, shader);
	}

	private static int program() {
		int program = GLES20.glCreateProgram();
		attach(program, GLES20.GL_VERTEX_SHADER, VERTEX);
		attach(program, GLES20.GL_FRAGMENT_SHADER, FRAGMENT);
		GLES30.glTransformFeedbackVaryings(program, new String[] {"v"}, GLES30.GL_INTERLEAVED_ATTRIBS);
		GLES20.glLinkProgram(program);
		int[] linked = new int[1];
		GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0);
		assertEquals(GLES20.GL_TRUE, linked[0]);
		return program;
	}

	public void testGetIntegeri() {
		int[] values = {-1, -1};
		GLES30.glGetIntegeri_v(GLES30.GL_UNIFORM_BUFFER_BINDING, 0, values, 1);
		assertEquals(-1, values[0]);
		assertEquals(buffer, values[1]);
		IntBuffer direct = direct(8).asIntBuffer();
		direct.position(1);
		GLES30.glGetIntegeri_v(GLES30.GL_UNIFORM_BUFFER_BINDING, 0, direct);
		assertEquals(1, direct.position());
		assertEquals(buffer, direct.get(1));
		IntBuffer heap = IntBuffer.allocate(1);
		GLES30.glGetIntegeri_v(GLES30.GL_UNIFORM_BUFFER_BINDING, 0, heap);
		assertEquals(buffer, heap.get(0));
		assertNoGlError();
	}

	public void testGetIntegeriChecksTheArray() {
		try {
			GLES30.glGetIntegeri_v(GLES30.GL_UNIFORM_BUFFER_BINDING, 0, (int[])null, 0);
			fail();
		} catch (IllegalArgumentException e) {
			assertEquals("data == null", e.getMessage());
		}
		try {
			GLES30.glGetIntegeri_v(GLES30.GL_UNIFORM_BUFFER_BINDING, 0, new int[1], -1);
			fail();
		} catch (IllegalArgumentException e) {
			assertEquals("offset < 0", e.getMessage());
		}
	}

	public void testGetInteger64() {
		long[] values = {-1, -1};
		GLES30.glGetInteger64i_v(GLES30.GL_UNIFORM_BUFFER_SIZE, 0, values, 1);
		assertEquals(-1, values[0]);
		assertEquals(32, values[1]);
		LongBuffer direct = direct(8).asLongBuffer();
		GLES30.glGetInteger64i_v(GLES30.GL_UNIFORM_BUFFER_SIZE, 0, direct);
		assertEquals(32, direct.get(0));
		GLES30.glGetInteger64v(GLES30.GL_MAX_UNIFORM_BLOCK_SIZE, values, 0);
		assertTrue(values[0] >= 16384);
		GLES30.glGetBufferParameteri64v(GLES30.GL_UNIFORM_BUFFER, GLES20.GL_BUFFER_SIZE, values, 0);
		assertEquals(64, values[0]);
		assertNoGlError();
		try {
			GLES30.glGetInteger64i_v(GLES30.GL_UNIFORM_BUFFER_SIZE, 0, (long[])null, 0);
			fail();
		} catch (IllegalArgumentException e) {
			assertEquals("data == null", e.getMessage());
		}
	}

	public void testMapBufferRange() {
		ByteBuffer mapped = (ByteBuffer)GLES30.glMapBufferRange(GLES30.GL_UNIFORM_BUFFER, 8, 16, GLES30.GL_MAP_READ_BIT);
		assertEquals(16, mapped.capacity());
		assertTrue(mapped.isDirect());
		assertEquals(8, mapped.get(0));
		assertEquals(23, mapped.get(15));
		ByteBuffer pointer = (ByteBuffer)GLES30.glGetBufferPointerv(GLES30.GL_UNIFORM_BUFFER, GLES30.GL_BUFFER_MAP_POINTER);
		assertEquals(16, pointer.capacity());
		assertEquals(9, pointer.get(1));
		assertTrue(GLES30.glUnmapBuffer(GLES30.GL_UNIFORM_BUFFER));
		pointer = (ByteBuffer)GLES30.glGetBufferPointerv(GLES30.GL_UNIFORM_BUFFER, GLES30.GL_BUFFER_MAP_POINTER);
		assertEquals(0, pointer.capacity());
		assertNoGlError();
	}

	public void testMapBufferRangeThatIsTooLong() {
		assertNull(GLES30.glMapBufferRange(GLES30.GL_UNIFORM_BUFFER, 0, 1000, GLES30.GL_MAP_READ_BIT));
		assertEquals(GLES20.GL_INVALID_VALUE, GLES20.glGetError());
	}

	public void testUniformIndices() {
		int program = program();
		int[] indices = {-5, -5, -5, -5};
		GLES30.glGetUniformIndices(program, new String[] {"u", "Block.a", "missing"}, indices, 1);
		assertEquals(-5, indices[0]);
		assertTrue(indices[1] >= 0);
		assertTrue(indices[2] >= 0);
		assertEquals(GLES30.GL_INVALID_INDEX, indices[3]);
		IntBuffer buffer = IntBuffer.allocate(2);
		GLES30.glGetUniformIndices(program, new String[] {"Block.b", "missing"}, buffer);
		assertTrue(buffer.get(0) >= 0);
		assertEquals(GLES30.GL_INVALID_INDEX, buffer.get(1));
		assertNoGlError();
		try {
			GLES30.glGetUniformIndices(program, new String[] {"u", "Block.a"}, new int[1], 0);
			fail();
		} catch (IllegalArgumentException e) {
			assertEquals("not enough space in uniformIndices", e.getMessage());
		}
		try {
			GLES30.glGetUniformIndices(program, null, new int[1], 0);
			fail();
		} catch (IllegalArgumentException e) {
			assertEquals("uniformNames == null", e.getMessage());
		}
	}

	public void testUniformBlock() throws Exception {
		int program = program();
		assertEquals(0, GLES30.glGetUniformBlockIndex(program, "Block"));
		assertEquals("Block", GLES30.glGetActiveUniformBlockName(program, 0));
		int[] length = new int[2];
		byte[] name = new byte[16];
		GLES30.glGetActiveUniformBlockName(program, 0, 16, length, 1, name, 2);
		assertEquals("Block", new String(name, 2, length[1], "US-ASCII"));
		for (ByteBuffer buffer : new ByteBuffer[] {ByteBuffer.allocateDirect(16), ByteBuffer.allocate(16)}) {
			IntBuffer size = IntBuffer.allocate(1);
			GLES30.glGetActiveUniformBlockName(program, 0, size, buffer);
			byte[] bytes = new byte[size.get(0)];
			buffer.get(bytes);
			assertEquals("Block", new String(bytes, "US-ASCII"));
		}
		int[] uniforms = new int[1];
		GLES30.glGetActiveUniformBlockiv(program, 0, GLES30.GL_UNIFORM_BLOCK_ACTIVE_UNIFORMS, uniforms, 0);
		assertEquals(2, uniforms[0]);
		assertNoGlError();
	}

	// the string forms of Android 12 give an empty name and leave the size and the type at 0
	public void testTransformFeedbackVaryingAsString() {
		int program = program();
		int[] size = new int[2], type = new int[2];
		assertEquals("", GLES30.glGetTransformFeedbackVarying(program, 0, size, 1, type, 1));
		assertEquals(0, size[1]);
		assertEquals(0, type[1]);
		assertEquals("", GLES30.glGetTransformFeedbackVarying(program, 0, IntBuffer.allocate(1), IntBuffer.allocate(1)));
		assertEquals("", GLES30.glGetTransformFeedbackVarying(program, 0, null, 0, new int[1], 0));
		assertNoGlError();
	}

	public void testTransformFeedbackVaryingAsBytes() {
		int program = program();
		int[] length = new int[1], size = new int[1], type = new int[1];
		byte[] name = new byte[8];
		GLES30.glGetTransformFeedbackVarying(program, 0, 8, length, 0, size, 0, type, 0, name, 0);
		assertEquals(1, length[0]);
		assertEquals(1, size[0]);
		assertEquals(GLES20.GL_FLOAT_VEC4, type[0]);
		assertEquals('v', name[0]);
		IntBuffer lengths = IntBuffer.allocate(1);
		ByteBuffer names = ByteBuffer.allocateDirect(8);
		GLES30.glGetTransformFeedbackVarying(program, 0, 8, lengths, IntBuffer.allocate(1), IntBuffer.allocate(1), names);
		assertEquals(1, lengths.get(0));
		assertEquals('v', names.get(0));
		assertNoGlError();
		try {
			GLES30.glGetTransformFeedbackVarying(program, 0, 8, IntBuffer.allocate(1), IntBuffer.allocate(1), IntBuffer.allocate(1), (byte)0);
			fail();
		} catch (UnsupportedOperationException e) {
			assertEquals("deprecated", e.getMessage());
		}
	}

	public void testGetStringi() {
		int[] count = new int[1];
		GLES20.glGetIntegerv(GLES30.GL_NUM_EXTENSIONS, count, 0);
		for (int i = 0; i < count[0]; i++)
			assertNotNull(GLES30.glGetStringi(GLES20.GL_EXTENSIONS, i));
		assertNoGlError();
	}

	public void testFenceSync() {
		long sync = GLES30.glFenceSync(GLES30.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
		assertTrue(GLES30.glIsSync(sync));
		int[] value = new int[1], length = new int[1];
		GLES30.glGetSynciv(sync, GLES30.GL_OBJECT_TYPE, 1, length, 0, value, 0);
		assertEquals(1, length[0]);
		assertEquals(GLES30.GL_SYNC_FENCE, value[0]);
		int wait = GLES30.glClientWaitSync(sync, GLES30.GL_SYNC_FLUSH_COMMANDS_BIT, 10000000000L);
		assertTrue(wait == GLES30.GL_ALREADY_SIGNALED || wait == GLES30.GL_CONDITION_SATISFIED);
		GLES30.glDeleteSync(sync);
		assertNoGlError();
	}

	public void testGetInternalformat() {
		int[] value = {-1};
		GLES30.glGetInternalformativ(GLES30.GL_RENDERBUFFER, GLES30.GL_RGBA8, GLES30.GL_NUM_SAMPLE_COUNTS, 1, value, 0);
		assertTrue(value[0] >= 0);
		assertNoGlError();
	}
}
