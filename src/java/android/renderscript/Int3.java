package android.renderscript;

@Deprecated
public class Int3 {
	public int x;
	public int y;
	public int z;

	public Int3() {
	}

	public Int3(int i) {
		this.x = this.y = this.z = i;
	}

	public Int3(int x, int y, int z) {
		this.x = x;
		this.y = y;
		this.z = z;
	}

	public Int3(Int3 source) {
		this.x = source.x;
		this.y = source.y;
		this.z = source.z;
	}

	public void add(Int3 a) {
		this.x += a.x;
		this.y += a.y;
		this.z += a.z;
	}

	public static Int3 add(Int3 a, Int3 b) {
		Int3 result = new Int3();
		result.x = a.x + b.x;
		result.y = a.y + b.y;
		result.z = a.z + b.z;

		return result;
	}

	public void add(int value) {
		x += value;
		y += value;
		z += value;
	}

	public static Int3 add(Int3 a, int b) {
		Int3 result = new Int3();
		result.x = a.x + b;
		result.y = a.y + b;
		result.z = a.z + b;

		return result;
	}

	public void sub(Int3 a) {
		this.x -= a.x;
		this.y -= a.y;
		this.z -= a.z;
	}

	public static Int3 sub(Int3 a, Int3 b) {
		Int3 result = new Int3();
		result.x = a.x - b.x;
		result.y = a.y - b.y;
		result.z = a.z - b.z;

		return result;
	}

	public void sub(int value) {
		x -= value;
		y -= value;
		z -= value;
	}

	public static Int3 sub(Int3 a, int b) {
		Int3 result = new Int3();
		result.x = a.x - b;
		result.y = a.y - b;
		result.z = a.z - b;

		return result;
	}

	public void mul(Int3 a) {
		this.x *= a.x;
		this.y *= a.y;
		this.z *= a.z;
	}

	public static Int3 mul(Int3 a, Int3 b) {
		Int3 result = new Int3();
		result.x = a.x * b.x;
		result.y = a.y * b.y;
		result.z = a.z * b.z;

		return result;
	}

	public void mul(int value) {
		x *= value;
		y *= value;
		z *= value;
	}

	public static Int3 mul(Int3 a, int b) {
		Int3 result = new Int3();
		result.x = a.x * b;
		result.y = a.y * b;
		result.z = a.z * b;

		return result;
	}

	public void div(Int3 a) {
		this.x /= a.x;
		this.y /= a.y;
		this.z /= a.z;
	}

	public static Int3 div(Int3 a, Int3 b) {
		Int3 result = new Int3();
		result.x = a.x / b.x;
		result.y = a.y / b.y;
		result.z = a.z / b.z;

		return result;
	}

	public void div(int value) {
		x /= value;
		y /= value;
		z /= value;
	}

	public static Int3 div(Int3 a, int b) {
		Int3 result = new Int3();
		result.x = a.x / b;
		result.y = a.y / b;
		result.z = a.z / b;

		return result;
	}

	public void mod(Int3 a) {
		this.x %= a.x;
		this.y %= a.y;
		this.z %= a.z;
	}

	public static Int3 mod(Int3 a, Int3 b) {
		Int3 result = new Int3();
		result.x = a.x % b.x;
		result.y = a.y % b.y;
		result.z = a.z % b.z;

		return result;
	}

	public void mod(int value) {
		x %= value;
		y %= value;
		z %= value;
	}

	public static Int3 mod(Int3 a, int b) {
		Int3 result = new Int3();
		result.x = a.x % b;
		result.y = a.y % b;
		result.z = a.z % b;

		return result;
	}

	public int length() {
		return 3;
	}

	public void negate() {
		this.x = -x;
		this.y = -y;
		this.z = -z;
	}

	public int dotProduct(Int3 a) {
		return (int)((x * a.x) + (y * a.y) + (z * a.z));
	}

	public static int dotProduct(Int3 a, Int3 b) {
		return (int)((b.x * a.x) + (b.y * a.y) + (b.z * a.z));
	}

	public void addMultiple(Int3 a, int factor) {
		x += a.x * factor;
		y += a.y * factor;
		z += a.z * factor;
	}

	public void set(Int3 a) {
		this.x = a.x;
		this.y = a.y;
		this.z = a.z;
	}

	public void setValues(int a, int b, int c) {
		this.x = a;
		this.y = b;
		this.z = c;
	}

	public int elementSum() {
		return (int)(x + y + z);
	}

	public int get(int i) {
		switch (i) {
		case 0:
			return (int)(x);
		case 1:
			return (int)(y);
		case 2:
			return (int)(z);
		default:
			throw new IndexOutOfBoundsException("Index: i");
		}
	}

	public void setAt(int i, int value) {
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

	public void addAt(int i, int value) {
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

	public void copyTo(int[] data, int offset) {
		data[offset] = (int)(x);
		data[offset + 1] = (int)(y);
		data[offset + 2] = (int)(z);
	}
}
