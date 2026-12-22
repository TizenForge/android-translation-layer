package test.junit;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

public class StageActivity extends Activity {
	FrameLayout stage;

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		FrameLayout root = new FrameLayout(this);
		stage = new FrameLayout(this);
		stage.setId(android.R.id.widget_frame);
		root.addView(stage, place(400, 300, 0, 0));
		setContentView(root);
	}

	static FrameLayout.LayoutParams place(int width, int height, int x, int y) {
		FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(width, height, Gravity.TOP | Gravity.LEFT);
		params.leftMargin = x;
		params.topMargin = y;
		return params;
	}

	View addBox(int width, int height, int x, int y) {
		View box = new View(this);
		stage.addView(box, place(width, height, x, y));
		return box;
	}
}
