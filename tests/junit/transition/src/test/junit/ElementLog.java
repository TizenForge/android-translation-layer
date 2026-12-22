package test.junit;

import android.app.SharedElementCallback;
import android.view.View;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

class ElementLog extends SharedElementCallback {
	private final EventLog log;
	private final String name;

	ElementLog(EventLog log, String name) {
		this.log = log;
		this.name = name;
	}

	private void add(String event, List<String> names, List<View> elements) {
		StringBuilder bounds = new StringBuilder();
		for (View element : elements)
			bounds.append(" at ").append(TransitionCase.bounds(element));
		log.add(name + "." + event + names + bounds);
	}

	@Override
	public void onSharedElementStart(List<String> names, List<View> elements, List<View> snapshots) {
		add("start", names, elements);
	}

	@Override
	public void onSharedElementEnd(List<String> names, List<View> elements, List<View> snapshots) {
		add("end", names, elements);
	}

	@Override
	public void onRejectSharedElements(List<View> rejected) {
		log.add(name + ".reject" + rejected.size());
	}

	@Override
	public void onMapSharedElements(List<String> names, Map<String, View> elements) {
		log.add(name + ".map" + names + new TreeSet<String>(elements.keySet()));
	}

	@Override
	public void onSharedElementsArrived(List<String> names, List<View> elements, OnSharedElementsReadyListener listener) {
		log.add(name + ".arrived" + names);
		super.onSharedElementsArrived(names, elements, listener);
	}
}
