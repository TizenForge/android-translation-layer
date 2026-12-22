package test.junit;

import android.app.Activity;
import android.graphics.Canvas;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;

public class HostActivity extends Activity {
	class Content extends View {
		RuntimeException drawError;
		RuntimeException keyError;
		Runnable keyAction;
		int draws;
		int keys;

		Content() {
			super(HostActivity.this);
			setFocusable(true);
			setFocusableInTouchMode(true);
		}

		@Override
		protected void onDraw(Canvas canvas) {
			draws++;
			RuntimeException error = drawError;
			drawError = null;
			if (error != null)
				throw error;
		}

		@Override
		public boolean onKeyDown(int code, KeyEvent event) {
			if (code != KeyEvent.KEYCODE_A)
				return super.onKeyDown(code, event);
			keys++;
			if (keyError != null)
				throw keyError;
			if (keyAction != null)
				keyAction.run();
			return true;
		}
	}

	Content content;

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		content = new Content();
		setContentView(content);
		content.requestFocus();
	}
}
