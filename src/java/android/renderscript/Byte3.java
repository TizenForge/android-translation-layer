package android.renderscript;

@Deprecated
public class Byte3 {
	public byte x;
	public byte y;
	public byte z;

	public Byte3() {
	}

	public Byte3(byte initX, byte initY, byte initZ) {
		x = initX;
		y = initY;
		z = initZ;
	}

	public Byte3(Byte3 source) {
		this.x = source.x;
		this.y = source.y;
		this.z = source.z;
	}

	public void add(Byte3 a) {
		this.x += a.x;
		this.y += a.y;
		this.z += a.z;
	}

	public static Byte3 add(Byte3 a, Byte3 b) {
		Byte3 result = new Byte3();
		result.x = (byte)(a.x + b.x);
		result.y = (byte)(a.y + b.y);
		result.z = (byte)(a.z + b.z);

		return result;
	}

	public void add(byte value) {
		x += value;
		y += value;
		z += value;
	}

	public static Byte3 add(Byte3 a, byte b) {
		Byte3 result = new Byte3();
		result.x = (byte)(a.x + b);
		result.y = (byte)(a.y + b);
		result.z = (byte)(a.z + b);

		return result;
	}

	public void sub(Byte3 a) {
		this.x -= a.x;
		this.y -= a.y;
		this.z -= a.z;
	}

	public static Byte3 sub(Byte3 a, Byte3 b) {
		Byte3 result = new Byte3();
		result.x = (byte)(a.x - b.x);
		result.y = (byte)(a.y - b.y);
		result.z = (byte)(a.z - b.z);

		return result;
	}

	public void sub(byte value) {
		x -= value;
		y -= value;
		z -= value;
	}

	public static Byte3 sub(Byte3 a, byte b) {
		Byte3 result = new Byte3();
		result.x = (byte)(a.x - b);
		result.y = (byte)(a.y - b);
		result.z = (byte)(a.z - b);

		return result;
	}

	public void mul(Byte3 a) {
		this.x *= a.x;
		this.y *= a.y;
		this.z *= a.z;
	}

	public static Byte3 mul(Byte3 a, Byte3 b) {
		Byte3 result = new Byte3();
		result.x = (byte)(a.x * b.x);
		result.y = (byte)(a.y * b.y);
		result.z = (byte)(a.z * b.z);

		return result;
	}

	public void mul(byte value) {
		x *= value;
		y *= value;
		z *= value;
	}

	public static Byte3 mul(Byte3 a, byte b) {
		Byte3 result = new Byte3();
		result.x = (byte)(a.x * b);
		result.y = (byte)(a.y * b);
		result.z = (byte)(a.z * b);

		return result;
	}

	public void div(Byte3 a) {
		this.x /= a.x;
		this.y /= a.y;
		this.z /= a.z;
	}

	public static Byte3 div(Byte3 a, Byte3 b) {
		Byte3 result = new Byte3();
		result.x = (byte)(a.x / b.x);
		result.y = (byte)(a.y / b.y);
		result.z = (byte)(a.z / b.z);

		return result;
	}

	public void div(byte value) {
		x /= value;
		y /= value;
		z /= value;
	}

	public static Byte3 div(Byte3 a, byte b) {
		Byte3 result = new Byte3();
		result.x = (byte)(a.x / b);
		result.y = (byte)(a.y / b);
		result.z = (byte)(a.z / b);

		return result;
	}

	public byte length() {
		return 3;
	}

	public void negate() {
		this.x = (byte)(-x);
		this.y = (byte)(-y);
		this.z = (byte)(-z);
	}

	public byte dotProduct(Byte3 a) {
		return (byte)((byte)((byte)(x * a.x) + (byte)(y * a.y)) + (byte)(z * a.z));
	}

	public static byte dotProduct(Byte3 a, Byte3 b) {
		return (byte)((byte)((byte)(b.x * a.x) + (byte)(b.y * a.y)) + (byte)(b.z * a.z));
	}

	public void addMultiple(Byte3 a, byte factor) {
		x += a.x * factor;
		y += a.y * factor;
		z += a.z * factor;
	}

	public void set(Byte3 a) {
		this.x = a.x;
		this.y = a.y;
		this.z = a.z;
	}

	public void setValues(byte a, byte b, byte c) {
		this.x = a;
		this.y = b;
		this.z = c;
	}

	public byte elementSum() {
		return (byte)(x + y + z);
	}

	public byte get(int i) {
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

	public void setAt(int i, byte value) {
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

	public void addAt(int i, byte value) {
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

	public void copyTo(byte[] data, int offset) {
		data[offset] = x;
		data[offset + 1] = y;
		data[offset + 2] = z;
	}
}
