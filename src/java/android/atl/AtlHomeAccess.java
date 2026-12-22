package android.atl;

import android.app.Activity;
import android.app.role.RoleManager;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

/**
 * Opens the page of the System service on which the user selects the Home app. Without this page, it shows an own list. It also answers
 * the request of an app for a role of Android. This request shows no page, because the TV asks the user.
 */
public final class AtlHomeAccess extends Activity {
	private static final long POLL = 200;

	private final Handler handler = new Handler();
	private RoleManager roles;
	private TextView title;
	private ListView list;

	public static boolean handles(Intent intent) {
		if (intent.getComponent() != null)
			return false;
		return RoleManager.ACTION_REQUEST_ROLE.equals(intent.getAction())
		    || (Settings.ACTION_HOME_SETTINGS.equals(intent.getAction()) && AtlTizenApps.isLauncher());
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		roles = getSystemService(RoleManager.class);
		if (RoleManager.ACTION_REQUEST_ROLE.equals(getIntent().getAction())) {
			String role = getIntent().getStringExtra(Intent.EXTRA_ROLE_NAME);
			boolean possible = RoleManager.ROLE_HOME.equals(role) && AtlTizenApps.isLauncher();
			if (!possible || roles.isRoleHeld(role)) {
				setResult(possible ? RESULT_OK : RESULT_CANCELED);
				finish();
				return;
			}
			AtlTizenApps.selectHome(true);
			waitFor(true);
			return;
		}
		if (AtlTizenApps.openHomePage()) {
			end(roles.isRoleHeld(RoleManager.ROLE_HOME));
			return;
		}

		LinearLayout layout = new LinearLayout(this);
		layout.setOrientation(LinearLayout.VERTICAL);
		layout.setBackgroundColor(AtlBar.PAGE);
		layout.setPadding(48, 32, 48, 32);
		title = new TextView(this);
		title.setTextSize(26);
		AtlBar.style(title, true, Color.WHITE);
		boolean held = selected(true);
		boolean samsung = selected(false);
		title.setText(held || samsung ? "Home app" : "Home app: " + AtlTizenApps.homeLabel());
		title.setPadding(32, 0, 32, 24);
		layout.addView(title);

		String own = getApplicationInfo().loadLabel(getPackageManager()).toString();
		String[] labels = {own + (held ? " (selected)" : ""), "Samsung Home" + (samsung ? " (selected)" : "")};
		list = new ListView(this);
		list.setAdapter(new ArrayAdapter<String>(this, 0, labels) {
			@Override
			public View getView(int position, View convertView, ViewGroup parent) {
				TextView row = new TextView(AtlHomeAccess.this);
				row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
				AtlBar.style(row, false, Color.WHITE);
				row.setPadding(32, 20, 32, 20);
				row.setText(getItem(position));
				return row;
			}
		});
		list.setOnItemClickListener((parent, view, position, id) -> select(position == 0));
		layout.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
		setContentView(layout);
		list.requestFocus();
	}

	/** Both are false when another launcher is the Home app. */
	private boolean selected(boolean own) {
		return own ? roles.isRoleHeld(RoleManager.ROLE_HOME) : AtlTizenApps.isSamsungHome();
	}

	private void select(boolean own) {
		if (selected(own)) {
			end(own);
			return;
		}
		title.setText("Changing the Home app…");
		list.setEnabled(false);
		AtlTizenApps.selectHome(own);
		waitFor(own);
	}

	/** The change ends with an answer of the System service or after the time limit of the host. */
	private void waitFor(boolean own) {
		if (selected(own))
			end(own);
		else if (AtlTizenApps.isHomeChanging())
			handler.postDelayed(() -> waitFor(own), POLL);
		else
			end(roles.isRoleHeld(RoleManager.ROLE_HOME));
	}

	private void end(boolean held) {
		setResult(held ? RESULT_OK : RESULT_CANCELED);
		finish();
	}

	@Override
	protected void onDestroy() {
		handler.removeCallbacksAndMessages(null);
		super.onDestroy();
	}
}
