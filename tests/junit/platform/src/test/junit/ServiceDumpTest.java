package test.junit;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.test.AndroidTestCase;
import java.io.PrintWriter;
import java.io.StringWriter;

public class ServiceDumpTest extends AndroidTestCase {
	private static class PlainService extends Service {
		@Override
		public IBinder onBind(Intent intent) {
			return null;
		}

		String dump() {
			StringWriter text = new StringWriter();
			PrintWriter writer = new PrintWriter(text);
			dump(null, writer, new String[0]);
			writer.flush();
			return text.toString();
		}
	}

	public void testPlainServiceHasNothingToDump() {
		assertEquals("nothing to dump\n", new PlainService().dump());
	}
}
