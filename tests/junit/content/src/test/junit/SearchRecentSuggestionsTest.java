package test.junit;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SearchRecentSuggestionsProvider;
import android.database.Cursor;
import android.net.Uri;
import android.provider.SearchRecentSuggestions;
import android.test.InstrumentationTestCase;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class SearchRecentSuggestionsTest extends InstrumentationTestCase {
	private static final String AUTHORITY = "test.junit.recent";
	private static final int MODE = SearchRecentSuggestionsProvider.DATABASE_MODE_QUERIES | SearchRecentSuggestionsProvider.DATABASE_MODE_2LINES;

	public static class TestProvider extends SearchRecentSuggestionsProvider {
		public TestProvider() {
			setupSuggestions(AUTHORITY, MODE);
		}
	}

	private List<String> saved() {
		List<String> result = new ArrayList<>();
		ContentResolver resolver = getInstrumentation().getTargetContext().getContentResolver();
		try (Cursor cursor = resolver.query(Uri.parse("content://" + AUTHORITY + "/suggestions"),
				SearchRecentSuggestions.QUERIES_PROJECTION_2LINE, null, null, "date ASC")) {
			while (cursor.moveToNext())
				result.add(cursor.getString(SearchRecentSuggestions.QUERIES_PROJECTION_DISPLAY1_INDEX) + "|"
					+ cursor.getString(SearchRecentSuggestions.QUERIES_PROJECTION_DISPLAY2_INDEX));
		}
		return result;
	}

	private void awaitSaved(String... expected) throws InterruptedException {
		for (int i = 0; i < 100 && !saved().equals(Arrays.asList(expected)); i++)
			Thread.sleep(50);
		assertEquals(Arrays.asList(expected), saved());
	}

	public void testQueriesAreSavedAndCleared() throws Exception {
		Context context = getInstrumentation().getTargetContext();
		SearchRecentSuggestions suggestions = new SearchRecentSuggestions(context, AUTHORITY, MODE);
		suggestions.clearHistory();
		awaitSaved();
		suggestions.saveRecentQuery("first", "line");
		awaitSaved("first|line");
		suggestions.saveRecentQuery("second", null);
		awaitSaved("first|line", "second|null");
		suggestions.clearHistory();
		awaitSaved();
	}
}
