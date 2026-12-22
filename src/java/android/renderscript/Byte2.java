package android.renderscript;

@Deprecated
public class Byte2 {
	public byte x;
	public byte y;

	public Byte2() {
	}

	public Byte2(byte initX, byte initY) {
		x = initX;
		y = initY;
	}

	public Byte2(Byte2 source) {
		this.x = source.x;
		this.y = source.y;
	}

	public void add(Byte2 a) {
		this.x += a.x;
		this.y += a.y;
	}

	public static Byte2 add(Byte2 a, Byte2 b) {
		Byte2 result = new Byte2();
		result.x = (byte)(a.x + b.x);
		result.y = (byte)(a.y + b.y);

		return result;
	}

	public void add(byte value) {
		x += value;
		y += value;
	}

	public static Byte2 add(Byte2 a, byte b) {
		Byte2 result = new Byte2();
		result.x = (byte)(a.x + b);
		result.y = (byte)(a.y + b);

		return result;
	}

	public void sub(Byte2 a) {
		this.x -= a.x;
		this.y -= a.y;
	}

	public static Byte2 sub(Byte2 a, Byte2 b) {
		Byte2 result = new Byte2();
		result.x = (byte)(a.x - b.x);
		result.y = (byte)(a.y - b.y);

		return result;
	}

	public void sub(byte value) {
		x -= value;
		y -= value;
	}

	public static Byte2 sub(Byte2 a, byte b) {
		Byte2 result = new Byte2();
		result.x = (byte)(a.x - b);
		result.y = (byte)(a.y - b);

		return result;
	}

	public void mul(Byte2 a) {
		this.x *= a.x;
		this.y *= a.y;
	}

	public static Byte2 mul(Byte2 a, Byte2 b) {
		Byte2 result = new Byte2();
		result.x = (byte)(a.x * b.x);
		result.y = (byte)(a.y * b.y);

		return result;
	}

	public void mul(byte value) {
		x *= value;
		y *= value;
	}

	public static Byte2 mul(Byte2 a, byte b) {
		Byte2 result = new Byte2();
		result.x = (byte)(a.x * b);
		result.y = (byte)(a.y * b);

		return result;
	}

	public void div(Byte2 a) {
		this.x /= a.x;
		this.y /= a.y;
	}

	public static Byte2 div(Byte2 a, Byte2 b) {
		Byte2 result = new Byte2();
		result.x = (byte)(a.x / b.x);
		result.y = (byte)(a.y / b.y);

		return result;
	}

	public void div(byte value) {
		x /= value;
		y /= value;
	}

	public static Byte2 div(Byte2 a, byte b) {
		Byte2 result = new Byte2();
		result.x = (byte)(a.x / b);
		result.y = (byte)(a.y / b);

		return result;
	}

	public byte length() {
		return 2;
	}

	public void negate() {
		this.x = (byte)(-x);
		this.y = (byte)(-y);
	}

	public byte dotProduct(Byte2 a) {
		return (byte)((x * a.x) + (y * a.y));
	}

	public static byte dotProduct(Byte2 a, Byte2 b) {
		return (byte)((b.x * a.x) + (b.y * a.y));
	}

	public void addMultiple(Byte2 a, byte factor) {
		x += a.x * factor;
		y += a.y * factor;
	}

	public void set(Byte2 a) {
		this.x = a.x;
		this.y = a.y;
	}

	public void setValues(byte a, byte b) {
		this.x = a;
		this.y = b;
	}

	public byte elementSum() {
		return (byte)(x + y);
	}

	public byte get(int i) {
		switch (i) {
		case 0:
			return x;
		case 1:
			return y;
		default:
			throw new IndexOutOfBoundsException("Index: i");
		}
	}

	public void setAt(int i, byte value) {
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

	public void addAt(int i, byte value) {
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

	public void copyTo(byte[] data, int offset) {
		data[offset] = x;
		data[offset + 1] = y;
	}
}
