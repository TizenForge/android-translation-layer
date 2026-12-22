package android.renderscript;

@Deprecated
public class Float3 {
	public float x;
	public float y;
	public float z;

	public Float3() {
	}
	public Float3(Float3 data) {
		this.x = data.x;
		this.y = data.y;
		this.z = data.z;
	}

	public Float3(float x, float y, float z) {
		this.x = x;
		this.y = y;
		this.z = z;
	}

	public static Float3 add(Float3 a, Float3 b) {
		Float3 res = new Float3();
		res.x = a.x + b.x;
		res.y = a.y + b.y;
		res.z = a.z + b.z;

		return res;
	}

	public void add(Float3 value) {
		x += value.x;
		y += value.y;
		z += value.z;
	}

	public void add(float value) {
		x += value;
		y += value;
		z += value;
	}

	public static Float3 add(Float3 a, float b) {
		Float3 res = new Float3();
		res.x = a.x + b;
		res.y = a.y + b;
		res.z = a.z + b;

		return res;
	}

	public void sub(Float3 value) {
		x -= value.x;
		y -= value.y;
		z -= value.z;
	}

	public static Float3 sub(Float3 a, Float3 b) {
		Float3 res = new Float3();
		res.x = a.x - b.x;
		res.y = a.y - b.y;
		res.z = a.z - b.z;

		return res;
	}

	public void sub(float value) {
		x -= value;
		y -= value;
		z -= value;
	}

	public static Float3 sub(Float3 a, float b) {
		Float3 res = new Float3();
		res.x = a.x - b;
		res.y = a.y - b;
		res.z = a.z - b;

		return res;
	}

	public void mul(Float3 value) {
		x *= value.x;
		y *= value.y;
		z *= value.z;
	}

	public static Float3 mul(Float3 a, Float3 b) {
		Float3 res = new Float3();
		res.x = a.x * b.x;
		res.y = a.y * b.y;
		res.z = a.z * b.z;

		return res;
	}

	public void mul(float value) {
		x *= value;
		y *= value;
		z *= value;
	}

	public static Float3 mul(Float3 a, float b) {
		Float3 res = new Float3();
		res.x = a.x * b;
		res.y = a.y * b;
		res.z = a.z * b;

		return res;
	}

	public void div(Float3 value) {
		x /= value.x;
		y /= value.y;
		z /= value.z;
	}

	public static Float3 div(Float3 a, Float3 b) {
		Float3 res = new Float3();
		res.x = a.x / b.x;
		res.y = a.y / b.y;
		res.z = a.z / b.z;

		return res;
	}

	public void div(float value) {
		x /= value;
		y /= value;
		z /= value;
	}

	public static Float3 div(Float3 a, float b) {
		Float3 res = new Float3();
		res.x = a.x / b;
		res.y = a.y / b;
		res.z = a.z / b;

		return res;
	}

	public Float dotProduct(Float3 a) {
		return new Float((x * a.x) + (y * a.y) + (z * a.z));
	}

	public static Float dotProduct(Float3 a, Float3 b) {
		return new Float((b.x * a.x) + (b.y * a.y) + (b.z * a.z));
	}

	public void addMultiple(Float3 a, float factor) {
		x += a.x * factor;
		y += a.y * factor;
		z += a.z * factor;
	}

	public void set(Float3 a) {
		this.x = a.x;
		this.y = a.y;
		this.z = a.z;
	}

	public void negate() {
		x = -x;
		y = -y;
		z = -z;
	}

	public int length() {
		return 3;
	}

	public Float elementSum() {
		return new Float(x + y + z);
	}

	public float get(int i) {
		switch (i) {
		case 0:
			return x;
		case 1:
			return y;
		case 2:
			return z;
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
		case 2:
			z = value;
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
		case 2:
			z += value;
			return;
		default:
			throw new IndexOutOfBoundsException("Index: i");
		}
	}

	public void setValues(float x, float y, float z) {
		this.x = x;
		this.y = y;
		this.z = z;
	}

	public void copyTo(float[] data, int offset) {
		data[offset] = x;
		data[offset + 1] = y;
		data[offset + 2] = z;
	}
}
