package android.renderscript;

import java.nio.ByteBuffer;
import java.util.HashMap;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.os.Trace;
import android.util.Log;
import android.view.Surface;

@Deprecated
public class Allocation extends BaseObj {
	private static final int MAX_NUMBER_IO_INPUT_ALLOC = 16;

	Type mType;
	boolean mOwningType = false;
	Bitmap mBitmap;
	int mUsage;
	Allocation mAdaptedAllocation;
	int mSize;
	MipmapControl mMipmapControl;

	long mTimeStamp = -1;
	boolean mReadAllowed = true;
	boolean mWriteAllowed = true;
	boolean mAutoPadding = false;
	int mSelectedX;
	int mSelectedY;
	int mSelectedZ;
	int mSelectedLOD;
	int mSelectedArray[];
	Type.CubemapFace mSelectedFace = Type.CubemapFace.POSITIVE_X;

	int mCurrentDimX;
	int mCurrentDimY;
	int mCurrentDimZ;
	int mCurrentCount;
	static HashMap<Long, Allocation> mAllocationMap =
			new HashMap<Long, Allocation>();
	OnBufferAvailableListener mBufferNotifier;

	private Surface mGetSurfaceSurface = null;
	private ByteBuffer mByteBuffer = null;
	private long mByteBufferStride = -1;

	private Element.DataType validateObjectIsPrimitiveArray(Object d, boolean checkType) {
		final Class c = d.getClass();
		if (!c.isArray()) {
			throw new RSIllegalArgumentException("Object passed is not an array of primitives.");
		}
		final Class cmp = c.getComponentType();
		if (!cmp.isPrimitive()) {
			throw new RSIllegalArgumentException("Object passed is not an Array of primitives.");
		}

		if (cmp == Long.TYPE) {
			if (checkType) {
				validateIsInt64();
				return mType.mElement.mType;
			}
			return Element.DataType.SIGNED_64;
		}

		if (cmp == Integer.TYPE) {
			if (checkType) {
				validateIsInt32();
				return mType.mElement.mType;
			}
			return Element.DataType.SIGNED_32;
		}

		if (cmp == Short.TYPE) {
			if (checkType) {
				validateIsInt16OrFloat16();
				return mType.mElement.mType;
			}
			return Element.DataType.SIGNED_16;
		}

		if (cmp == Byte.TYPE) {
			if (checkType) {
				validateIsInt8();
				return mType.mElement.mType;
			}
			return Element.DataType.SIGNED_8;
		}

		if (cmp == Float.TYPE) {
			if (checkType) {
				validateIsFloat32();
			}
			return Element.DataType.FLOAT_32;
		}

		if (cmp == Double.TYPE) {
			if (checkType) {
				validateIsFloat64();
			}
			return Element.DataType.FLOAT_64;
		}

		throw new RSIllegalArgumentException("Parameter of type " + cmp.getSimpleName() +
			"[] is not compatible with data type " + mType.mElement.mType.name() +
			" of allocation");
	}

	public static final int USAGE_SCRIPT = 0x0001;

	public static final int USAGE_GRAPHICS_TEXTURE = 0x0002;

	public static final int USAGE_GRAPHICS_VERTEX = 0x0004;

	public static final int USAGE_GRAPHICS_CONSTANTS = 0x0008;

	public static final int USAGE_GRAPHICS_RENDER_TARGET = 0x0010;

	public static final int USAGE_IO_INPUT = 0x0020;

	public static final int USAGE_IO_OUTPUT = 0x0040;

	public static final int USAGE_SHARED = 0x0080;

	public enum MipmapControl {
		MIPMAP_NONE(0),

		MIPMAP_FULL(1),

		MIPMAP_ON_SYNC_TO_TEXTURE(2);

		int mID;
		MipmapControl(int id) {
			mID = id;
		}
	}

	private long getIDSafe() {
		if (mAdaptedAllocation != null) {
			return mAdaptedAllocation.getID(mRS);
		}
		return getID(mRS);
	}

	public Element getElement() {
		return mType.getElement();
	}

	public int getUsage() {
		return mUsage;
	}

	public MipmapControl getMipmap() {
		return mMipmapControl;
	}

	public void setAutoPadding(boolean useAutoPadding) {
		mAutoPadding = useAutoPadding;
	}

	public int getBytesSize() {
		if (mType.mDimYuv != 0) {
			return (int)Math.ceil(mType.getCount() * mType.getElement().getBytesSize() * 1.5);
		}
		return mType.getCount() * mType.getElement().getBytesSize();
	}

	private void updateCacheInfo(Type t) {
		mCurrentDimX = t.getX();
		mCurrentDimY = t.getY();
		mCurrentDimZ = t.getZ();
		mCurrentCount = mCurrentDimX;
		if (mCurrentDimY > 1) {
			mCurrentCount *= mCurrentDimY;
		}
		if (mCurrentDimZ > 1) {
			mCurrentCount *= mCurrentDimZ;
		}
	}

	private void setBitmap(Bitmap b) {
		mBitmap = b;
	}

	Allocation(long id, RenderScript rs, Type t, int usage) {
		super(id, rs);
		if ((usage & ~(USAGE_SCRIPT |
					   USAGE_GRAPHICS_TEXTURE |
					   USAGE_GRAPHICS_VERTEX |
					   USAGE_GRAPHICS_CONSTANTS |
					   USAGE_GRAPHICS_RENDER_TARGET |
					   USAGE_IO_INPUT |
					   USAGE_IO_OUTPUT |
					   USAGE_SHARED)) != 0) {
			throw new RSIllegalArgumentException("Unknown usage specified.");
		}

		if ((usage & USAGE_IO_INPUT) != 0) {
			mWriteAllowed = false;

			if ((usage & ~(USAGE_IO_INPUT |
						   USAGE_GRAPHICS_TEXTURE |
						   USAGE_SCRIPT)) != 0) {
				throw new RSIllegalArgumentException("Invalid usage combination.");
			}
		}

		mType = t;
		mUsage = usage;

		if (t != null) {
			mSize = mType.getCount() * mType.getElement().getBytesSize();
			updateCacheInfo(t);
		}
		try {
			RenderScript.registerNativeAllocation.invoke(RenderScript.sRuntime, mSize);
		} catch (Exception e) {
			Log.e(RenderScript.LOG_TAG, "Couldn't invoke registerNativeAllocation:" + e);
			throw new RSRuntimeException("Couldn't invoke registerNativeAllocation:" + e);
		}
		guard.open("destroy");
	}

	Allocation(long id, RenderScript rs, Type t, boolean owningType, int usage, MipmapControl mips) {
		this(id, rs, t, usage);
		mOwningType = owningType;
		mMipmapControl = mips;
	}

	protected void finalize() throws Throwable {
		RenderScript.registerNativeFree.invoke(RenderScript.sRuntime, mSize);
		super.finalize();
	}

	private void validateIsInt64() {
		if ((mType.mElement.mType == Element.DataType.SIGNED_64) ||
			(mType.mElement.mType == Element.DataType.UNSIGNED_64)) {
			return;
		}
		throw new RSIllegalArgumentException(
			"64 bit integer source does not match allocation type " + mType.mElement.mType);
	}

	private void validateIsInt32() {
		if ((mType.mElement.mType == Element.DataType.SIGNED_32) ||
			(mType.mElement.mType == Element.DataType.UNSIGNED_32)) {
			return;
		}
		throw new RSIllegalArgumentException(
			"32 bit integer source does not match allocation type " + mType.mElement.mType);
	}

	private void validateIsInt16OrFloat16() {
		if ((mType.mElement.mType == Element.DataType.SIGNED_16) ||
			(mType.mElement.mType == Element.DataType.UNSIGNED_16) ||
			(mType.mElement.mType == Element.DataType.FLOAT_16)) {
			return;
		}
		throw new RSIllegalArgumentException(
			"16 bit integer source does not match allocation type " + mType.mElement.mType);
	}

	private void validateIsInt8() {
		if ((mType.mElement.mType == Element.DataType.SIGNED_8) ||
			(mType.mElement.mType == Element.DataType.UNSIGNED_8)) {
			return;
		}
		throw new RSIllegalArgumentException(
			"8 bit integer source does not match allocation type " + mType.mElement.mType);
	}

	private void validateIsFloat32() {
		if (mType.mElement.mType == Element.DataType.FLOAT_32) {
			return;
		}
		throw new RSIllegalArgumentException(
			"32 bit float source does not match allocation type " + mType.mElement.mType);
	}

	private void validateIsFloat64() {
		if (mType.mElement.mType == Element.DataType.FLOAT_64) {
			return;
		}
		throw new RSIllegalArgumentException(
			"64 bit float source does not match allocation type " + mType.mElement.mType);
	}

	private void validateIsObject() {
		if ((mType.mElement.mType == Element.DataType.RS_ELEMENT) ||
			(mType.mElement.mType == Element.DataType.RS_TYPE) ||
			(mType.mElement.mType == Element.DataType.RS_ALLOCATION) ||
			(mType.mElement.mType == Element.DataType.RS_SAMPLER) ||
			(mType.mElement.mType == Element.DataType.RS_SCRIPT) ||
			(mType.mElement.mType == Element.DataType.RS_MESH) ||
			(mType.mElement.mType == Element.DataType.RS_PROGRAM_FRAGMENT) ||
			(mType.mElement.mType == Element.DataType.RS_PROGRAM_VERTEX) ||
			(mType.mElement.mType == Element.DataType.RS_PROGRAM_RASTER) ||
			(mType.mElement.mType == Element.DataType.RS_PROGRAM_STORE)) {
			return;
		}
		throw new RSIllegalArgumentException(
			"Object source does not match allocation type " + mType.mElement.mType);
	}

	@Override
	void updateFromNative() {
		super.updateFromNative();
		long typeID = mRS.nAllocationGetType(getID(mRS));
		if(typeID != 0) {
			mType = new Type(typeID, mRS);
			mType.updateFromNative();
			updateCacheInfo(mType);
		}
	}

	public Type getType() {
		return mType;
	}

	public void syncAll(int srcLocation) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "syncAll");
			switch (srcLocation) {
				case USAGE_GRAPHICS_TEXTURE:
				case USAGE_SCRIPT:
					if ((mUsage & USAGE_SHARED) != 0) {
						copyFrom(mBitmap);
					}
					break;
				case USAGE_GRAPHICS_CONSTANTS:
				case USAGE_GRAPHICS_VERTEX:
					break;
				case USAGE_SHARED:
					if ((mUsage & USAGE_SHARED) != 0) {
						copyTo(mBitmap);
					}
					break;
				default:
					throw new RSIllegalArgumentException("Source must be exactly one usage type.");
			}
			mRS.validate();
			mRS.nAllocationSyncAll(getIDSafe(), srcLocation);
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	public void ioSend() {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "ioSend");
			if ((mUsage & USAGE_IO_OUTPUT) == 0) {
				throw new RSIllegalArgumentException(
					"Can only send buffer if IO_OUTPUT usage specified.");
			}
			mRS.validate();
			mRS.nAllocationIoSend(getID(mRS));
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	public void ioReceive() {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "ioReceive");
			if ((mUsage & USAGE_IO_INPUT) == 0) {
				throw new RSIllegalArgumentException(
					"Can only receive if IO_INPUT usage specified.");
			}
			mRS.validate();
			mTimeStamp = mRS.nAllocationIoReceive(getID(mRS));
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	public void copyFrom(BaseObj[] d) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "copyFrom");
			mRS.validate();
			validateIsObject();
			if (d.length != mCurrentCount) {
				throw new RSIllegalArgumentException("Array size mismatch, allocation sizeX = " +
													  mCurrentCount + ", array length = " + d.length);
			}

			if (RenderScript.sPointerSize == 8) {
				long i[] = new long[d.length * 4];
				for (int ct=0; ct < d.length; ct++) {
					i[ct * 4] = d[ct].getID(mRS);
				}
				copy1DRangeFromUnchecked(0, mCurrentCount, i);
			} else {
				int i[] = new int[d.length];
				for (int ct=0; ct < d.length; ct++) {
					i[ct] = (int) d[ct].getID(mRS);
				}
				copy1DRangeFromUnchecked(0, mCurrentCount, i);
			}
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	private void validateBitmapFormat(Bitmap b) {
		Bitmap.Config bc = b.getConfig();
		if (bc == null) {
			throw new RSIllegalArgumentException("Bitmap has an unsupported format for this operation");
		}
		switch (bc) {
		case ALPHA_8:
			if (mType.getElement().mKind != Element.DataKind.PIXEL_A) {
				throw new RSIllegalArgumentException("Allocation kind is " +
													 mType.getElement().mKind + ", type " +
													 mType.getElement().mType +
													 " of " + mType.getElement().getBytesSize() +
													 " bytes, passed bitmap was " + bc);
			}
			break;
		case ARGB_8888:
			if ((mType.getElement().mKind != Element.DataKind.PIXEL_RGBA) ||
				(mType.getElement().getBytesSize() != 4)) {
				throw new RSIllegalArgumentException("Allocation kind is " +
													 mType.getElement().mKind + ", type " +
													 mType.getElement().mType +
													 " of " + mType.getElement().getBytesSize() +
													 " bytes, passed bitmap was " + bc);
			}
			break;
		case RGB_565:
			if ((mType.getElement().mKind != Element.DataKind.PIXEL_RGB) ||
				(mType.getElement().getBytesSize() != 2)) {
				throw new RSIllegalArgumentException("Allocation kind is " +
													 mType.getElement().mKind + ", type " +
													 mType.getElement().mType +
													 " of " + mType.getElement().getBytesSize() +
													 " bytes, passed bitmap was " + bc);
			}
			break;
		case ARGB_4444:
			if ((mType.getElement().mKind != Element.DataKind.PIXEL_RGBA) ||
				(mType.getElement().getBytesSize() != 2)) {
				throw new RSIllegalArgumentException("Allocation kind is " +
													 mType.getElement().mKind + ", type " +
													 mType.getElement().mType +
													 " of " + mType.getElement().getBytesSize() +
													 " bytes, passed bitmap was " + bc);
			}
			break;
		}
	}

	private void validateBitmapSize(Bitmap b) {
		if((mCurrentDimX != b.getWidth()) || (mCurrentDimY != b.getHeight())) {
			throw new RSIllegalArgumentException("Cannot update allocation from bitmap, sizes mismatch");
		}
	}

	private void copyFromUnchecked(Object array, Element.DataType dt, int arrayLen) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "copyFromUnchecked");
			mRS.validate();
			if (mCurrentDimZ > 0) {
				copy3DRangeFromUnchecked(0, 0, 0, mCurrentDimX, mCurrentDimY, mCurrentDimZ, array, dt, arrayLen);
			} else if (mCurrentDimY > 0) {
				copy2DRangeFromUnchecked(0, 0, mCurrentDimX, mCurrentDimY, array, dt, arrayLen);
			} else {
				copy1DRangeFromUnchecked(0, mCurrentCount, array, dt, arrayLen);
			}
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	public void copyFromUnchecked(Object array) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "copyFromUnchecked");
			copyFromUnchecked(array, validateObjectIsPrimitiveArray(array, false),
							  java.lang.reflect.Array.getLength(array));
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	public void copyFromUnchecked(int[] d) {
		copyFromUnchecked(d, Element.DataType.SIGNED_32, d.length);
	}

	public void copyFromUnchecked(short[] d) {
		copyFromUnchecked(d, Element.DataType.SIGNED_16, d.length);
	}

	public void copyFromUnchecked(byte[] d) {
		copyFromUnchecked(d, Element.DataType.SIGNED_8, d.length);
	}

	public void copyFromUnchecked(float[] d) {
		copyFromUnchecked(d, Element.DataType.FLOAT_32, d.length);
	}

	public void copyFrom(Object array) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "copyFrom");
			copyFromUnchecked(array, validateObjectIsPrimitiveArray(array, true),
							  java.lang.reflect.Array.getLength(array));
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	public void copyFrom(int[] d) {
		validateIsInt32();
		copyFromUnchecked(d, Element.DataType.SIGNED_32, d.length);
	}

	public void copyFrom(short[] d) {
		validateIsInt16OrFloat16();
		copyFromUnchecked(d, Element.DataType.SIGNED_16, d.length);
	}

	public void copyFrom(byte[] d) {
		validateIsInt8();
		copyFromUnchecked(d, Element.DataType.SIGNED_8, d.length);
	}

	public void copyFrom(float[] d) {
		validateIsFloat32();
		copyFromUnchecked(d, Element.DataType.FLOAT_32, d.length);
	}

	public void copyFrom(Bitmap b) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "copyFrom");
			mRS.validate();
			if (b.getConfig() == null) {
				Bitmap newBitmap = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888);
				Canvas c = new Canvas(newBitmap);
				c.drawBitmap(b, 0, 0, null);
				copyFrom(newBitmap);
				return;
			}
			validateBitmapSize(b);
			validateBitmapFormat(b);
			mRS.nAllocationCopyFromBitmap(getID(mRS), b);
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	public void copyFrom(Allocation a) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "copyFrom");
			mRS.validate();
			if (!mType.equals(a.getType())) {
				throw new RSIllegalArgumentException("Types of allocations must match.");
			}
			copy2DRangeFrom(0, 0, mCurrentDimX, mCurrentDimY, a, 0, 0);
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	public void setFromFieldPacker(int xoff, FieldPacker fp) {
		mRS.validate();
		int eSize = mType.mElement.getBytesSize();
		final byte[] data = fp.getData();
		int data_length = fp.getPos();

		int count = data_length / eSize;
		if ((eSize * count) != data_length) {
			throw new RSIllegalArgumentException("Field packer length " + data_length +
											   " not divisible by element size " + eSize + ".");
		}
		copy1DRangeFromUnchecked(xoff, count, data);
	}

	public void setFromFieldPacker(int xoff, int component_number, FieldPacker fp) {
		setFromFieldPacker(xoff, 0, 0, component_number, fp);
	}

	public void setFromFieldPacker(int xoff, int yoff, int zoff, int component_number, FieldPacker fp) {
		mRS.validate();
		if (component_number >= mType.mElement.mElements.length) {
			throw new RSIllegalArgumentException("Component_number " + component_number + " out of range.");
		}
		if(xoff < 0) {
			throw new RSIllegalArgumentException("Offset x must be >= 0.");
		}
		if(yoff < 0) {
			throw new RSIllegalArgumentException("Offset y must be >= 0.");
		}
		if(zoff < 0) {
			throw new RSIllegalArgumentException("Offset z must be >= 0.");
		}

		final byte[] data = fp.getData();
		int data_length = fp.getPos();
		int eSize = mType.mElement.mElements[component_number].getBytesSize();
		eSize *= mType.mElement.mArraySizes[component_number];

		if (data_length != eSize) {
			throw new RSIllegalArgumentException("Field packer sizelength " + data_length +
											   " does not match component size " + eSize + ".");
		}

		mRS.nAllocationElementData(getIDSafe(), xoff, yoff, zoff, mSelectedLOD,
								   component_number, data, data_length);
	}

	private void data1DChecks(int off, int count, int len, int dataSize, boolean usePadding) {
		mRS.validate();
		if(off < 0) {
			throw new RSIllegalArgumentException("Offset must be >= 0.");
		}
		if(count < 1) {
			throw new RSIllegalArgumentException("Count must be >= 1.");
		}
		if((off + count) > mCurrentCount) {
			throw new RSIllegalArgumentException("Overflow, Available count " + mCurrentCount +
											   ", got " + count + " at offset " + off + ".");
		}
		if(usePadding) {
			if(len < dataSize / 4 * 3) {
				throw new RSIllegalArgumentException("Array too small for allocation type.");
			}
		} else {
			if(len < dataSize) {
				throw new RSIllegalArgumentException("Array too small for allocation type.");
			}
		}
	}

	public void generateMipmaps() {
		mRS.nAllocationGenerateMipmaps(getID(mRS));
	}

	private void copy1DRangeFromUnchecked(int off, int count, Object array,
										  Element.DataType dt, int arrayLen) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "copy1DRangeFromUnchecked");
			final int dataSize = mType.mElement.getBytesSize() * count;
			boolean usePadding = false;
			if (mAutoPadding && (mType.getElement().getVectorSize() == 3)) {
				usePadding = true;
			}
			data1DChecks(off, count, arrayLen * dt.mSize, dataSize, usePadding);
			mRS.nAllocationData1D(getIDSafe(), off, mSelectedLOD, count, array, dataSize, dt,
								  mType.mElement.mType.mSize, usePadding);
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	public void copy1DRangeFromUnchecked(int off, int count, Object array) {
		copy1DRangeFromUnchecked(off, count, array,
								 validateObjectIsPrimitiveArray(array, false),
								 java.lang.reflect.Array.getLength(array));
	}

	public void copy1DRangeFromUnchecked(int off, int count, int[] d) {
		copy1DRangeFromUnchecked(off, count, (Object)d, Element.DataType.SIGNED_32, d.length);
	}

	public void copy1DRangeFromUnchecked(int off, int count, short[] d) {
		copy1DRangeFromUnchecked(off, count, (Object)d, Element.DataType.SIGNED_16, d.length);
	}

	public void copy1DRangeFromUnchecked(int off, int count, byte[] d) {
		copy1DRangeFromUnchecked(off, count, (Object)d, Element.DataType.SIGNED_8, d.length);
	}

	public void copy1DRangeFromUnchecked(int off, int count, float[] d) {
		copy1DRangeFromUnchecked(off, count, (Object)d, Element.DataType.FLOAT_32, d.length);
	}

	public void copy1DRangeFrom(int off, int count, Object array) {
		copy1DRangeFromUnchecked(off, count, array,
								 validateObjectIsPrimitiveArray(array, true),
								 java.lang.reflect.Array.getLength(array));
	}

	public void copy1DRangeFrom(int off, int count, int[] d) {
		validateIsInt32();
		copy1DRangeFromUnchecked(off, count, d, Element.DataType.SIGNED_32, d.length);
	}

	public void copy1DRangeFrom(int off, int count, short[] d) {
		validateIsInt16OrFloat16();
		copy1DRangeFromUnchecked(off, count, d, Element.DataType.SIGNED_16, d.length);
	}

	public void copy1DRangeFrom(int off, int count, byte[] d) {
		validateIsInt8();
		copy1DRangeFromUnchecked(off, count, d, Element.DataType.SIGNED_8, d.length);
	}

	public void copy1DRangeFrom(int off, int count, float[] d) {
		validateIsFloat32();
		copy1DRangeFromUnchecked(off, count, d, Element.DataType.FLOAT_32, d.length);
	}

	public void copy1DRangeFrom(int off, int count, Allocation data, int dataOff) {
		Trace.traceBegin(RenderScript.TRACE_TAG, "copy1DRangeFrom");
		mRS.nAllocationData2D(getIDSafe(), off, 0,
							  mSelectedLOD, mSelectedFace.mID,
							  count, 1, data.getID(mRS), dataOff, 0,
							  data.mSelectedLOD, data.mSelectedFace.mID);
		Trace.traceEnd(RenderScript.TRACE_TAG);
	}

	private void validate2DRange(int xoff, int yoff, int w, int h) {
		if (mAdaptedAllocation != null) {
		} else {
			if (xoff < 0 || yoff < 0) {
				throw new RSIllegalArgumentException("Offset cannot be negative.");
			}
			if (h < 0 || w < 0) {
				throw new RSIllegalArgumentException("Height or width cannot be negative.");
			}
			if (((xoff + w) > mCurrentDimX) || ((yoff + h) > mCurrentDimY)) {
				throw new RSIllegalArgumentException("Updated region larger than allocation.");
			}
		}
	}

	void copy2DRangeFromUnchecked(int xoff, int yoff, int w, int h, Object array,
								  Element.DataType dt, int arrayLen) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "copy2DRangeFromUnchecked");
			mRS.validate();
			validate2DRange(xoff, yoff, w, h);
			final int dataSize = mType.mElement.getBytesSize() * w * h;
			boolean usePadding = false;
			int sizeBytes = arrayLen * dt.mSize;
			if (mAutoPadding && (mType.getElement().getVectorSize() == 3)) {
				if (dataSize / 4 * 3 > sizeBytes) {
					throw new RSIllegalArgumentException("Array too small for allocation type.");
				}
				usePadding = true;
				sizeBytes = dataSize;
			} else {
				if (dataSize > sizeBytes) {
					throw new RSIllegalArgumentException("Array too small for allocation type.");
				}
			}
			mRS.nAllocationData2D(getIDSafe(), xoff, yoff, mSelectedLOD, mSelectedFace.mID, w, h,
								  array, sizeBytes, dt,
								  mType.mElement.mType.mSize, usePadding);
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	public void copy2DRangeFrom(int xoff, int yoff, int w, int h, Object array) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "copy2DRangeFrom");
			copy2DRangeFromUnchecked(xoff, yoff, w, h, array,
									 validateObjectIsPrimitiveArray(array, true),
									 java.lang.reflect.Array.getLength(array));
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	public void copy2DRangeFrom(int xoff, int yoff, int w, int h, byte[] data) {
		validateIsInt8();
		copy2DRangeFromUnchecked(xoff, yoff, w, h, data,
								 Element.DataType.SIGNED_8, data.length);
	}

	public void copy2DRangeFrom(int xoff, int yoff, int w, int h, short[] data) {
		validateIsInt16OrFloat16();
		copy2DRangeFromUnchecked(xoff, yoff, w, h, data,
								 Element.DataType.SIGNED_16, data.length);
	}

	public void copy2DRangeFrom(int xoff, int yoff, int w, int h, int[] data) {
		validateIsInt32();
		copy2DRangeFromUnchecked(xoff, yoff, w, h, data,
								 Element.DataType.SIGNED_32, data.length);
	}

	public void copy2DRangeFrom(int xoff, int yoff, int w, int h, float[] data) {
		validateIsFloat32();
		copy2DRangeFromUnchecked(xoff, yoff, w, h, data,
								 Element.DataType.FLOAT_32, data.length);
	}

	public void copy2DRangeFrom(int xoff, int yoff, int w, int h,
								Allocation data, int dataXoff, int dataYoff) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "copy2DRangeFrom");
			mRS.validate();
			validate2DRange(xoff, yoff, w, h);
			mRS.nAllocationData2D(getIDSafe(), xoff, yoff,
								  mSelectedLOD, mSelectedFace.mID,
								  w, h, data.getID(mRS), dataXoff, dataYoff,
								  data.mSelectedLOD, data.mSelectedFace.mID);
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	public void copy2DRangeFrom(int xoff, int yoff, Bitmap data) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "copy2DRangeFrom");
			mRS.validate();
			if (data.getConfig() == null) {
				Bitmap newBitmap = Bitmap.createBitmap(data.getWidth(), data.getHeight(), Bitmap.Config.ARGB_8888);
				Canvas c = new Canvas(newBitmap);
				c.drawBitmap(data, 0, 0, null);
				copy2DRangeFrom(xoff, yoff, newBitmap);
				return;
			}
			validateBitmapFormat(data);
			validate2DRange(xoff, yoff, data.getWidth(), data.getHeight());
			mRS.nAllocationData2D(getIDSafe(), xoff, yoff, mSelectedLOD, mSelectedFace.mID, data);
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	private void validate3DRange(int xoff, int yoff, int zoff, int w, int h, int d) {
		if (mAdaptedAllocation != null) {
		} else {
			if (xoff < 0 || yoff < 0 || zoff < 0) {
				throw new RSIllegalArgumentException("Offset cannot be negative.");
			}
			if (h < 0 || w < 0 || d < 0) {
				throw new RSIllegalArgumentException("Height or width cannot be negative.");
			}
			if (((xoff + w) > mCurrentDimX) || ((yoff + h) > mCurrentDimY) || ((zoff + d) > mCurrentDimZ)) {
				throw new RSIllegalArgumentException("Updated region larger than allocation.");
			}
		}
	}

	private void copy3DRangeFromUnchecked(int xoff, int yoff, int zoff, int w, int h, int d,
										  Object array, Element.DataType dt, int arrayLen) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "copy3DRangeFromUnchecked");
			mRS.validate();
			validate3DRange(xoff, yoff, zoff, w, h, d);
			final int dataSize = mType.mElement.getBytesSize() * w * h * d;
			boolean usePadding = false;
			int sizeBytes = arrayLen * dt.mSize;
			if (mAutoPadding && (mType.getElement().getVectorSize() == 3)) {
				if (dataSize / 4 * 3 > sizeBytes) {
					throw new RSIllegalArgumentException("Array too small for allocation type.");
				}
				usePadding = true;
				sizeBytes = dataSize;
			} else {
				if (dataSize > sizeBytes) {
					throw new RSIllegalArgumentException("Array too small for allocation type.");
				}
			}
			mRS.nAllocationData3D(getIDSafe(), xoff, yoff, zoff, mSelectedLOD, w, h, d,
								  array, sizeBytes, dt,
								  mType.mElement.mType.mSize, usePadding);
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	public void copy3DRangeFrom(int xoff, int yoff, int zoff, int w, int h, int d, Object array) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "copy3DRangeFrom");
			copy3DRangeFromUnchecked(xoff, yoff, zoff, w, h, d, array,
									 validateObjectIsPrimitiveArray(array, true),
									 java.lang.reflect.Array.getLength(array));
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	public void copy3DRangeFrom(int xoff, int yoff, int zoff, int w, int h, int d,
								Allocation data, int dataXoff, int dataYoff, int dataZoff) {
		mRS.validate();
		validate3DRange(xoff, yoff, zoff, w, h, d);
		mRS.nAllocationData3D(getIDSafe(), xoff, yoff, zoff, mSelectedLOD,
							  w, h, d, data.getID(mRS), dataXoff, dataYoff, dataZoff,
							  data.mSelectedLOD);
	}

	public void copyTo(Bitmap b) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "copyTo");
			mRS.validate();
			validateBitmapFormat(b);
			validateBitmapSize(b);
			mRS.nAllocationCopyToBitmap(getID(mRS), b);
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	private void copyTo(Object array, Element.DataType dt, int arrayLen) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "copyTo");
			mRS.validate();
			boolean usePadding = false;
			if (mAutoPadding && (mType.getElement().getVectorSize() == 3)) {
				usePadding = true;
			}
			if (usePadding) {
				if (dt.mSize * arrayLen < mSize / 4 * 3) {
					throw new RSIllegalArgumentException(
						"Size of output array cannot be smaller than size of allocation.");
				}
			} else {
				if (dt.mSize * arrayLen < mSize) {
					throw new RSIllegalArgumentException(
						"Size of output array cannot be smaller than size of allocation.");
				}
			}
			mRS.nAllocationRead(getID(mRS), array, dt, mType.mElement.mType.mSize, usePadding);
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	public void copyTo(Object array) {
		copyTo(array, validateObjectIsPrimitiveArray(array, true),
			   java.lang.reflect.Array.getLength(array));
	}

	public void copyTo(byte[] d) {
		validateIsInt8();
		copyTo(d, Element.DataType.SIGNED_8, d.length);
	}

	public void copyTo(short[] d) {
		validateIsInt16OrFloat16();
		copyTo(d, Element.DataType.SIGNED_16, d.length);
	}

	public void copyTo(int[] d) {
		validateIsInt32();
		copyTo(d, Element.DataType.SIGNED_32, d.length);
	}

	public void copyTo(float[] d) {
		validateIsFloat32();
		copyTo(d, Element.DataType.FLOAT_32, d.length);
	}

	public void copyToFieldPacker(int xoff, int yoff, int zoff, int component_number, FieldPacker fp) {
		mRS.validate();
		if (component_number >= mType.mElement.mElements.length) {
			throw new RSIllegalArgumentException("Component_number " + component_number + " out of range.");
		}
		if(xoff < 0) {
			throw new RSIllegalArgumentException("Offset x must be >= 0.");
		}
		if(yoff < 0) {
			throw new RSIllegalArgumentException("Offset y must be >= 0.");
		}
		if(zoff < 0) {
			throw new RSIllegalArgumentException("Offset z must be >= 0.");
		}

		final byte[] data = fp.getData();
		int data_length = data.length;
		int eSize = mType.mElement.mElements[component_number].getBytesSize();
		eSize *= mType.mElement.mArraySizes[component_number];

		if (data_length != eSize) {
			throw new RSIllegalArgumentException("Field packer sizelength " + data_length +
											   " does not match component size " + eSize + ".");
		}

		mRS.nAllocationElementRead(getIDSafe(), xoff, yoff, zoff, mSelectedLOD,
								   component_number, data, data_length);
	}
	public synchronized void resize(int dimX) {
		if (mRS.getApplicationContext().getApplicationInfo().targetSdkVersion >= 21) {
			throw new RSRuntimeException("Resize is not allowed in API 21+.");
		}
		if ((mType.getY() > 0)|| (mType.getZ() > 0) || mType.hasFaces() || mType.hasMipmaps()) {
			throw new RSInvalidStateException("Resize only support for 1D allocations at this time.");
		}
		mRS.nAllocationResize1D(getID(mRS), dimX);
		mRS.finish();

		long typeID = mRS.nAllocationGetType(getID(mRS));
		mType.setID(0);
		mType = new Type(typeID, mRS);
		mType.updateFromNative();
		updateCacheInfo(mType);
	}

	private void copy1DRangeToUnchecked(int off, int count, Object array,
										Element.DataType dt, int arrayLen) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "copy1DRangeToUnchecked");
			final int dataSize = mType.mElement.getBytesSize() * count;
			boolean usePadding = false;
			if (mAutoPadding && (mType.getElement().getVectorSize() == 3)) {
				usePadding = true;
			}
			data1DChecks(off, count, arrayLen * dt.mSize, dataSize, usePadding);
			mRS.nAllocationRead1D(getIDSafe(), off, mSelectedLOD, count, array, dataSize, dt,
								  mType.mElement.mType.mSize, usePadding);
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	public void copy1DRangeToUnchecked(int off, int count, Object array) {
		copy1DRangeToUnchecked(off, count, array,
							   validateObjectIsPrimitiveArray(array, false),
							   java.lang.reflect.Array.getLength(array));
	}

	public void copy1DRangeToUnchecked(int off, int count, int[] d) {
		copy1DRangeToUnchecked(off, count, (Object)d, Element.DataType.SIGNED_32, d.length);
	}

	public void copy1DRangeToUnchecked(int off, int count, short[] d) {
		copy1DRangeToUnchecked(off, count, (Object)d, Element.DataType.SIGNED_16, d.length);
	}

	public void copy1DRangeToUnchecked(int off, int count, byte[] d) {
		copy1DRangeToUnchecked(off, count, (Object)d, Element.DataType.SIGNED_8, d.length);
	}

	public void copy1DRangeToUnchecked(int off, int count, float[] d) {
		copy1DRangeToUnchecked(off, count, (Object)d, Element.DataType.FLOAT_32, d.length);
	}

	public void copy1DRangeTo(int off, int count, Object array) {
		copy1DRangeToUnchecked(off, count, array,
							   validateObjectIsPrimitiveArray(array, true),
							   java.lang.reflect.Array.getLength(array));
	}

	public void copy1DRangeTo(int off, int count, int[] d) {
		validateIsInt32();
		copy1DRangeToUnchecked(off, count, d, Element.DataType.SIGNED_32, d.length);
	}

	public void copy1DRangeTo(int off, int count, short[] d) {
		validateIsInt16OrFloat16();
		copy1DRangeToUnchecked(off, count, d, Element.DataType.SIGNED_16, d.length);
	}

	public void copy1DRangeTo(int off, int count, byte[] d) {
		validateIsInt8();
		copy1DRangeToUnchecked(off, count, d, Element.DataType.SIGNED_8, d.length);
	}

	public void copy1DRangeTo(int off, int count, float[] d) {
		validateIsFloat32();
		copy1DRangeToUnchecked(off, count, d, Element.DataType.FLOAT_32, d.length);
	}

	void copy2DRangeToUnchecked(int xoff, int yoff, int w, int h, Object array,
								Element.DataType dt, int arrayLen) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "copy2DRangeToUnchecked");
			mRS.validate();
			validate2DRange(xoff, yoff, w, h);
			final int dataSize = mType.mElement.getBytesSize() * w * h;
			boolean usePadding = false;
			int sizeBytes = arrayLen * dt.mSize;
			if (mAutoPadding && (mType.getElement().getVectorSize() == 3)) {
				if (dataSize / 4 * 3 > sizeBytes) {
					throw new RSIllegalArgumentException("Array too small for allocation type.");
				}
				usePadding = true;
				sizeBytes = dataSize;
			} else {
				if (dataSize > sizeBytes) {
					throw new RSIllegalArgumentException("Array too small for allocation type.");
				}
			}
			mRS.nAllocationRead2D(getIDSafe(), xoff, yoff, mSelectedLOD, mSelectedFace.mID, w, h,
								  array, sizeBytes, dt, mType.mElement.mType.mSize, usePadding);
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	public void copy2DRangeTo(int xoff, int yoff, int w, int h, Object array) {
		copy2DRangeToUnchecked(xoff, yoff, w, h, array,
							   validateObjectIsPrimitiveArray(array, true),
							   java.lang.reflect.Array.getLength(array));
	}

	public void copy2DRangeTo(int xoff, int yoff, int w, int h, byte[] data) {
		validateIsInt8();
		copy2DRangeToUnchecked(xoff, yoff, w, h, data,
							   Element.DataType.SIGNED_8, data.length);
	}

	public void copy2DRangeTo(int xoff, int yoff, int w, int h, short[] data) {
		validateIsInt16OrFloat16();
		copy2DRangeToUnchecked(xoff, yoff, w, h, data,
							   Element.DataType.SIGNED_16, data.length);
	}

	public void copy2DRangeTo(int xoff, int yoff, int w, int h, int[] data) {
		validateIsInt32();
		copy2DRangeToUnchecked(xoff, yoff, w, h, data,
							   Element.DataType.SIGNED_32, data.length);
	}

	public void copy2DRangeTo(int xoff, int yoff, int w, int h, float[] data) {
		validateIsFloat32();
		copy2DRangeToUnchecked(xoff, yoff, w, h, data,
							   Element.DataType.FLOAT_32, data.length);
	}

	private void copy3DRangeToUnchecked(int xoff, int yoff, int zoff, int w, int h, int d,
										Object array, Element.DataType dt, int arrayLen) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "copy3DRangeToUnchecked");
			mRS.validate();
			validate3DRange(xoff, yoff, zoff, w, h, d);
			final int dataSize = mType.mElement.getBytesSize() * w * h * d;
			boolean usePadding = false;
			int sizeBytes = arrayLen * dt.mSize;
			if (mAutoPadding && (mType.getElement().getVectorSize() == 3)) {
				if (dataSize / 4 * 3 > sizeBytes) {
					throw new RSIllegalArgumentException("Array too small for allocation type.");
				}
				usePadding = true;
				sizeBytes = dataSize;
			} else {
				if (dataSize > sizeBytes) {
					throw new RSIllegalArgumentException("Array too small for allocation type.");
				}
			}
			mRS.nAllocationRead3D(getIDSafe(), xoff, yoff, zoff, mSelectedLOD, w, h, d,
								  array, sizeBytes, dt, mType.mElement.mType.mSize, usePadding);
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	public void copy3DRangeTo(int xoff, int yoff, int zoff, int w, int h, int d, Object array) {
		copy3DRangeToUnchecked(xoff, yoff, zoff, w, h, d, array,
								 validateObjectIsPrimitiveArray(array, true),
								 java.lang.reflect.Array.getLength(array));
	}

	static BitmapFactory.Options mBitmapOptions = new BitmapFactory.Options();
	static {
		mBitmapOptions.inScaled = false;
	}

	static public Allocation createTyped(RenderScript rs, Type type, MipmapControl mips, int usage) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "createTyped");
			rs.validate();
			if (type.getID(rs) == 0) {
				throw new RSInvalidStateException("Bad Type");
			}
			long id = rs.nAllocationCreateTyped(type.getID(rs), mips.mID, usage, 0);
			if (id == 0) {
				throw new RSRuntimeException("Allocation creation failed.");
			}
			return new Allocation(id, rs, type, false, usage, mips);
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	static public Allocation createTyped(RenderScript rs, Type type, int usage) {
		return createTyped(rs, type, MipmapControl.MIPMAP_NONE, usage);
	}

	static public Allocation createTyped(RenderScript rs, Type type) {
		return createTyped(rs, type, MipmapControl.MIPMAP_NONE, USAGE_SCRIPT);
	}

	static public Allocation createSized(RenderScript rs, Element e,
										 int count, int usage) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "createSized");
			rs.validate();
			Type.Builder b = new Type.Builder(rs, e);
			b.setX(count);
			Type t = b.create();

			long id = rs.nAllocationCreateTyped(t.getID(rs), MipmapControl.MIPMAP_NONE.mID, usage, 0);
			if (id == 0) {
				throw new RSRuntimeException("Allocation creation failed.");
			}
			return new Allocation(id, rs, t, true, usage, MipmapControl.MIPMAP_NONE);
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	static public Allocation createSized(RenderScript rs, Element e, int count) {
		return createSized(rs, e, count, USAGE_SCRIPT);
	}

	static Element elementFromBitmap(RenderScript rs, Bitmap b) {
		final Bitmap.Config bc = b.getConfig();
		if (bc == Bitmap.Config.ALPHA_8) {
			return Element.A_8(rs);
		}
		if (bc == Bitmap.Config.ARGB_4444) {
			return Element.RGBA_4444(rs);
		}
		if (bc == Bitmap.Config.ARGB_8888) {
			return Element.RGBA_8888(rs);
		}
		if (bc == Bitmap.Config.RGB_565) {
			return Element.RGB_565(rs);
		}
		throw new RSInvalidStateException("Bad bitmap type: " + bc);
	}

	static Type typeFromBitmap(RenderScript rs, Bitmap b,
									   MipmapControl mip) {
		Element e = elementFromBitmap(rs, b);
		Type.Builder tb = new Type.Builder(rs, e);
		tb.setX(b.getWidth());
		tb.setY(b.getHeight());
		tb.setMipmaps(mip == MipmapControl.MIPMAP_FULL);
		return tb.create();
	}

	static public Allocation createFromBitmap(RenderScript rs, Bitmap b,
											  MipmapControl mips,
											  int usage) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "createFromBitmap");
			rs.validate();

			if (b.getConfig() == null) {
				if ((usage & USAGE_SHARED) != 0) {
					throw new RSIllegalArgumentException("USAGE_SHARED cannot be used with a Bitmap that has a null config.");
				}
				Bitmap newBitmap = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888);
				Canvas c = new Canvas(newBitmap);
				c.drawBitmap(b, 0, 0, null);
				return createFromBitmap(rs, newBitmap, mips, usage);
			}

			Type t = typeFromBitmap(rs, b, mips);

			if (mips == MipmapControl.MIPMAP_NONE &&
				 t.getElement().isCompatible(Element.RGBA_8888(rs)) &&
				 usage == (USAGE_SHARED | USAGE_SCRIPT | USAGE_GRAPHICS_TEXTURE)) {
				long id = rs.nAllocationCreateBitmapBackedAllocation(t.getID(rs), mips.mID, b, usage);
				if (id == 0) {
					throw new RSRuntimeException("Load failed.");
				}

				Allocation alloc = new Allocation(id, rs, t, true, usage, mips);
				alloc.setBitmap(b);
				return alloc;
			}

			long id = rs.nAllocationCreateFromBitmap(t.getID(rs), mips.mID, b, usage);
			if (id == 0) {
				throw new RSRuntimeException("Load failed.");
			}
			return new Allocation(id, rs, t, true, usage, mips);
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	public ByteBuffer getByteBuffer() {
		if (mType.hasFaces()) {
			throw new RSInvalidStateException("Cubemap is not supported for getByteBuffer().");
		}
		if (mType.getYuv() == android.graphics.ImageFormat.NV21 ||
			mType.getYuv() == android.graphics.ImageFormat.YV12 ||
			mType.getYuv() == android.graphics.ImageFormat.YUV_420_888 ) {
			throw new RSInvalidStateException("YUV format is not supported for getByteBuffer().");
		}
		if (mByteBuffer == null || (mUsage & USAGE_IO_INPUT) != 0) {
			int xBytesSize = mType.getX() * mType.getElement().getBytesSize();
			long[] stride = new long[1];
			mByteBuffer = mRS.nAllocationGetByteBuffer(getID(mRS), stride, xBytesSize, mType.getY(), mType.getZ());
			mByteBufferStride = stride[0];
		}
		if ((mUsage & USAGE_IO_INPUT) != 0) {
			return mByteBuffer.asReadOnlyBuffer();
		}
		return mByteBuffer;
	}

	public static Allocation[] createAllocations(RenderScript rs, Type t, int usage, int numAlloc) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "createAllocations");
			rs.validate();
			if (t.getID(rs) == 0) {
				throw new RSInvalidStateException("Bad Type");
			}

			Allocation[] mAllocationArray = new Allocation[numAlloc];
			mAllocationArray[0] = createTyped(rs, t, usage);
			if ((usage & USAGE_IO_INPUT) != 0) {
				if (numAlloc > MAX_NUMBER_IO_INPUT_ALLOC) {
					mAllocationArray[0].destroy();
					throw new RSIllegalArgumentException("Exceeds the max number of Allocations allowed: " +
														 MAX_NUMBER_IO_INPUT_ALLOC);
				}
				mAllocationArray[0].setupBufferQueue(numAlloc);;
			}

			for (int i=1; i<numAlloc; i++) {
				mAllocationArray[i] = createFromAllocation(rs, mAllocationArray[0]);
			}
			return mAllocationArray;
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	static Allocation createFromAllocation(RenderScript rs, Allocation alloc) {
		try {
			Trace.traceBegin(RenderScript.TRACE_TAG, "createFromAllcation");
			rs.validate();
			if (alloc.getID(rs) == 0) {
				throw new RSInvalidStateException("Bad input Allocation");
			}

			Type type = alloc.getType();
			int usage = alloc.getUsage();
			MipmapControl mips = alloc.getMipmap();
			long id = rs.nAllocationCreateTyped(type.getID(rs), mips.mID, usage, 0);
			if (id == 0) {
				throw new RSRuntimeException("Allocation creation failed.");
			}
			Allocation outAlloc = new Allocation(id, rs, type, false, usage, mips);
			if ((usage & USAGE_IO_INPUT) != 0) {
				outAlloc.shareBufferQueue(alloc);
			}
			return outAlloc;
		} finally {
			Trace.traceEnd(RenderScript.TRACE_TAG);
		}
	}

	void setupBufferQueue(int numAlloc) {
		mRS.validate();
		if ((mUsage & USAGE_IO_INPUT) == 0) {
			throw new RSInvalidStateException("Allocation is not USAGE_IO_INPUT.");
		}
		mRS.nAllocationSetupBufferQueue(getID(mRS), numAlloc);
	}

	void shareBufferQueue(Allocation alloc) {
		mRS.validate();
		if ((mUsage & USAGE_IO_INPUT) == 0) {
			throw new RSInvalidStateException("Allocation is not USAGE_IO_INPUT.");
		}
		mGetSurfaceSurface = alloc.getSurface();
		mRS.nAllocationShareBufferQueue(getID(mRS), alloc.getID(mRS));
	}

	public long getStride() {
		if (mByteBufferStride == -1) {
			getByteBuffer();
		}
		return mByteBufferStride;
	}

	public long getTimeStamp() {
		return mTimeStamp;
	}

	public Surface getSurface() {
		if ((mUsage & USAGE_IO_INPUT) == 0) {
			throw new RSInvalidStateException("Allocation is not a surface texture.");
		}

		if (mGetSurfaceSurface == null) {
			mGetSurfaceSurface = mRS.nAllocationGetSurface(getID(mRS));
		}

		return mGetSurfaceSurface;
	}

	public void setSurface(Surface sur) {
		mRS.validate();
		if ((mUsage & USAGE_IO_OUTPUT) == 0) {
			throw new RSInvalidStateException("Allocation is not USAGE_IO_OUTPUT.");
		}

		mRS.nAllocationSetSurface(getID(mRS), sur);
	}

	static public Allocation createFromBitmap(RenderScript rs, Bitmap b) {
		if (rs.getApplicationContext().getApplicationInfo().targetSdkVersion >= 18) {
			return createFromBitmap(rs, b, MipmapControl.MIPMAP_NONE,
									USAGE_SHARED | USAGE_SCRIPT | USAGE_GRAPHICS_TEXTURE);
		}
		return createFromBitmap(rs, b, MipmapControl.MIPMAP_NONE,
								USAGE_GRAPHICS_TEXTURE);
	}

	static public Allocation createCubemapFromBitmap(RenderScript rs, Bitmap b,
													 MipmapControl mips,
													 int usage) {
		rs.validate();

		int height = b.getHeight();
		int width = b.getWidth();

		if (width % 6 != 0) {
			throw new RSIllegalArgumentException("Cubemap height must be multiple of 6");
		}
		if (width / 6 != height) {
			throw new RSIllegalArgumentException("Only square cube map faces supported");
		}
		boolean isPow2 = (height & (height - 1)) == 0;
		if (!isPow2) {
			throw new RSIllegalArgumentException("Only power of 2 cube faces supported");
		}

		Element e = elementFromBitmap(rs, b);
		Type.Builder tb = new Type.Builder(rs, e);
		tb.setX(height);
		tb.setY(height);
		tb.setFaces(true);
		tb.setMipmaps(mips == MipmapControl.MIPMAP_FULL);
		Type t = tb.create();

		long id = rs.nAllocationCubeCreateFromBitmap(t.getID(rs), mips.mID, b, usage);
		if(id == 0) {
			throw new RSRuntimeException("Load failed for bitmap " + b + " element " + e);
		}
		return new Allocation(id, rs, t, true, usage, mips);
	}

	static public Allocation createCubemapFromBitmap(RenderScript rs,
													 Bitmap b) {
		return createCubemapFromBitmap(rs, b, MipmapControl.MIPMAP_NONE,
									   USAGE_GRAPHICS_TEXTURE);
	}

	static public Allocation createCubemapFromCubeFaces(RenderScript rs,
														Bitmap xpos,
														Bitmap xneg,
														Bitmap ypos,
														Bitmap yneg,
														Bitmap zpos,
														Bitmap zneg,
														MipmapControl mips,
														int usage) {
		int height = xpos.getHeight();
		if (xpos.getWidth() != height ||
			xneg.getWidth() != height || xneg.getHeight() != height ||
			ypos.getWidth() != height || ypos.getHeight() != height ||
			yneg.getWidth() != height || yneg.getHeight() != height ||
			zpos.getWidth() != height || zpos.getHeight() != height ||
			zneg.getWidth() != height || zneg.getHeight() != height) {
			throw new RSIllegalArgumentException("Only square cube map faces supported");
		}
		boolean isPow2 = (height & (height - 1)) == 0;
		if (!isPow2) {
			throw new RSIllegalArgumentException("Only power of 2 cube faces supported");
		}

		Element e = elementFromBitmap(rs, xpos);
		Type.Builder tb = new Type.Builder(rs, e);
		tb.setX(height);
		tb.setY(height);
		tb.setFaces(true);
		tb.setMipmaps(mips == MipmapControl.MIPMAP_FULL);
		Type t = tb.create();
		Allocation cubemap = Allocation.createTyped(rs, t, mips, usage);

		AllocationAdapter adapter = AllocationAdapter.create2D(rs, cubemap);
		adapter.setFace(Type.CubemapFace.POSITIVE_X);
		adapter.copyFrom(xpos);
		adapter.setFace(Type.CubemapFace.NEGATIVE_X);
		adapter.copyFrom(xneg);
		adapter.setFace(Type.CubemapFace.POSITIVE_Y);
		adapter.copyFrom(ypos);
		adapter.setFace(Type.CubemapFace.NEGATIVE_Y);
		adapter.copyFrom(yneg);
		adapter.setFace(Type.CubemapFace.POSITIVE_Z);
		adapter.copyFrom(zpos);
		adapter.setFace(Type.CubemapFace.NEGATIVE_Z);
		adapter.copyFrom(zneg);

		return cubemap;
	}

	static public Allocation createCubemapFromCubeFaces(RenderScript rs,
														Bitmap xpos,
														Bitmap xneg,
														Bitmap ypos,
														Bitmap yneg,
														Bitmap zpos,
														Bitmap zneg) {
		return createCubemapFromCubeFaces(rs, xpos, xneg, ypos, yneg,
										  zpos, zneg, MipmapControl.MIPMAP_NONE,
										  USAGE_GRAPHICS_TEXTURE);
	}

	static public Allocation createFromBitmapResource(RenderScript rs,
													  Resources res,
													  int id,
													  MipmapControl mips,
													  int usage) {
		rs.validate();
		if ((usage & (USAGE_SHARED | USAGE_IO_INPUT | USAGE_IO_OUTPUT)) != 0) {
			throw new RSIllegalArgumentException("Unsupported usage specified.");
		}
		Bitmap b = BitmapFactory.decodeResource(res, id);
		Allocation alloc = createFromBitmap(rs, b, mips, usage);
		b.recycle();
		return alloc;
	}

	static public Allocation createFromBitmapResource(RenderScript rs,
													  Resources res,
													  int id) {
		if (rs.getApplicationContext().getApplicationInfo().targetSdkVersion >= 18) {
			return createFromBitmapResource(rs, res, id,
											MipmapControl.MIPMAP_NONE,
											USAGE_SCRIPT | USAGE_GRAPHICS_TEXTURE);
		}
		return createFromBitmapResource(rs, res, id,
										MipmapControl.MIPMAP_NONE,
										USAGE_GRAPHICS_TEXTURE);
	}

	static public Allocation createFromString(RenderScript rs,
											  String str,
											  int usage) {
		rs.validate();
		byte[] allocArray = null;
		try {
			allocArray = str.getBytes("UTF-8");
			Allocation alloc = Allocation.createSized(rs, Element.U8(rs), allocArray.length, usage);
			alloc.copyFrom(allocArray);
			return alloc;
		}
		catch (Exception e) {
			throw new RSRuntimeException("Could not convert string to utf-8.");
		}
	}

	public interface OnBufferAvailableListener {
		public void onBufferAvailable(Allocation a);
	}

	public void setOnBufferAvailableListener(OnBufferAvailableListener callback) {
		synchronized(mAllocationMap) {
			mAllocationMap.put(new Long(getID(mRS)), this);
			mBufferNotifier = callback;
		}
	}

	static void sendBufferNotification(long id) {
		synchronized(mAllocationMap) {
			Allocation a = mAllocationMap.get(new Long(id));

			if ((a != null) && (a.mBufferNotifier != null)) {
				a.mBufferNotifier.onBufferAvailable(a);
			}
		}
	}

	@Override
	public void destroy() {
		if((mUsage & USAGE_IO_OUTPUT) != 0) {
			setSurface(null);
		}

		if (mType != null && mOwningType) {
			mType.destroy();
		}

		super.destroy();
	}
}
