package test.junit;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class LogActivity extends Activity {
	private static final Map<String, EventLog> logs = new HashMap<String, EventLog>();
	private static final List<LogActivity> created = new ArrayList<LogActivity>();
	String name;

	static EventLog log(String name) {
		synchronized (logs) {
			EventLog log = logs.get(name);
			if (log == null) {
				log = new EventLog();
				logs.put(name, log);
			}
			return log;
		}
	}

	static void reset() {
		synchronized (logs) {
			logs.clear();
			created.clear();
		}
	}

	static List<LogActivity> created() {
		synchronized (logs) {
			return new ArrayList<LogActivity>(created);
		}
	}

	static LogActivity last(String name) {
		List<LogActivity> all = created();
		for (int i = all.size() - 1; i >= 0; i--) {
			if (all.get(i).name.equals(name))
				return all.get(i);
		}
		return null;
	}

	static Intent intent(Context context, Class<? extends LogActivity> type, String name) {
		return new Intent(context, type).putExtra("name", name);
	}

	private static String saved(Bundle state) {
		return state == null ? "null" : String.valueOf(state.getInt("saved"));
	}

	void add(String event) {
		log(name).add(event);
	}

	@Override
	protected void onCreate(Bundle state) {
		name = getIntent().getStringExtra("name");
		if (name == null)
			name = getClass().getSimpleName();
		synchronized (logs) {
			created.add(this);
		}
		add("create:" + saved(state));
		super.onCreate(state);
	}

	@Override
	protected void onStart() {
		super.onStart();
		add("start");
	}

	@Override
	protected void onRestart() {
		super.onRestart();
		add("restart");
	}

	@Override
	protected void onRestoreInstanceState(Bundle state) {
		super.onRestoreInstanceState(state);
		add("restore:" + saved(state));
	}

	@Override
	protected void onPostCreate(Bundle state) {
		super.onPostCreate(state);
		add("postCreate:" + saved(state));
	}

	@Override
	protected void onNewIntent(Intent intent) {
		super.onNewIntent(intent);
		add("newIntent:" + intent.getIntExtra("n", 0));
	}

	@Override
	protected void onActivityResult(int request, int result, Intent data) {
		super.onActivityResult(request, result, data);
		add("result:" + request + ":" + result + (data == null ? "" : ":" + data.getIntExtra("x", -1)));
	}

	@Override
	protected void onResume() {
		super.onResume();
		add("resume");
	}

	@Override
	protected void onPause() {
		super.onPause();
		add("pause");
	}

	@Override
	protected void onStop() {
		super.onStop();
		add("stop");
	}

	@Override
	protected void onSaveInstanceState(Bundle state) {
		super.onSaveInstanceState(state);
		state.putInt("saved", 42);
		add("save");
	}

	@Override
	protected void onDestroy() {
		super.onDestroy();
		add("destroy");
	}
}
