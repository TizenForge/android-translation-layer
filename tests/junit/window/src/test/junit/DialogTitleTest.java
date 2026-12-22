package test.junit;

import android.app.Dialog;
import android.view.View;
import android.view.Window;
import android.widget.TextView;

public class DialogTitleTest extends WindowTestCase {
	private Dialog showWithTitle(final View content, final boolean hasTitle) throws Throwable {
		final Dialog[] dialog = new Dialog[1];
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				dialog[0] = new Dialog(activity, android.R.style.Theme_Material_Dialog);
				if (!hasTitle)
					dialog[0].requestWindowFeature(Window.FEATURE_NO_TITLE);
				dialog[0].setContentView(content);
				dialog[0].setTitle("Dialog title");
				dialog[0].show();
			}
		});
		waitForFocus(content);
		assertEquals("Dialog title", dialog[0].getWindow().getAttributes().getTitle().toString());
		return dialog[0];
	}

	private void dismiss(final Dialog dialog) throws Throwable {
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				dialog.dismiss();
			}
		});
		waitForFocus(activity.root);
	}

	public void testTitleIsAboveTheContent() throws Throwable {
		View content = new TextView(activity);
		Dialog dialog = showWithTitle(content, true);
		TextView title = (TextView)dialog.findViewById(android.R.id.title);
		assertEquals("Dialog title", title.getText().toString());
		assertTrue(title.isShown());
		int[] titleAt = new int[2];
		int[] contentAt = new int[2];
		title.getLocationInWindow(titleAt);
		content.getLocationInWindow(contentAt);
		assertTrue(titleAt[1] + title.getHeight() <= contentAt[1]);
		dismiss(dialog);
	}

	public void testFeatureNoTitleHasNoTitleView() throws Throwable {
		Dialog dialog = showWithTitle(new TextView(activity), false);
		assertNull(dialog.findViewById(android.R.id.title));
		dismiss(dialog);
	}
}
