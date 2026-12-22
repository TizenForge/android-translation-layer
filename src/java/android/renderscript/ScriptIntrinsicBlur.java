package android.renderscript;

@Deprecated
public final class ScriptIntrinsicBlur extends ScriptIntrinsic {
	private final float[] mValues = new float[9];
	private Allocation mInput;

	private ScriptIntrinsicBlur(long id, RenderScript rs) {
		super(id, rs);
	}

	public static ScriptIntrinsicBlur create(RenderScript rs, Element e) {
		if ((!e.isCompatible(Element.U8_4(rs))) && (!e.isCompatible(Element.U8(rs)))) {
			throw new RSIllegalArgumentException("Unsupported element type.");
		}
		long id = rs.nScriptIntrinsicCreate(5, e.getID(rs));
		ScriptIntrinsicBlur sib = new ScriptIntrinsicBlur(id, rs);
		sib.setRadius(5.f);
		return sib;
	}

	public void setInput(Allocation ain) {
		if (ain.getType().getY() == 0) {
			throw new RSIllegalArgumentException("Input set to a 1D Allocation");
		}
		Element e = ain.getElement();
		if ((!e.isCompatible(Element.U8_4(mRS))) && (!e.isCompatible(Element.U8(mRS)))) {
			throw new RSIllegalArgumentException("Unsupported element type.");
		}
		mInput = ain;
		setVar(1, ain);
	}

	public void setRadius(float radius) {
		if (radius <= 0 || radius > 25) {
			throw new RSIllegalArgumentException("Radius out of range (0 < r <= 25).");
		}
		setVar(0, radius);
	}

	public void forEach(Allocation aout) {
		if (aout.getType().getY() == 0) {
			throw new RSIllegalArgumentException("Output is a 1D Allocation");
		}
		forEach(0, (Allocation) null, aout, null);
	}

	public void forEach(Allocation aout, Script.LaunchOptions opt) {
		if (aout.getType().getY() == 0) {
			throw new RSIllegalArgumentException("Output is a 1D Allocation");
		}
		forEach(0, (Allocation) null, aout, null, opt);
	}

	public Script.KernelID getKernelID() {
		return createKernelID(0, 2, null, null);
	}

	public Script.FieldID getFieldID_Input() {
		return createFieldID(1, null);
	}
}
