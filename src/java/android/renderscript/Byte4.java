package android.renderscript;

@Deprecated
public class Byte4 {
	public byte x;
	public byte y;
	public byte z;
	public byte w;

	public Byte4() {
	}

	public Byte4(byte initX, byte initY, byte initZ, byte initW) {
		x = initX;
		y = initY;
		z = initZ;
		w = initW;
	}
	public Byte4(Byte4 source) {
		this.x = source.x;
		this.y = source.y;
		this.z = source.z;
		this.w = source.w;
	}

	public void add(Byte4 a) {
		this.x += a.x;
		this.y += a.y;
		this.z += a.z;
		this.w += a.w;
	}

	public static Byte4 add(Byte4 a, Byte4 b) {
		Byte4 result = new Byte4();
		result.x = (byte)(a.x + b.x);
		result.y = (byte)(a.y + b.y);
		result.z = (byte)(a.z + b.z);
		result.w = (byte)(a.w + b.w);

		return result;
	}

	public void add(byte value) {
		x += value;
		y += value;
		z += value;
		w += value;
	}

	public static Byte4 add(Byte4 a, byte b) {
		Byte4 result = new Byte4();
		result.x = (byte)(a.x + b);
		result.y = (byte)(a.y + b);
		result.z = (byte)(a.z + b);
		result.w = (byte)(a.w + b);

		return result;
	}

	public void sub(Byte4 a) {
		this.x -= a.x;
		this.y -= a.y;
		this.z -= a.z;
		this.w -= a.w;
	}

	public static Byte4 sub(Byte4 a, Byte4 b) {
		Byte4 result = new Byte4();
		result.x = (byte)(a.x - b.x);
		result.y = (byte)(a.y - b.y);
		result.z = (byte)(a.z - b.z);
		result.w = (byte)(a.w - b.w);

		return result;
	}

	public void sub(byte value) {
		x -= value;
		y -= value;
		z -= value;
		w -= value;
	}

	public static Byte4 sub(Byte4 a, byte b) {
		Byte4 result = new Byte4();
		result.x = (byte)(a.x - b);
		result.y = (byte)(a.y - b);
		result.z = (byte)(a.z - b);
		result.w = (byte)(a.w - b);

		return result;
	}

	public void mul(Byte4 a) {
		this.x *= a.x;
		this.y *= a.y;
		this.z *= a.z;
		this.w *= a.w;
	}

	public static Byte4 mul(Byte4 a, Byte4 b) {
		Byte4 result = new Byte4();
		result.x = (byte)(a.x * b.x);
		result.y = (byte)(a.y * b.y);
		result.z = (byte)(a.z * b.z);
		result.w = (byte)(a.w * b.w);

		return result;
	}

	public void mul(byte value) {
		x *= value;
		y *= value;
		z *= value;
		w *= value;
	}

	public static Byte4 mul(Byte4 a, byte b) {
		Byte4 result = new Byte4();
		result.x = (byte)(a.x * b);
		result.y = (byte)(a.y * b);
		result.z = (byte)(a.z * b);
		result.w = (byte)(a.w * b);

		return result;
	}

	public void div(Byte4 a) {
		this.x /= a.x;
		this.y /= a.y;
		this.z /= a.z;
		this.w /= a.w;
	}

	public static Byte4 div(Byte4 a, Byte4 b) {
		Byte4 result = new Byte4();
		result.x = (byte)(a.x / b.x);
		result.y = (byte)(a.y / b.y);
		result.z = (byte)(a.z / b.z);
		result.w = (byte)(a.w / b.w);

		return result;
	}

	public void div(byte value) {
		x /= value;
		y /= value;
		z /= value;
		w /= value;
	}

	public static Byte4 div(Byte4 a, byte b) {
		Byte4 result = new Byte4();
		result.x = (byte)(a.x / b);
		result.y = (byte)(a.y / b);
		result.z = (byte)(a.z / b);
		result.w = (byte)(a.w / b);

		return result;
	}

	public byte length() {
		return 4;
	}

	public void negate() {
		this.x = (byte)(-x);
		this.y = (byte)(-y);
		this.z = (byte)(-z);
		this.w = (byte)(-w);
	}

	public byte dotProduct(Byte4 a) {
		return (byte)((x * a.x) + (y * a.y) + (z * a.z) + (w * a.w));
	}

	public static byte dotProduct(Byte4 a, Byte4 b) {
		return (byte)((b.x * a.x) + (b.y * a.y) + (b.z * a.z) + (b.w * a.w));
	}

	public void addMultiple(Byte4 a, byte factor) {
		x += a.x * factor;
		y += a.y * factor;
		z += a.z * factor;
		w += a.w * factor;
	}

	public void set(Byte4 a) {
		this.x = a.x;
		this.y = a.y;
		this.z = a.z;
		this.w = a.w;
	}

	public void setValues(byte a, byte b, byte c, byte d) {
		this.x = a;
		this.y = b;
		this.z = c;
		this.w = d;
	}

	public byte elementSum() {
		return (byte)(x + y + z + w);
	}

	public byte get(int i) {
		switch (i) {
		case 0:
			return x;
		case 1:
			return y;
		case 2:
			return z;
		case 3:
			return w;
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
		case 3:
			w = value;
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
		case 3:
			w += value;
			return;
		default:
			throw new IndexOutOfBoundsException("Index: i");
		}
	}

	public void copyTo(byte[] data, int offset) {
		data[offset] = x;
		data[offset + 1] = y;
		data[offset + 2] = z;
		data[offset + 3] = w;
	}
}
