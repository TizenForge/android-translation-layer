package test.junit;

import android.app.Fragment;
import android.content.Context;
import android.os.Bundle;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

public class PageFragment extends Fragment {
	static final EventLog events = new EventLog();
	private boolean destroyed;
	private boolean detachedFromActivity;
	private String restoredState = "none";
	int saves;

	static PageFragment of(String label) {
		PageFragment page = new PageFragment();
		page.setLabel(label);
		return page;
	}

	void setLabel(String label) {
		Bundle arguments = new Bundle();
		arguments.putString("label", label);
		setArguments(arguments);
	}

	String label() {
		return getArguments() == null ? getTag() : getArguments().getString("label");
	}

	boolean isDestroyed() {
		return destroyed;
	}

	boolean isDetachedFromActivity() {
		return detachedFromActivity;
	}

	String restoredState() {
		return restoredState;
	}

	void note(String event) {
		events.add(label() + "." + event);
	}

	static String saved(Bundle state) {
		return state == null ? "null" : String.valueOf(state.getInt("saves"));
	}

	@Override
	public void onInflate(Context context, AttributeSet attributes, Bundle state) {
		super.onInflate(context, attributes, state);
		events.add("inflate:" + attributes.getAttributeValue("http://schemas.android.com/apk/res/android", "tag") + ":" + saved(state));
	}

	@Override
	public void onCreate(Bundle state) {
		super.onCreate(state);
		saves = state == null ? 0 : state.getInt("saves");
		note("create");
	}

	@Override
	public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle state) {
		note("view");
		TextView text = new TextView(getActivity());
		text.setText(label());
		return text;
	}

	@Override
	public void onViewStateRestored(Bundle state) {
		super.onViewStateRestored(state);
		restoredState = saved(state);
	}

	@Override
	public void onStart() {
		super.onStart();
		note("start");
	}

	@Override
	public void onResume() {
		super.onResume();
		note("resume");
	}

	@Override
	public void onPause() {
		super.onPause();
		note("pause");
	}

	@Override
	public void onStop() {
		super.onStop();
		note("stop");
	}

	@Override
	public void onSaveInstanceState(Bundle state) {
		super.onSaveInstanceState(state);
		state.putInt("saves", saves + 1);
	}

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		note("destroyView");
	}

	@Override
	public void onDestroy() {
		super.onDestroy();
		destroyed = true;
		note("destroy");
	}

	@Override
	public void onDetach() {
		super.onDetach();
		detachedFromActivity = true;
		note("detach");
	}

	@Override
	public void onHiddenChanged(boolean hidden) {
		note("hidden:" + hidden + ":" + (getView() == null ? "none" : getView().getVisibility() == View.GONE ? "gone" : "visible"));
	}
}
