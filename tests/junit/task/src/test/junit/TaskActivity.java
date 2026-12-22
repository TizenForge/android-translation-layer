package test.junit;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class TaskActivity extends Activity {
	static final EventLog events = new EventLog();
	static final Map<String, TaskActivity> live = new LinkedHashMap<String, TaskActivity>();
	private static final Map<String, Integer> counts = new HashMap<String, Integer>();
	private static final List<Integer> tasks = new ArrayList<Integer>();
	static volatile TaskActivity top;
	String name;

	static void reset() {
		events.clear();
		counts.clear();
		tasks.clear();
		top = null;
	}

	static String describeTasks() {
		StringBuilder all = new StringBuilder();
		for (TaskActivity activity : live.values())
			all.append(all.length() == 0 ? "" : ",").append(activity.name).append(':').append(activity.describeTask());
		return all.toString();
	}

	private String describeTask() {
		int id = getTaskId();
		if (!tasks.contains(id))
			tasks.add(id);
		return "t" + (tasks.indexOf(id) + 1) + (isTaskRoot() ? "r" : "");
	}

	private void add(String event) {
		events.add(name + "." + event);
	}

	private static int number(Intent intent) {
		return intent.getIntExtra("n", 0);
	}

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		String type = getClass().getSimpleName();
		Integer count = counts.get(type);
		counts.put(type, count == null ? 1 : count + 1);
		name = type + counts.get(type);
		live.put(name, this);
		describeTask();
		add("create:" + number(getIntent()));
	}

	@Override
	protected void onNewIntent(Intent intent) {
		super.onNewIntent(intent);
		add("newIntent:" + number(intent));
	}

	@Override
	protected void onActivityResult(int request, int result, Intent data) {
		add("result:" + request + "/" + result);
	}

	@Override
	protected void onRestart() {
		super.onRestart();
		add("restart");
	}

	@Override
	protected void onStart() {
		super.onStart();
		add("start");
	}

	@Override
	protected void onResume() {
		super.onResume();
		top = this;
		add("resume:" + number(getIntent()));
	}

	@Override
	protected void onPause() {
		super.onPause();
		if (top == this)
			top = null;
		add("pause:" + isFinishing());
	}

	@Override
	protected void onStop() {
		super.onStop();
		add("stop:" + isFinishing());
	}

	@Override
	protected void onDestroy() {
		super.onDestroy();
		live.remove(name);
		add("destroy:" + isFinishing());
	}

	@Override
	public void onBackPressed() {
		add("back");
		super.onBackPressed();
	}

	public static class Root extends TaskActivity {
	}

	public static class Standard extends TaskActivity {
	}

	public static class SingleTop extends TaskActivity {
	}

	public static class SingleTask extends TaskActivity {
	}

	public static class SingleInstance extends TaskActivity {
	}

	public static class TranslucentInstance extends TaskActivity {
	}

	public static class PerTask extends TaskActivity {
	}

	public static class OtherAffinity extends TaskActivity {
	}

	public static class NoHistory extends TaskActivity {
	}

	public static class Translucent extends TaskActivity {
	}
}
