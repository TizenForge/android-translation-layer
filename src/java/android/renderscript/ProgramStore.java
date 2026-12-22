package android.renderscript;

import android.compat.annotation.UnsupportedAppUsage;
import android.os.Build;

@Deprecated
public class ProgramStore extends BaseObj {
	public enum DepthFunc {
		@UnsupportedAppUsage
		ALWAYS (0),
		@UnsupportedAppUsage
		LESS (1),
		LESS_OR_EQUAL (2),
		GREATER (3),
		GREATER_OR_EQUAL (4),
		EQUAL (5),
		NOT_EQUAL (6);

		int mID;
		DepthFunc(int id) {
			mID = id;
		}
	}

	public enum BlendSrcFunc {
		ZERO (0),
		@UnsupportedAppUsage
		ONE (1),
		DST_COLOR (2),
		ONE_MINUS_DST_COLOR (3),
		@UnsupportedAppUsage
		SRC_ALPHA (4),
		ONE_MINUS_SRC_ALPHA (5),
		DST_ALPHA (6),
		ONE_MINUS_DST_ALPHA (7),
		SRC_ALPHA_SATURATE (8);

		int mID;
		BlendSrcFunc(int id) {
			mID = id;
		}
	}

	public enum BlendDstFunc {
		@UnsupportedAppUsage
		ZERO (0),
		@UnsupportedAppUsage
		ONE (1),
		SRC_COLOR (2),
		ONE_MINUS_SRC_COLOR (3),
		SRC_ALPHA (4),
		@UnsupportedAppUsage
		ONE_MINUS_SRC_ALPHA (5),
		DST_ALPHA (6),
		ONE_MINUS_DST_ALPHA (7);

		int mID;
		BlendDstFunc(int id) {
			mID = id;
		}
	}

	DepthFunc mDepthFunc;
	boolean mDepthMask;
	boolean mColorMaskR;
	boolean mColorMaskG;
	boolean mColorMaskB;
	boolean mColorMaskA;
	BlendSrcFunc mBlendSrc;
	BlendDstFunc mBlendDst;
	boolean mDither;

	ProgramStore(long id, RenderScript rs) {
		super(id, rs);
	}

	public DepthFunc getDepthFunc() {
		return mDepthFunc;
	}

	public boolean isDepthMaskEnabled() {
		return mDepthMask;
	}

	public boolean isColorMaskRedEnabled() {
		return mColorMaskR;
	}

	public boolean isColorMaskGreenEnabled() {
		return mColorMaskG;
	}

	public boolean isColorMaskBlueEnabled() {
		return mColorMaskB;
	}

	public boolean isColorMaskAlphaEnabled() {
		return mColorMaskA;
	}

	public BlendSrcFunc getBlendSrcFunc() {
		return mBlendSrc;
	}

	public BlendDstFunc getBlendDstFunc() {
		return mBlendDst;
	}

	public boolean isDitherEnabled() {
		return mDither;
	}

	public static ProgramStore BLEND_NONE_DEPTH_TEST(RenderScript rs) {
		if(rs.mProgramStore_BLEND_NONE_DEPTH_TEST == null) {
			ProgramStore.Builder builder = new ProgramStore.Builder(rs);
			builder.setDepthFunc(ProgramStore.DepthFunc.LESS);
			builder.setBlendFunc(BlendSrcFunc.ONE, BlendDstFunc.ZERO);
			builder.setDitherEnabled(false);
			builder.setDepthMaskEnabled(true);
			rs.mProgramStore_BLEND_NONE_DEPTH_TEST = builder.create();
		}
		return rs.mProgramStore_BLEND_NONE_DEPTH_TEST;
	}
	public static ProgramStore BLEND_NONE_DEPTH_NONE(RenderScript rs) {
		if(rs.mProgramStore_BLEND_NONE_DEPTH_NO_DEPTH == null) {
			ProgramStore.Builder builder = new ProgramStore.Builder(rs);
			builder.setDepthFunc(ProgramStore.DepthFunc.ALWAYS);
			builder.setBlendFunc(BlendSrcFunc.ONE, BlendDstFunc.ZERO);
			builder.setDitherEnabled(false);
			builder.setDepthMaskEnabled(false);
			rs.mProgramStore_BLEND_NONE_DEPTH_NO_DEPTH = builder.create();
		}
		return rs.mProgramStore_BLEND_NONE_DEPTH_NO_DEPTH;
	}
	public static ProgramStore BLEND_ALPHA_DEPTH_TEST(RenderScript rs) {
		if(rs.mProgramStore_BLEND_ALPHA_DEPTH_TEST == null) {
			ProgramStore.Builder builder = new ProgramStore.Builder(rs);
			builder.setDepthFunc(ProgramStore.DepthFunc.LESS);
			builder.setBlendFunc(BlendSrcFunc.SRC_ALPHA, BlendDstFunc.ONE_MINUS_SRC_ALPHA);
			builder.setDitherEnabled(false);
			builder.setDepthMaskEnabled(true);
			rs.mProgramStore_BLEND_ALPHA_DEPTH_TEST = builder.create();
		}
		return rs.mProgramStore_BLEND_ALPHA_DEPTH_TEST;
	}
	@UnsupportedAppUsage(maxTargetSdk = Build.VERSION_CODES.R, trackingBug = 170729553)
	public static ProgramStore BLEND_ALPHA_DEPTH_NONE(RenderScript rs) {
		if(rs.mProgramStore_BLEND_ALPHA_DEPTH_NO_DEPTH == null) {
			ProgramStore.Builder builder = new ProgramStore.Builder(rs);
			builder.setDepthFunc(ProgramStore.DepthFunc.ALWAYS);
			builder.setBlendFunc(BlendSrcFunc.SRC_ALPHA, BlendDstFunc.ONE_MINUS_SRC_ALPHA);
			builder.setDitherEnabled(false);
			builder.setDepthMaskEnabled(false);
			rs.mProgramStore_BLEND_ALPHA_DEPTH_NO_DEPTH = builder.create();
		}
		return rs.mProgramStore_BLEND_ALPHA_DEPTH_NO_DEPTH;
	}

	public static class Builder {
		RenderScript mRS;
		DepthFunc mDepthFunc;
		boolean mDepthMask;
		boolean mColorMaskR;
		boolean mColorMaskG;
		boolean mColorMaskB;
		boolean mColorMaskA;
		BlendSrcFunc mBlendSrc;
		BlendDstFunc mBlendDst;
		boolean mDither;

		@UnsupportedAppUsage
		public Builder(RenderScript rs) {
			mRS = rs;
			mDepthFunc = DepthFunc.ALWAYS;
			mDepthMask = false;
			mColorMaskR = true;
			mColorMaskG = true;
			mColorMaskB = true;
			mColorMaskA = true;
			mBlendSrc = BlendSrcFunc.ONE;
			mBlendDst = BlendDstFunc.ZERO;
		}

		@UnsupportedAppUsage
		public Builder setDepthFunc(DepthFunc func) {
			mDepthFunc = func;
			return this;
		}

		@UnsupportedAppUsage
		public Builder setDepthMaskEnabled(boolean enable) {
			mDepthMask = enable;
			return this;
		}

		public Builder setColorMaskEnabled(boolean r, boolean g, boolean b, boolean a) {
			mColorMaskR = r;
			mColorMaskG = g;
			mColorMaskB = b;
			mColorMaskA = a;
			return this;
		}

		@UnsupportedAppUsage
		public Builder setBlendFunc(BlendSrcFunc src, BlendDstFunc dst) {
			mBlendSrc = src;
			mBlendDst = dst;
			return this;
		}

		@UnsupportedAppUsage
		public Builder setDitherEnabled(boolean enable) {
			mDither = enable;
			return this;
		}

		@UnsupportedAppUsage
		public ProgramStore create() {
			mRS.validate();
			long id = mRS.nProgramStoreCreate(mColorMaskR, mColorMaskG, mColorMaskB, mColorMaskA,
											 mDepthMask, mDither,
											 mBlendSrc.mID, mBlendDst.mID, mDepthFunc.mID);
			ProgramStore programStore = new ProgramStore(id, mRS);
			programStore.mDepthFunc = mDepthFunc;
			programStore.mDepthMask = mDepthMask;
			programStore.mColorMaskR = mColorMaskR;
			programStore.mColorMaskG = mColorMaskG;
			programStore.mColorMaskB = mColorMaskB;
			programStore.mColorMaskA = mColorMaskA;
			programStore.mBlendSrc = mBlendSrc;
			programStore.mBlendDst = mBlendDst;
			programStore.mDither = mDither;
			return programStore;
		}
	}
}
