package test.junit;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;

public class ActivityCrashTest extends MainLoopCase {
	private static final RuntimeException ERROR = new IllegalStateException("broken");

	public static class ConstructorActivity extends Activity {
		public ConstructorActivity() {
			throw ERROR;
		}
	}

	public static class CreateActivity extends Activity {
		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			throw ERROR;
		}
	}

	private abstract class Start {
		abstract void start(Intent intent);
	}

	private final Start fromActivity = new Start() {
		@Override
		void start(Intent intent) {
			activity.startActivity(intent);
		}
	};

	private final Start forResult = new Start() {
		@Override
		void start(Intent intent) {
			activity.startActivityForResult(intent, 1);
		}
	};

	private final Start fromApplication = new Start() {
		@Override
		void start(Intent intent) {
			activity.getApplicationContext().startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
		}
	};

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		launch();
	}

	private String name(String type) {
		return "{" + activity.getPackageName() + "/" + type + "}";
	}

	private void assertStartFails(String message, final Class<? extends Activity> type, final Start start) {
		final boolean[] returned = new boolean[1];
		Throwable error = errorOfTheMainLoop(new Runnable() {
			@Override
			public void run() {
				start.start(new Intent(activity, type));
				returned[0] = true;
			}
		});
		assertTrue(returned[0]);
		assertEquals(message + " ComponentInfo" + name(type.getName()) + ": " + ERROR, error.getMessage());
		assertEquals(RuntimeException.class, error.getClass());
		assertSame(ERROR, error.getCause());
	}

	public void testErrorInTheConstructor() {
		assertStartFails("Unable to instantiate activity", ConstructorActivity.class, fromActivity);
	}

	public void testErrorInTheConstructorOfAStartForResult() {
		assertStartFails("Unable to instantiate activity", ConstructorActivity.class, forResult);
	}

	public void testErrorInTheConstructorOfAStartFromTheApplication() {
		assertStartFails("Unable to instantiate activity", ConstructorActivity.class, fromApplication);
	}

	public void testErrorInOnCreate() {
		assertStartFails("Unable to start activity", CreateActivity.class, fromActivity);
	}

	private void assertNotFound(Start start) {
		Context context = activity;
		String missing = "test.junit.Missing";
		try {
			start.start(new Intent().setClassName(context, missing));
		} catch (ActivityNotFoundException error) {
			String message = error.getMessage();
			assertTrue(message, message.startsWith("Unable to find explicit activity class " + name(missing) + "; have you declared this activity in your AndroidManifest.xml"));
			return;
		}
		fail("the activity was found");
	}

	public void testMissingActivityFailsAtOnce() {
		assertNotFound(fromActivity);
		assertNotFound(forResult);
		assertNotFound(fromApplication);
	}

	public void testErrorInOnDrawEndsTheMainLoop() {
		assertSame(ERROR, errorOfTheMainLoop(new Runnable() {
			@Override
			public void run() {
				activity.content.drawError = ERROR;
				activity.content.invalidate();
			}
		}));
	}

	public void testErrorInOnKeyDownEndsTheMainLoop() {
		assertSame(ERROR, errorOfTheMainLoop(new Runnable() {
			@Override
			public void run() {
				activity.content.keyError = ERROR;
				pressKey(KeyEvent.KEYCODE_A);
			}
		}));
		assertEquals(1, activity.content.keys);
	}
}
