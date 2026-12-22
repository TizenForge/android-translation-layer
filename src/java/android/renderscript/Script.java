package android.renderscript;

import android.compat.annotation.UnsupportedAppUsage;
import android.util.SparseArray;

@Deprecated
public class Script extends BaseObj {
	public static final class KernelID extends BaseObj {
		Script mScript;
		int mSlot;
		int mSig;
		KernelID(long id, RenderScript rs, Script s, int slot, int sig) {
			super(id, rs);
			mScript = s;
			mSlot = slot;
			mSig = sig;
		}
	}

	private final SparseArray<KernelID> mKIDs = new SparseArray<KernelID>();
	protected KernelID createKernelID(int slot, int sig, Element ein,
									  Element eout) {
		KernelID k = mKIDs.get(slot);
		if (k != null) {
			return k;
		}

		long id = mRS.nScriptKernelIDCreate(getID(mRS), slot, sig);
		if (id == 0) {
			throw new RSDriverException("Failed to create KernelID");
		}

		k = new KernelID(id, mRS, this, slot, sig);
		mKIDs.put(slot, k);
		return k;
	}

	public static final class InvokeID extends BaseObj {
		Script mScript;
		int mSlot;
		InvokeID(long id, RenderScript rs, Script s, int slot) {
			super(id, rs);
			mScript = s;
			mSlot = slot;
		}
	}

	private final SparseArray<InvokeID> mIIDs = new SparseArray<InvokeID>();
	protected InvokeID createInvokeID(int slot) {
		InvokeID i = mIIDs.get(slot);
		if (i != null) {
			return i;
		}

		long id = mRS.nScriptInvokeIDCreate(getID(mRS), slot);
		if (id == 0) {
			throw new RSDriverException("Failed to create KernelID");
		}

		i = new InvokeID(id, mRS, this, slot);
		mIIDs.put(slot, i);
		return i;
	}

	public static final class FieldID extends BaseObj {
		Script mScript;
		int mSlot;
		FieldID(long id, RenderScript rs, Script s, int slot) {
			super(id, rs);
			mScript = s;
			mSlot = slot;
		}
	}

	private final SparseArray<FieldID> mFIDs = new SparseArray();
	protected FieldID createFieldID(int slot, Element e) {
		FieldID f = mFIDs.get(slot);
		if (f != null) {
			return f;
		}

		long id = mRS.nScriptFieldIDCreate(getID(mRS), slot);
		if (id == 0) {
			throw new RSDriverException("Failed to create FieldID");
		}

		f = new FieldID(id, mRS, this, slot);
		mFIDs.put(slot, f);
		return f;
	}

	protected void invoke(int slot) {
		mRS.nScriptInvoke(getID(mRS), slot);
	}

	protected void invoke(int slot, FieldPacker v) {
		if (v != null) {
			mRS.nScriptInvokeV(getID(mRS), slot, v.getData());
		} else {
			mRS.nScriptInvoke(getID(mRS), slot);
		}
	}

	protected void forEach(int slot, Allocation ain, Allocation aout,
						   FieldPacker v) {
		forEach(slot, ain, aout, v, null);
	}

	protected void forEach(int slot, Allocation ain, Allocation aout,
						   FieldPacker v, LaunchOptions sc) {
		mRS.validate();
		mRS.validateObject(ain);
		mRS.validateObject(aout);

		if (ain == null && aout == null && sc == null) {
			throw new RSIllegalArgumentException(
				"At least one of input allocation, output allocation, or LaunchOptions is required to be non-null.");
		}

		long[] in_ids = null;
		if (ain != null) {
			in_ids    = mInIdsBuffer;
			in_ids[0] = ain.getID(mRS);
		}

		long out_id = 0;
		if (aout != null) {
			out_id = aout.getID(mRS);
		}

		byte[] params = null;
		if (v != null) {
			params = v.getData();
		}

		int[] limits = null;
		if (sc != null) {
			limits = new int[6];

			limits[0] = sc.xstart;
			limits[1] = sc.xend;
			limits[2] = sc.ystart;
			limits[3] = sc.yend;
			limits[4] = sc.zstart;
			limits[5] = sc.zend;
		}

		mRS.nScriptForEach(getID(mRS), slot, in_ids, out_id, params, limits);
	}

	protected void forEach(int slot, Allocation[] ains, Allocation aout,
						   FieldPacker v) {
		forEach(slot, ains, aout, v, null);
	}

	protected void forEach(int slot, Allocation[] ains, Allocation aout,
						   FieldPacker v, LaunchOptions sc) {
		mRS.validate();
		if (ains != null) {
			for (Allocation ain : ains) {
				mRS.validateObject(ain);
			}
		}
		mRS.validateObject(aout);

		if (ains == null && aout == null) {
			throw new RSIllegalArgumentException(
				"At least one of ain or aout is required to be non-null.");
		}

		long[] in_ids;
		if (ains != null) {
			in_ids = new long[ains.length];
			for (int index = 0; index < ains.length; ++index) {
				in_ids[index] = ains[index].getID(mRS);
			}
		} else {
			in_ids = null;
		}

		long out_id = 0;
		if (aout != null) {
			out_id = aout.getID(mRS);
		}

		byte[] params = null;
		if (v != null) {
			params = v.getData();
		}

		int[] limits = null;
		if (sc != null) {
			limits = new int[6];

			limits[0] = sc.xstart;
			limits[1] = sc.xend;
			limits[2] = sc.ystart;
			limits[3] = sc.yend;
			limits[4] = sc.zstart;
			limits[5] = sc.zend;
		}

		mRS.nScriptForEach(getID(mRS), slot, in_ids, out_id, params, limits);
	}

	protected void reduce(int slot, Allocation[] ains, Allocation aout, LaunchOptions sc) {
		mRS.validate();
		if (ains == null || ains.length < 1) {
			throw new RSIllegalArgumentException(
				"At least one input is required.");
		}
		if (aout == null) {
			throw new RSIllegalArgumentException(
				"aout is required to be non-null.");
		}
		for (Allocation ain : ains) {
			mRS.validateObject(ain);
		}

		long[] in_ids = new long[ains.length];
		for (int index = 0; index < ains.length; ++index) {
			in_ids[index] = ains[index].getID(mRS);
		}
		long out_id = aout.getID(mRS);

		int[] limits = null;
		if (sc != null) {
			limits = new int[6];

			limits[0] = sc.xstart;
			limits[1] = sc.xend;
			limits[2] = sc.ystart;
			limits[3] = sc.yend;
			limits[4] = sc.zstart;
			limits[5] = sc.zend;
		}

		mRS.nScriptReduce(getID(mRS), slot, in_ids, out_id, limits);
	}

	long[] mInIdsBuffer;

	Script(long id, RenderScript rs) {
		super(id, rs);

		mInIdsBuffer = new long[1];

		guard.open("destroy");
	}

	public void bindAllocation(Allocation va, int slot) {
		mRS.validate();
		mRS.validateObject(va);
		if (va != null) {
			android.content.Context context = mRS.getApplicationContext();

			if (context.getApplicationInfo().targetSdkVersion >= 20) {
				final Type t = va.mType;
				if (t.hasMipmaps() || t.hasFaces() || (t.getY() != 0) ||
					(t.getZ() != 0)) {
					throw new RSIllegalArgumentException(
						"API 20+ only allows simple 1D allocations to be " +
						"used with bind.");
				}
			}
			mRS.nScriptBindAllocation(getID(mRS), va.getID(mRS), slot);
		} else {
			mRS.nScriptBindAllocation(getID(mRS), 0, slot);
		}
	}

	public void setVar(int index, float v) {
		mRS.nScriptSetVarF(getID(mRS), index, v);
	}
	public float getVarF(int index) {
		return mRS.nScriptGetVarF(getID(mRS), index);
	}

	public void setVar(int index, double v) {
		mRS.nScriptSetVarD(getID(mRS), index, v);
	}
	public double getVarD(int index) {
		return mRS.nScriptGetVarD(getID(mRS), index);
	}

	public void setVar(int index, int v) {
		mRS.nScriptSetVarI(getID(mRS), index, v);
	}
	public int getVarI(int index) {
		return mRS.nScriptGetVarI(getID(mRS), index);
	}

	public void setVar(int index, long v) {
		mRS.nScriptSetVarJ(getID(mRS), index, v);
	}
	public long getVarJ(int index) {
		return mRS.nScriptGetVarJ(getID(mRS), index);
	}

	public void setVar(int index, boolean v) {
		mRS.nScriptSetVarI(getID(mRS), index, v ? 1 : 0);
	}
	public boolean getVarB(int index) {
		return mRS.nScriptGetVarI(getID(mRS), index) > 0 ? true : false;
	}

	public void setVar(int index, BaseObj o) {
		mRS.validate();
		mRS.validateObject(o);
		mRS.nScriptSetVarObj(getID(mRS), index, (o == null) ? 0 : o.getID(mRS));
	}

	public void setVar(int index, FieldPacker v) {
		mRS.nScriptSetVarV(getID(mRS), index, v.getData());
	}

	public void setVar(int index, FieldPacker v, Element e, int[] dims) {
		mRS.nScriptSetVarVE(getID(mRS), index, v.getData(), e.getID(mRS), dims);
	}

	public void getVarV(int index, FieldPacker v) {
		mRS.nScriptGetVarV(getID(mRS), index, v.getData());
	}

	public void setTimeZone(String timeZone) {
		mRS.validate();
		try {
			mRS.nScriptSetTimeZone(getID(mRS), timeZone.getBytes("UTF-8"));
		} catch (java.io.UnsupportedEncodingException e) {
			throw new RuntimeException(e);
		}
	}

	public static class Builder {
		@UnsupportedAppUsage
		RenderScript mRS;

		@UnsupportedAppUsage
		Builder(RenderScript rs) {
			mRS = rs;
		}
	}

	public static class FieldBase {
		protected Element mElement;
		protected Allocation mAllocation;

		protected void init(RenderScript rs, int dimx) {
			mAllocation = Allocation.createSized(rs, mElement, dimx,
												 Allocation.USAGE_SCRIPT);
		}

		protected void init(RenderScript rs, int dimx, int usages) {
			mAllocation =
				Allocation.createSized(rs, mElement, dimx,
									   Allocation.USAGE_SCRIPT | usages);
		}

		protected FieldBase() {
		}

		public Element getElement() {
			return mElement;
		}

		public Type getType() {
			return mAllocation.getType();
		}

		public Allocation getAllocation() {
			return mAllocation;
		}

		public void updateAllocation() {
		}
	}

	public static final class LaunchOptions {
		private int xstart = 0;
		private int ystart = 0;
		private int xend = 0;
		private int yend = 0;
		private int zstart = 0;
		private int zend = 0;
		private int strategy;

		public LaunchOptions setX(int xstartArg, int xendArg) {
			if (xstartArg < 0 || xendArg <= xstartArg) {
				throw new RSIllegalArgumentException("Invalid dimensions");
			}
			xstart = xstartArg;
			xend = xendArg;
			return this;
		}

		public LaunchOptions setY(int ystartArg, int yendArg) {
			if (ystartArg < 0 || yendArg <= ystartArg) {
				throw new RSIllegalArgumentException("Invalid dimensions");
			}
			ystart = ystartArg;
			yend = yendArg;
			return this;
		}

		public LaunchOptions setZ(int zstartArg, int zendArg) {
			if (zstartArg < 0 || zendArg <= zstartArg) {
				throw new RSIllegalArgumentException("Invalid dimensions");
			}
			zstart = zstartArg;
			zend = zendArg;
			return this;
		}

		public int getXStart() {
			return xstart;
		}
		public int getXEnd() {
			return xend;
		}
		public int getYStart() {
			return ystart;
		}
		public int getYEnd() {
			return yend;
		}
		public int getZStart() {
			return zstart;
		}
		public int getZEnd() {
			return zend;
		}
	}
}
