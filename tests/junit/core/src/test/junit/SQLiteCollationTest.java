package test.junit;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import junit.framework.TestCase;

public class SQLiteCollationTest extends TestCase {
	private static final String[] WORDS = {"b", "B", "a", "A", "\u00e1", "Z", "z", "\u00e9", "e", "E", "\u00e4", "\u00df", "ss", "st", "10", "9", "x y", "xy", "_y", "-y", "\u00e6", "af", "\u00f8",
		"p", "\u00fe", "\u00f1o", "nz", "Apple", "apple", "\u00c4pfel", "Banana"};

	private SQLiteDatabase database;

	@Override
	protected void setUp() {
		database = SQLiteDatabase.create(null);
	}

	@Override
	protected void tearDown() {
		database.close();
	}

	private String sortWords(String collation) {
		database.execSQL("CREATE TABLE words (word TEXT)");
		for (String word : WORDS)
			database.execSQL("INSERT INTO words VALUES (?)", new Object[] {word});
		Cursor cursor = database.rawQuery("SELECT word FROM words ORDER BY word COLLATE " + collation + ", word", null);
		StringBuilder sorted = new StringBuilder();
		String last = null;
		while (cursor.moveToNext()) {
			String word = cursor.getString(0);
			if (last != null)
				sorted.append(compare(collation, last, word) == 0 ? "=" : "<");
			sorted.append(word);
			last = word;
		}
		cursor.close();
		return sorted.toString();
	}

	private int compare(String collation, String a, String b) {
		Cursor cursor = database.rawQuery("SELECT (? > ? COLLATE " + collation + ") - (? < ? COLLATE " + collation + ")", new String[] {a, b, a, b});
		cursor.moveToFirst();
		int result = cursor.getInt(0);
		cursor.close();
		return result;
	}

	private void assertOrder(int unicode, int localized, String a, String b) {
		assertEquals(a + " UNICODE " + b, unicode, compare("UNICODE", a, b));
		assertEquals(a + " LOCALIZED " + b, localized, compare("LOCALIZED", a, b));
	}

	public void testUnicodeOrderOfWords() {
		assertEquals("_y<-y<10<9<a<A<\u00e1<\u00e4<\u00e6<af<\u00c4pfel<apple<Apple<b<B<Banana<e<E<\u00e9<\u00f1o<nz<\u00f8<p<ss<\u00df<st<x y<xy<z<Z<\u00fe", sortWords("UNICODE"));
	}

	public void testLocalizedOrderOfWordsIgnoresCaseAndAccents() {
		assertEquals("_y<-y<10<9<A=a=\u00e1=\u00e4<\u00e6<af<\u00c4pfel<Apple=apple<B=b<Banana<E=e=\u00e9<\u00f1o<nz<\u00f8<p<ss=\u00df<st<x y<xy<Z=z<\u00fe", sortWords("LOCALIZED"));
	}

	public void testLigatureEqualsItsLettersOnlyInTheLocalizedOrder() {
		assertOrder(1, 0, "\u00df", "ss");
		assertOrder(1, 0, "\u00df", "SS");
		assertOrder(1, 0, "\u00e6", "ae");
		assertOrder(1, 0, "\u00c6", "ae");
		assertOrder(1, 0, "\u00e6", "\u00e1e");
		assertOrder(-1, -1, "\u00df", "st");
	}

	public void testVariantOfALetterEqualsItOnlyInTheLocalizedOrder() {
		assertOrder(-1, 0, "abc", "ABC");
		assertOrder(1, 0, "\u00b9", "1");
		assertOrder(1, 0, "\u00aa", "a");
		assertOrder(1, 0, "\u00f8", "o");
		assertOrder(1, 0, "\u00f0", "d");
		assertOrder(1, 0, "\u00b5", "\u03bc");
		assertOrder(1, 0, "\u00bd", "1\u20442");
	}

	public void testLettersOutsideLatin1AreEqualOnlyInTheLocalizedOrder() {
		assertOrder(1, 0, "\u0101", "a");
		assertOrder(-1, 0, "ij", "\u0133");
	}

	public void testControlCharactersAreIgnored() {
		assertOrder(0, 0, "ab", "a\u0001b");
		assertOrder(0, 0, "", "\u0001");
	}

	public void testOrderOfScriptsAndSymbols() {
		assertOrder(1, 1, "\u0430", "z");
		assertOrder(1, 1, "\u4e00", "\u0430");
		assertOrder(1, 1, "x", "\u00d7");
		assertOrder(1, 1, "\u00fe", "z");
		assertOrder(-1, -1, "a b", "ab");
		assertOrder(-1, -1, "a-b", "ab");
		assertOrder(1, 1, "abc", "ab");
	}
}
