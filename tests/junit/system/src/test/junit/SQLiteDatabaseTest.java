package test.junit;

import android.content.Context;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.test.InstrumentationTestCase;

public class SQLiteDatabaseTest extends InstrumentationTestCase {
	private static final String NAME = "wal.db";

	private static class Helper extends SQLiteOpenHelper {
		Helper(Context context) {
			super(context, NAME, null, 1);
		}

		@Override
		public void onCreate(SQLiteDatabase database) {
		}

		@Override
		public void onUpgrade(SQLiteDatabase database, int from, int to) {
		}
	}

	public void testWriteAheadLogging() {
		Context context = getInstrumentation().getTargetContext();
		context.deleteDatabase(NAME);
		Helper helper = new Helper(context);
		helper.setWriteAheadLoggingEnabled(true);
		SQLiteDatabase database = helper.getWritableDatabase();
		assertTrue(database.isWriteAheadLoggingEnabled());
		assertEquals("wal", DatabaseUtils.stringForQuery(database, "PRAGMA journal_mode", null));
		helper.close();
		context.deleteDatabase(NAME);
	}
}
