package android.renderscript;

@Deprecated
public class Short4 {
	public short x;
	public short y;
	public short z;
	public short w;

	public Short4() {
	}

	public Short4(short i) {
		this.x = this.y = this.z = this.w = i;
	}

	public Short4(short x, short y, short z, short w) {
		this.x = x;
		this.y = y;
		this.z = z;
		this.w = w;
	}

	public Short4(Short4 source) {
		this.x = source.x;
		this.y = source.y;
		this.z = source.z;
		this.w = source.w;
	}

	public void add(Short4 a) {
		this.x += a.x;
		this.y += a.y;
		this.z += a.z;
		this.w += a.w;
	}

	public static Short4 add(Short4 a, Short4 b) {
		Short4 result = new Short4();
		result.x = (short)(a.x + b.x);
		result.y = (short)(a.y + b.y);
		result.z = (short)(a.z + b.z);
		result.w = (short)(a.w + b.w);

		return result;
	}

	public void add(short value) {
		x += value;
		y += value;
		z += value;
		w += value;
	}

	public static Short4 add(Short4 a, short b) {
		Short4 result = new Short4();
		result.x = (short)(a.x + b);
		result.y = (short)(a.y + b);
		result.z = (short)(a.z + b);
		result.w = (short)(a.w + b);

		return result;
	}

	public void sub(Short4 a) {
		this.x -= a.x;
		this.y -= a.y;
		this.z -= a.z;
		this.w -= a.w;
	}

	public static Short4 sub(Short4 a, Short4 b) {
		Short4 result = new Short4();
		result.x = (short)(a.x - b.x);
		result.y = (short)(a.y - b.y);
		result.z = (short)(a.z - b.z);
		result.w = (short)(a.w - b.w);

		return result;
	}

	public void sub(short value) {
		x -= value;
		y -= value;
		z -= value;
		w -= value;
	}

	public static Short4 sub(Short4 a, short b) {
		Short4 result = new Short4();
		result.x = (short)(a.x - b);
		result.y = (short)(a.y - b);
		result.z = (short)(a.z - b);
		result.w = (short)(a.w - b);

		return result;
	}

	public void mul(Short4 a) {
		this.x *= a.x;
		this.y *= a.y;
		this.z *= a.z;
		this.w *= a.w;
	}

	public static Short4 mul(Short4 a, Short4 b) {
		Short4 result = new Short4();
		result.x = (short)(a.x * b.x);
		result.y = (short)(a.y * b.y);
		result.z = (short)(a.z * b.z);
		result.w = (short)(a.w * b.w);

		return result;
	}

	public void mul(short value) {
		x *= value;
		y *= value;
		z *= value;
		w *= value;
	}

	public static Short4 mul(Short4 a, short b) {
		Short4 result = new Short4();
		result.x = (short)(a.x * b);
		result.y = (short)(a.y * b);
		result.z = (short)(a.z * b);
		result.w = (short)(a.w * b);

		return result;
	}

	public void div(Short4 a) {
		this.x /= a.x;
		this.y /= a.y;
		this.z /= a.z;
		this.w /= a.w;
	}

	public static Short4 div(Short4 a, Short4 b) {
		Short4 result = new Short4();
		result.x = (short)(a.x / b.x);
		result.y = (short)(a.y / b.y);
		result.z = (short)(a.z / b.z);
		result.w = (short)(a.w / b.w);

		return result;
	}

	public void div(short value) {
		x /= value;
		y /= value;
		z /= value;
		w /= value;
	}

	public static Short4 div(Short4 a, short b) {
		Short4 result = new Short4();
		result.x = (short)(a.x / b);
		result.y = (short)(a.y / b);
		result.z = (short)(a.z / b);
		result.w = (short)(a.w / b);

		return result;
	}

	public void mod(Short4 a) {
		this.x %= a.x;
		this.y %= a.y;
		this.z %= a.z;
		this.w %= a.w;
	}

	public static Short4 mod(Short4 a, Short4 b) {
		Short4 result = new Short4();
		result.x = (short)(a.x % b.x);
		result.y = (short)(a.y % b.y);
		result.z = (short)(a.z % b.z);
		result.w = (short)(a.w % b.w);

		return result;
	}

	public void mod(short value) {
		x %= value;
		y %= value;
		z %= value;
		w %= value;
	}

	public static Short4 mod(Short4 a, short b) {
		Short4 result = new Short4();
		result.x = (short)(a.x % b);
		result.y = (short)(a.y % b);
		result.z = (short)(a.z % b);
		result.w = (short)(a.w % b);

		return result;
	}

	public short length() {
		return 4;
	}

	public void negate() {
		this.x = (short)(-x);
		this.y = (short)(-y);
		this.z = (short)(-z);
		this.w = (short)(-w);
	}

	public short dotProduct(Short4 a) {
		return (short)((x * a.x) + (y * a.y) + (z * a.z) + (w * a.w));
	}

	public static short dotProduct(Short4 a, Short4 b) {
		return (short)((b.x * a.x) + (b.y * a.y) + (b.z * a.z) + (b.w * a.w));
	}

	public void addMultiple(Short4 a, short factor) {
		x += a.x * factor;
		y += a.y * factor;
		z += a.z * factor;
		w += a.w * factor;
	}

	public void set(Short4 a) {
		this.x = a.x;
		this.y = a.y;
		this.z = a.z;
		this.w = a.w;
	}

	public void setValues(short a, short b, short c, short d) {
		this.x = a;
		this.y = b;
		this.z = c;
		this.w = d;
	}

	public short elementSum() {
		return (short)(x + y + z + w);
	}

	public short get(int i) {
		switch (i) {
		case 0:
			return (short)(x);
		case 1:
			return (short)(y);
		case 2:
			return (short)(z);
		case 3:
			return (short)(w);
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
		case 3:
			w = value;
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
		case 3:
			w += value;
			return;
		default:
			throw new IndexOutOfBoundsException("Index: i");
		}
	}

	public void copyTo(short[] data, int offset) {
		data[offset] = (short)(x);
		data[offset + 1] = (short)(y);
		data[offset + 2] = (short)(z);
		data[offset + 3] = (short)(w);
	}
}
