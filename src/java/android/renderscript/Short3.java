package android.renderscript;

@Deprecated
public class Short3 {
	public short x;
	public short y;
	public short z;

	public Short3() {
	}

	public Short3(short i) {
		this.x = this.y = this.z = i;
	}

	public Short3(short x, short y, short z) {
		this.x = x;
		this.y = y;
		this.z = z;
	}

	public Short3(Short3 source) {
		this.x = source.x;
		this.y = source.y;
		this.z = source.z;
	}

	public void add(Short3 a) {
		this.x += a.x;
		this.y += a.y;
		this.z += a.z;
	}

	public static Short3 add(Short3 a, Short3 b) {
		Short3 result = new Short3();
		result.x = (short)(a.x + b.x);
		result.y = (short)(a.y + b.y);
		result.z = (short)(a.z + b.z);

		return result;
	}

	public void add(short value) {
		x += value;
		y += value;
		z += value;
	}

	public static Short3 add(Short3 a, short b) {
		Short3 result = new Short3();
		result.x = (short)(a.x + b);
		result.y = (short)(a.y + b);
		result.z = (short)(a.z + b);

		return result;
	}

	public void sub(Short3 a) {
		this.x -= a.x;
		this.y -= a.y;
		this.z -= a.z;
	}

	public static Short3 sub(Short3 a, Short3 b) {
		Short3 result = new Short3();
		result.x = (short)(a.x - b.x);
		result.y = (short)(a.y - b.y);
		result.z = (short)(a.z - b.z);

		return result;
	}

	public void sub(short value) {
		x -= value;
		y -= value;
		z -= value;
	}

	public static Short3 sub(Short3 a, short b) {
		Short3 result = new Short3();
		result.x = (short)(a.x - b);
		result.y = (short)(a.y - b);
		result.z = (short)(a.z - b);

		return result;
	}

	public void mul(Short3 a) {
		this.x *= a.x;
		this.y *= a.y;
		this.z *= a.z;
	}

	public static Short3 mul(Short3 a, Short3 b) {
		Short3 result = new Short3();
		result.x = (short)(a.x * b.x);
		result.y = (short)(a.y * b.y);
		result.z = (short)(a.z * b.z);

		return result;
	}

	public void mul(short value) {
		x *= value;
		y *= value;
		z *= value;
	}

	public static Short3 mul(Short3 a, short b) {
		Short3 result = new Short3();
		result.x = (short)(a.x * b);
		result.y = (short)(a.y * b);
		result.z = (short)(a.z * b);

		return result;
	}

	public void div(Short3 a) {
		this.x /= a.x;
		this.y /= a.y;
		this.z /= a.z;
	}

	public static Short3 div(Short3 a, Short3 b) {
		Short3 result = new Short3();
		result.x = (short)(a.x / b.x);
		result.y = (short)(a.y / b.y);
		result.z = (short)(a.z / b.z);

		return result;
	}

	public void div(short value) {
		x /= value;
		y /= value;
		z /= value;
	}

	public static Short3 div(Short3 a, short b) {
		Short3 result = new Short3();
		result.x = (short)(a.x / b);
		result.y = (short)(a.y / b);
		result.z = (short)(a.z / b);

		return result;
	}

	public void mod(Short3 a) {
		this.x %= a.x;
		this.y %= a.y;
		this.z %= a.z;
	}

	public static Short3 mod(Short3 a, Short3 b) {
		Short3 result = new Short3();
		result.x = (short)(a.x % b.x);
		result.y = (short)(a.y % b.y);
		result.z = (short)(a.z % b.z);

		return result;
	}

	public void mod(short value) {
		x %= value;
		y %= value;
		z %= value;
	}

	public static Short3 mod(Short3 a, short b) {
		Short3 result = new Short3();
		result.x = (short)(a.x % b);
		result.y = (short)(a.y % b);
		result.z = (short)(a.z % b);

		return result;
	}

	public short length() {
		return 3;
	}

	public void negate() {
		this.x = (short)(-x);
		this.y = (short)(-y);
		this.z = (short)(-z);
	}

	public short dotProduct(Short3 a) {
		return (short)((x * a.x) + (y * a.y) + (z * a.z));
	}

	public static short dotProduct(Short3 a, Short3 b) {
		return (short)((b.x * a.x) + (b.y * a.y) + (b.z * a.z));
	}

	public void addMultiple(Short3 a, short factor) {
		x += a.x * factor;
		y += a.y * factor;
		z += a.z * factor;
	}

	public void set(Short3 a) {
		this.x = a.x;
		this.y = a.y;
		this.z = a.z;
	}

	public void setValues(short a, short b, short c) {
		this.x = a;
		this.y = b;
		this.z = c;
	}

	public short elementSum() {
		return (short)(x + y + z);
	}

	public short get(int i) {
		switch (i) {
		case 0:
			return (short)(x);
		case 1:
			return (short)(y);
		case 2:
			return (short)(z);
		default:
			throw new IndexOutOfBoundsException("Index: i");
		}
	}

	public void setAt(int i, short value) {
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

	public void addAt(int i, short value) {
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

	public void copyTo(short[] data, int offset) {
		data[offset] = (short)(x);
		data[offset + 1] = (short)(y);
		data[offset + 2] = (short)(z);
	}
}
