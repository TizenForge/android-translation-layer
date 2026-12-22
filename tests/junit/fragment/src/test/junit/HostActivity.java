package test.junit;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

public class HostActivity extends Activity {
	static volatile HostActivity current;
	volatile boolean resumed;

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		setContentView(createContent());
	}

	int find(String type, String name) {
		return getResources().getIdentifier(name, type, getPackageName());
	}

	View createContent() {
		LinearLayout root = new LinearLayout(this);
		addContainer(root, android.R.id.widget_frame);
		addContainer(root, android.R.id.custom);
		return root;
	}

	private void addContainer(LinearLayout root, int id) {
		FrameLayout container = new FrameLayout(this);
		container.setId(id);
		root.addView(container, new LinearLayout.LayoutParams(0, 100, 1));
	}

	@Override
	protected void onResume() {
		super.onResume();
		current = this;
		resumed = true;
	}

	@Override
	protected void onPause() {
		super.onPause();
		resumed = false;
	}
}
