package android.renderscript;

import android.compat.annotation.UnsupportedAppUsage;

@Deprecated
public class ProgramRaster extends BaseObj {
	public enum CullMode {
		BACK (0),
		FRONT (1),
		NONE (2);

		int mID;
		CullMode(int id) {
			mID = id;
		}
	}

	boolean mPointSprite;
	CullMode mCullMode;

	ProgramRaster(long id, RenderScript rs) {
		super(id, rs);

		mPointSprite = false;
		mCullMode = CullMode.BACK;
	}

	public boolean isPointSpriteEnabled() {
		return mPointSprite;
	}

	public CullMode getCullMode() {
		return mCullMode;
	}

	public static ProgramRaster CULL_BACK(RenderScript rs) {
		if(rs.mProgramRaster_CULL_BACK == null) {
			ProgramRaster.Builder builder = new ProgramRaster.Builder(rs);
			builder.setCullMode(CullMode.BACK);
			rs.mProgramRaster_CULL_BACK = builder.create();
		}
		return rs.mProgramRaster_CULL_BACK;
	}

	public static ProgramRaster CULL_FRONT(RenderScript rs) {
		if(rs.mProgramRaster_CULL_FRONT == null) {
			ProgramRaster.Builder builder = new ProgramRaster.Builder(rs);
			builder.setCullMode(CullMode.FRONT);
			rs.mProgramRaster_CULL_FRONT = builder.create();
		}
		return rs.mProgramRaster_CULL_FRONT;
	}

	public static ProgramRaster CULL_NONE(RenderScript rs) {
		if(rs.mProgramRaster_CULL_NONE == null) {
			ProgramRaster.Builder builder = new ProgramRaster.Builder(rs);
			builder.setCullMode(CullMode.NONE);
			rs.mProgramRaster_CULL_NONE = builder.create();
		}
		return rs.mProgramRaster_CULL_NONE;
	}

	public static class Builder {
		RenderScript mRS;
		boolean mPointSprite;
		CullMode mCullMode;

		@UnsupportedAppUsage
		public Builder(RenderScript rs) {
			mRS = rs;
			mPointSprite = false;
			mCullMode = CullMode.BACK;
		}

		@UnsupportedAppUsage
		public Builder setPointSpriteEnabled(boolean enable) {
			mPointSprite = enable;
			return this;
		}

		public Builder setCullMode(CullMode m) {
			mCullMode = m;
			return this;
		}

		@UnsupportedAppUsage
		public ProgramRaster create() {
			mRS.validate();
			long id = mRS.nProgramRasterCreate(mPointSprite, mCullMode.mID);
			ProgramRaster programRaster = new ProgramRaster(id, mRS);
			programRaster.mPointSprite = mPointSprite;
			programRaster.mCullMode = mCullMode;
			return programRaster;
		}
	}
}
