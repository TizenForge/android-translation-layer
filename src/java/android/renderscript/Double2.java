package android.renderscript;

@Deprecated
public class Double2 {
	public double x;
	public double y;

	public Double2() {
	}

	public Double2(Double2 data) {
		this.x = data.x;
		this.y = data.y;
	}

	public Double2(double x, double y) {
		this.x = x;
		this.y = y;
	}

	public static Double2 add(Double2 a, Double2 b) {
		Double2 res = new Double2();
		res.x = a.x + b.x;
		res.y = a.y + b.y;

		return res;
	}

	public void add(Double2 value) {
		x += value.x;
		y += value.y;
	}

	public void add(double value) {
		x += value;
		y += value;
	}

	public static Double2 add(Double2 a, double b) {
		Double2 res = new Double2();
		res.x = a.x + b;
		res.y = a.y + b;

		return res;
	}

	public void sub(Double2 value) {
		x -= value.x;
		y -= value.y;
	}

	public static Double2 sub(Double2 a, Double2 b) {
		Double2 res = new Double2();
		res.x = a.x - b.x;
		res.y = a.y - b.y;

		return res;
	}

	public void sub(double value) {
		x -= value;
		y -= value;
	}

	public static Double2 sub(Double2 a, double b) {
		Double2 res = new Double2();
		res.x = a.x - b;
		res.y = a.y - b;

		return res;
	}

	public void mul(Double2 value) {
		x *= value.x;
		y *= value.y;
	}

	public static Double2 mul(Double2 a, Double2 b) {
		Double2 res = new Double2();
		res.x = a.x * b.x;
		res.y = a.y * b.y;

		return res;
	}

	public void mul(double value) {
		x *= value;
		y *= value;
	}

	public static Double2 mul(Double2 a, double b) {
		Double2 res = new Double2();
		res.x = a.x * b;
		res.y = a.y * b;

		return res;
	}

	public void div(Double2 value) {
		x /= value.x;
		y /= value.y;
	}

	public static Double2 div(Double2 a, Double2 b) {
		Double2 res = new Double2();
		res.x = a.x / b.x;
		res.y = a.y / b.y;

		return res;
	}

	public void div(double value) {
		x /= value;
		y /= value;
	}

	public static Double2 div(Double2 a, double b) {
		Double2 res = new Double2();
		res.x = a.x / b;
		res.y = a.y / b;

		return res;
	}

	public double dotProduct(Double2 a) {
		return (x * a.x) + (y * a.y);
	}

	public static Double dotProduct(Double2 a, Double2 b) {
		return (b.x * a.x) + (b.y * a.y);
	}

	public void addMultiple(Double2 a, double factor) {
		x += a.x * factor;
		y += a.y * factor;
	}

	public void set(Double2 a) {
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

	public double elementSum() {
		return x + y;
	}

	public double get(int i) {
		switch (i) {
		case 0:
			return x;
		case 1:
			return y;
		default:
			throw new IndexOutOfBoundsException("Index: i");
		}
	}

	public void setAt(int i, double value) {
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

	public void addAt(int i, double value) {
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

	public void setValues(double x, double y) {
		this.x = x;
		this.y = y;
	}

	public void copyTo(double[] data, int offset) {
		data[offset] = x;
		data[offset + 1] = y;
	}
}
