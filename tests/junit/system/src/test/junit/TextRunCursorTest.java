package test.junit;

import android.graphics.Paint;
import android.text.SpannableStringBuilder;
import android.text.TextPaint;
import junit.framework.TestCase;

// Offsets of the text: 0 "a", 1 "e" with an accent, 3 "x", 4 an emoji, 6 "b".
public class TextRunCursorTest extends TestCase {
	private static final String TEXT = "ae\u0301x\ud83d\ude00b";

	private final TextPaint paint = new TextPaint();

	private void assertCursor(int expected, int offset, int option) {
		assertEquals("offset " + offset, expected, paint.getTextRunCursor(TEXT, 0, TEXT.length(), false, offset, option));
	}

	public void testCursorStopsAtWholeCharacters() {
		assertCursor(3, 1, Paint.CURSOR_AFTER);
		assertCursor(4, 3, Paint.CURSOR_AFTER);
		assertCursor(6, 4, Paint.CURSOR_AFTER);
		assertCursor(7, 7, Paint.CURSOR_AFTER);
		assertCursor(1, 3, Paint.CURSOR_BEFORE);
		assertCursor(4, 6, Paint.CURSOR_BEFORE);
		assertCursor(0, 0, Paint.CURSOR_BEFORE);
		assertCursor(-1, 2, Paint.CURSOR_AT);
		assertCursor(3, 3, Paint.CURSOR_AT);
		assertCursor(-1, 5, Paint.CURSOR_AT);
		assertCursor(3, 2, Paint.CURSOR_AT_OR_AFTER);
		assertCursor(4, 5, Paint.CURSOR_AT_OR_BEFORE);
	}

	public void testCursorInAPartOfTheText() {
		assertEquals(3, paint.getTextRunCursor(new SpannableStringBuilder(TEXT), 1, 4, false, 1, Paint.CURSOR_AFTER));
		assertEquals(-1, paint.getTextRunCursor(TEXT.toCharArray(), 1, 3, false, 2, Paint.CURSOR_AT));
	}

	public void testOffsetOutsideTheTextIsRefused() {
		try {
			paint.getTextRunCursor(TEXT, 0, TEXT.length(), false, 9, Paint.CURSOR_AFTER);
			fail();
		} catch (IndexOutOfBoundsException expected) {
		}
	}
}
