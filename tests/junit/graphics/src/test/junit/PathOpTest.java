package test.junit;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Path;

public class PathOpTest extends GraphicsTestCase {
	private static Path square(float from, float to, Path.FillType type) {
		Path path = new Path();
		path.addRect(from, from, to, to, Path.Direction.CW);
		path.setFillType(type);
		return path;
	}

	private static void assertOp(String parts, Path.FillType resultType, Path.FillType first, Path.FillType second, Path.Op op) {
		final Path result = new Path();
		assertTrue(result.op(square(5, 15, first), square(10, 25, second), op));
		assertEquals(resultType, result.getFillType());
		Bitmap bitmap = draw(30, 30, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawPath(result, fill(Color.GREEN));
			}
		});
		int[] positions = {1, 7, 12, 20};
		StringBuilder drawn = new StringBuilder();
		for (int i = 0; i < positions.length; i++)
			drawn.append(bitmap.getPixel(positions[i], positions[i]) == 0 ? "-" : "#");
		assertEquals(op + " " + first + " " + second, parts, drawn.toString());
	}

	public void testOperationsAndInverseFillTypes() {
		Path.FillType plain = Path.FillType.WINDING;
		Path.FillType inverse = Path.FillType.INVERSE_WINDING;
		Path.FillType evenOdd = Path.FillType.EVEN_ODD;
		Path.FillType inverseEvenOdd = Path.FillType.INVERSE_EVEN_ODD;
		assertOp("-###", evenOdd, plain, plain, Path.Op.UNION);
		assertOp("-#-#", evenOdd, plain, plain, Path.Op.XOR);
		assertOp("-#--", evenOdd, plain, plain, Path.Op.DIFFERENCE);
		assertOp("#---", inverseEvenOdd, inverse, inverse, Path.Op.INTERSECT);
		assertOp("#-##", inverseEvenOdd, inverse, plain, Path.Op.UNION);
		assertOp("---#", evenOdd, inverseEvenOdd, plain, Path.Op.INTERSECT);
		assertOp("--#-", evenOdd, plain, inverse, Path.Op.DIFFERENCE);
		assertOp("--#-", evenOdd, inverse, plain, Path.Op.REVERSE_DIFFERENCE);
	}

	private static boolean intersectionIsEmpty(Path.FillType bigType, Path.FillType smallType, float position) {
		Path big = square(5, 15, bigType);
		Path small = square(position, position + 0.5f, smallType);
		Path result = new Path();
		assertTrue(result.op(big, small, Path.Op.INTERSECT));
		Path reverse = new Path();
		assertTrue(reverse.op(small, big, Path.Op.INTERSECT));
		assertEquals(result.isEmpty(), reverse.isEmpty());
		return result.isEmpty();
	}

	public void testSmallPathIsNotLost() {
		Path.FillType plain = Path.FillType.WINDING;
		Path.FillType inverse = Path.FillType.INVERSE_WINDING;
		assertFalse(intersectionIsEmpty(plain, plain, 10));
		assertTrue(intersectionIsEmpty(plain, plain, 20));
		assertTrue(intersectionIsEmpty(inverse, plain, 10));
		assertFalse(intersectionIsEmpty(inverse, plain, 20));
		assertFalse(intersectionIsEmpty(inverse, inverse, 20));
	}

	public void testResultCanReplaceAnOperand() {
		Path first = square(5, 15, Path.FillType.WINDING);
		assertTrue(first.op(square(10, 10.5f, Path.FillType.INVERSE_WINDING), Path.Op.INTERSECT));
		assertFalse(first.isEmpty());
		Path second = square(5, 15, Path.FillType.WINDING);
		assertTrue(second.op(square(20, 20.5f, Path.FillType.INVERSE_WINDING), second, Path.Op.INTERSECT));
		assertFalse(second.isEmpty());
	}
}
