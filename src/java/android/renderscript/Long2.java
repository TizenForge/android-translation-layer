package android.renderscript;

@Deprecated
public class Long2 {
	public long x;
	public long y;

	public Long2() {
	}

	public Long2(long i) {
		this.x = this.y = i;
	}

	public Long2(long x, long y) {
		this.x = x;
		this.y = y;
	}

	public Long2(Long2 source) {
		this.x = source.x;
		this.y = source.y;
	}

	public void add(Long2 a) {
		this.x += a.x;
		this.y += a.y;
	}

	public static Long2 add(Long2 a, Long2 b) {
		Long2 result = new Long2();
		result.x = a.x + b.x;
		result.y = a.y + b.y;

		return result;
	}

	public void add(long value) {
		x += value;
		y += value;
	}

	public static Long2 add(Long2 a, long b) {
		Long2 result = new Long2();
		result.x = a.x + b;
		result.y = a.y + b;

		return result;
	}

	public void sub(Long2 a) {
		this.x -= a.x;
		this.y -= a.y;
	}

	public static Long2 sub(Long2 a, Long2 b) {
		Long2 result = new Long2();
		result.x = a.x - b.x;
		result.y = a.y - b.y;

		return result;
	}

	public void sub(long value) {
		x -= value;
		y -= value;
	}

	public static Long2 sub(Long2 a, long b) {
		Long2 result = new Long2();
		result.x = a.x - b;
		result.y = a.y - b;

		return result;
	}

	public void mul(Long2 a) {
		this.x *= a.x;
		this.y *= a.y;
	}

	public static Long2 mul(Long2 a, Long2 b) {
		Long2 result = new Long2();
		result.x = a.x * b.x;
		result.y = a.y * b.y;

		return result;
	}

	public void mul(long value) {
		x *= value;
		y *= value;
	}

	public static Long2 mul(Long2 a, long b) {
		Long2 result = new Long2();
		result.x = a.x * b;
		result.y = a.y * b;

		return result;
	}

	public void div(Long2 a) {
		this.x /= a.x;
		this.y /= a.y;
	}

	public static Long2 div(Long2 a, Long2 b) {
		Long2 result = new Long2();
		result.x = a.x / b.x;
		result.y = a.y / b.y;

		return result;
	}

	public void div(long value) {
		x /= value;
		y /= value;
	}

	public static Long2 div(Long2 a, long b) {
		Long2 result = new Long2();
		result.x = a.x / b;
		result.y = a.y / b;

		return result;
	}

	public void mod(Long2 a) {
		this.x %= a.x;
		this.y %= a.y;
	}

	public static Long2 mod(Long2 a, Long2 b) {
		Long2 result = new Long2();
		result.x = a.x % b.x;
		result.y = a.y % b.y;

		return result;
	}

	public void mod(long value) {
		x %= value;
		y %= value;
	}

	public static Long2 mod(Long2 a, long b) {
		Long2 result = new Long2();
		result.x = a.x % b;
		result.y = a.y % b;

		return result;
	}

	public long length() {
		return 2;
	}

	public void negate() {
		this.x = -x;
		this.y = -y;
	}

	public long dotProduct(Long2 a) {
		return (long)((x * a.x) + (y * a.y));
	}

	public static long dotProduct(Long2 a, Long2 b) {
		return (long)((b.x * a.x) + (b.y * a.y));
	}

	public void addMultiple(Long2 a, long factor) {
		x += a.x * factor;
		y += a.y * factor;
	}

	public void set(Long2 a) {
		this.x = a.x;
		this.y = a.y;
	}

	public void setValues(long a, long b) {
		this.x = a;
		this.y = b;
	}

	public long elementSum() {
		return (long)(x + y);
	}

	public long get(int i) {
		switch (i) {
		case 0:
			return (long)(x);
		case 1:
			return (long)(y);
		default:
			throw new IndexOutOfBoundsException("Index: i");
		}
	}

	public void setAt(int i, long value) {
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

	public void addAt(int i, long value) {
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

	public void copyTo(long[] data, int offset) {
		data[offset] = (long)(x);
		data[offset + 1] = (long)(y);
	}
}
