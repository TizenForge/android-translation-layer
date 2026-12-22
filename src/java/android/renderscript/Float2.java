package android.renderscript;

@Deprecated
public  class Float2 {
	public float x;
	public float y;

	public Float2() {
	}
	public Float2(Float2 data) {
		this.x = data.x;
		this.y = data.y;
	}

	public Float2(float x, float y) {
		this.x = x;
		this.y = y;
	}

	public static Float2 add(Float2 a, Float2 b) {
		Float2 res = new Float2();
		res.x = a.x + b.x;
		res.y = a.y + b.y;

		return res;
	}

	public void add(Float2 value) {
		x += value.x;
		y += value.y;
	}

	public void add(float value) {
		x += value;
		y += value;
	}

	public static Float2 add(Float2 a, float b) {
		Float2 res = new Float2();
		res.x = a.x + b;
		res.y = a.y + b;

		return res;
	}

	public void sub(Float2 value) {
		x -= value.x;
		y -= value.y;
	}

	public static Float2 sub(Float2 a, Float2 b) {
		Float2 res = new Float2();
		res.x = a.x - b.x;
		res.y = a.y - b.y;

		return res;
	}

	public void sub(float value) {
		x -= value;
		y -= value;
	}

	public static Float2 sub(Float2 a, float b) {
		Float2 res = new Float2();
		res.x = a.x - b;
		res.y = a.y - b;

		return res;
	}

	public void mul(Float2 value) {
		x *= value.x;
		y *= value.y;
	}

	public static Float2 mul(Float2 a, Float2 b) {
		Float2 res = new Float2();
		res.x = a.x * b.x;
		res.y = a.y * b.y;

		return res;
	}

	public void mul(float value) {
		x *= value;
		y *= value;
	}

	public static Float2 mul(Float2 a, float b) {
		Float2 res = new Float2();
		res.x = a.x * b;
		res.y = a.y * b;

		return res;
	}

	public void div(Float2 value) {
		x /= value.x;
		y /= value.y;
	}

	public static Float2 div(Float2 a, Float2 b) {
		Float2 res = new Float2();
		res.x = a.x / b.x;
		res.y = a.y / b.y;

		return res;
	}

	public void div(float value) {
		x /= value;
		y /= value;
	}

	public static Float2 div(Float2 a, float b) {
		Float2 res = new Float2();
		res.x = a.x / b;
		res.y = a.y / b;

		return res;
	}

	public float dotProduct(Float2 a) {
		return (x * a.x) + (y * a.y);
	}

	public static float dotProduct(Float2 a, Float2 b) {
		return (b.x * a.x) + (b.y * a.y);
	}

	public void addMultiple(Float2 a, float factor) {
		x += a.x * factor;
		y += a.y * factor;
	}

	public void set(Float2 a) {
		this.x = a.x;
		this.y = a.y;
	}

	public void negate() {
		x = -x;
		y = -y;
	}

	public int length() {
		return 2;
	}

	public float elementSum() {
		return x + y;
	}

	public float get(int i) {
		switch (i) {
		case 0:
			return x;
		case 1:
			return y;
		default:
			throw new IndexOutOfBoundsException("Index: i");
		}
	}

	public void setAt(int i, float value) {
		switch (i) {
		case 0:
			x = value;
			return;
		case 1:
			y = value;
			return;
		default:
			throw new IndexOutOfBoundsException("Index: i");
		}
	}

	public void addAt(int i, float value) {
		switch (i) {
		case 0:
			x += value;
			return;
		case 1:
			y += value;
			return;
		default:
			throw new IndexOutOfBoundsException("Index: i");
		}
	}

	public void setValues(float x, float y) {
		this.x = x;
		this.y = y;
	}

	public void copyTo(float[] data, int offset) {
		data[offset] = x;
		data[offset + 1] = y;
	}
}
