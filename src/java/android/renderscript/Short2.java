package android.renderscript;

@Deprecated
public class Short2 {
	public short x;
	public short y;

	public Short2() {
	}

	public Short2(short i) {
		this.x = this.y = i;
	}

	public Short2(short x, short y) {
		this.x = x;
		this.y = y;
	}

	public Short2(Short2 source) {
		this.x = source.x;
		this.y = source.y;
	}

	public void add(Short2 a) {
		this.x += a.x;
		this.y += a.y;
	}

	public static Short2 add(Short2 a, Short2 b) {
		Short2 result = new Short2();
		result.x = (short)(a.x + b.x);
		result.y = (short)(a.y + b.y);

		return result;
	}

	public void add(short value) {
		x += value;
		y += value;
	}

	public static Short2 add(Short2 a, short b) {
		Short2 result = new Short2();
		result.x = (short)(a.x + b);
		result.y = (short)(a.y + b);

		return result;
	}

	public void sub(Short2 a) {
		this.x -= a.x;
		this.y -= a.y;
	}

	public static Short2 sub(Short2 a, Short2 b) {
		Short2 result = new Short2();
		result.x = (short)(a.x - b.x);
		result.y = (short)(a.y - b.y);

		return result;
	}

	public void sub(short value) {
		x -= value;
		y -= value;
	}

	public static Short2 sub(Short2 a, short b) {
		Short2 result = new Short2();
		result.x = (short)(a.x - b);
		result.y = (short)(a.y - b);

		return result;
	}

	public void mul(Short2 a) {
		this.x *= a.x;
		this.y *= a.y;
	}

	public static Short2 mul(Short2 a, Short2 b) {
		Short2 result = new Short2();
		result.x = (short)(a.x * b.x);
		result.y = (short)(a.y * b.y);

		return result;
	}

	public void mul(short value) {
		x *= value;
		y *= value;
	}

	public static Short2 mul(Short2 a, short b) {
		Short2 result = new Short2();
		result.x = (short)(a.x * b);
		result.y = (short)(a.y * b);

		return result;
	}

	public void div(Short2 a) {
		this.x /= a.x;
		this.y /= a.y;
	}

	public static Short2 div(Short2 a, Short2 b) {
		Short2 result = new Short2();
		result.x = (short)(a.x / b.x);
		result.y = (short)(a.y / b.y);

		return result;
	}

	public void div(short value) {
		x /= value;
		y /= value;
	}

	public static Short2 div(Short2 a, short b) {
		Short2 result = new Short2();
		result.x = (short)(a.x / b);
		result.y = (short)(a.y / b);

		return result;
	}

	public void mod(Short2 a) {
		this.x %= a.x;
		this.y %= a.y;
	}

	public static Short2 mod(Short2 a, Short2 b) {
		Short2 result = new Short2();
		result.x = (short)(a.x % b.x);
		result.y = (short)(a.y % b.y);

		return result;
	}

	public void mod(short value) {
		x %= value;
		y %= value;
	}

	public static Short2 mod(Short2 a, short b) {
		Short2 result = new Short2();
		result.x = (short)(a.x % b);
		result.y = (short)(a.y % b);

		return result;
	}

	public short length() {
		return 2;
	}

	public void negate() {
		this.x = (short)(-x);
		this.y = (short)(-y);
	}

	public short dotProduct(Short2 a) {
		return (short)((x * a.x) + (y * a.y));
	}

	public static short dotProduct(Short2 a, Short2 b) {
		return (short)((b.x * a.x) + (b.y * a.y));
	}

	public void addMultiple(Short2 a, short factor) {
		x += a.x * factor;
		y += a.y * factor;
	}

	public void set(Short2 a) {
		this.x = a.x;
		this.y = a.y;
	}

	public void setValues(short a, short b) {
		this.x = a;
		this.y = b;
	}

	public short elementSum() {
		return (short)(x + y);
	}

	public short get(int i) {
		switch (i) {
		case 0:
			return (short)(x);
		case 1:
			return (short)(y);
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
		default:
			throw new IndexOutOfBoundsException("Index: i");
		}
	}

	public void copyTo(short[] data, int offset) {
		data[offset] = (short)(x);
		data[offset + 1] = (short)(y);
	}
}
