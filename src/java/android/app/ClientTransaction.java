package android.app;

import android.content.Intent;
import java.util.ArrayList;

final class ClientTransaction {
	static final int UNDEFINED = -1;
	static final int PRE_ON_CREATE = 0;
	static final int ON_CREATE = 1;
	static final int ON_START = 2;
	static final int ON_RESUME = 3;
	static final int ON_PAUSE = 4;
	static final int ON_STOP = 5;
	static final int ON_DESTROY = 6;
	static final int ON_RESTART = 7;

	private static final int DESTRUCTION_PENALTY = 10;
	private static final int[] ON_RESUME_PRE_EXCUTION_STATES = new int[] {ON_START, ON_PAUSE};

	private static final int LAUNCH = 0;
	private static final int NEW_INTENT = 1;
	private static final int RESULT = 2;
	private static final int RESUME = 3;
	private static final int PAUSE = 4;
	private static final int STOP = 5;
	private static final int DESTROY = 6;
	private static final int START = 7;

	static final class Item {
		final int kind;
		ArrayList<ActivityRecord.Result> results;
		ArrayList<Intent> intents;
		boolean resume;
		boolean finished;
		boolean userLeaving;
		boolean dontReport;
		ActivityOptions options;

		Item(int kind) {
			this.kind = kind;
		}

		int getPostExecutionState() {
			return kind == NEW_INTENT && resume ? ON_RESUME : UNDEFINED;
		}

		int getTargetState() {
			switch (kind) {
				case RESUME:
					return ON_RESUME;
				case PAUSE:
					return ON_PAUSE;
				case STOP:
					return ON_STOP;
				case DESTROY:
					return ON_DESTROY;
				case START:
					return ON_START;
				default:
					return UNDEFINED;
			}
		}
	}

	static Item LaunchActivityItem(ArrayList<ActivityRecord.Result> pendingResults, ArrayList<Intent> pendingNewIntents, ActivityOptions activityOptions) {
		Item item = new Item(LAUNCH);
		item.results = pendingResults != null ? new ArrayList<>(pendingResults) : null;
		item.intents = pendingNewIntents != null ? new ArrayList<>(pendingNewIntents) : null;
		item.options = activityOptions;
		return item;
	}

	static Item NewIntentItem(ArrayList<Intent> intents, boolean resume) {
		Item item = new Item(NEW_INTENT);
		item.intents = new ArrayList<>(intents);
		item.resume = resume;
		return item;
	}

	static Item ActivityResultItem(ArrayList<ActivityRecord.Result> results) {
		Item item = new Item(RESULT);
		item.results = new ArrayList<>(results);
		return item;
	}

	static Item ResumeActivityItem() {
		return new Item(RESUME);
	}

	static Item PauseActivityItem(boolean finished, boolean userLeaving, boolean dontReport) {
		Item item = new Item(PAUSE);
		item.finished = finished;
		item.userLeaving = userLeaving;
		item.dontReport = dontReport;
		return item;
	}

	static Item StopActivityItem() {
		return new Item(STOP);
	}

	static Item DestroyActivityItem(boolean finished) {
		Item item = new Item(DESTROY);
		item.finished = finished;
		return item;
	}

	static Item StartActivityItem(ActivityOptions activityOptions) {
		Item item = new Item(START);
		item.options = activityOptions;
		return item;
	}

	final ActivityRecord token;
	private final ArrayList<Item> callbacks = new ArrayList<>();
	private Item lifecycleStateRequest;

	ClientTransaction(ActivityRecord token) {
		this.token = token;
	}

	void addCallback(Item item) {
		callbacks.add(item);
	}

	void setLifecycleStateRequest(Item item) {
		lifecycleStateRequest = item;
	}

	static void schedule(final ClientTransaction transaction) {
		ActivityTaskSupervisor.handler().post(new Runnable() {
			@Override
			public void run() {
				ActivityTaskSupervisor.windowsChanged();
				transaction.execute();
				ActivityTaskSupervisor.windowsChanged();
			}
		});
	}

	private void execute() {
		if (token.lifecycleState == ON_DESTROY)
			return;
		executeCallbacks();
		executeLifecycleState();
	}

	private void executeCallbacks() {
		if (callbacks.isEmpty())
			return;
		int finalState = lifecycleStateRequest != null ? lifecycleStateRequest.getTargetState() : UNDEFINED;
		int lastCallbackRequestingState = lastCallbackRequestingState();
		for (int i = 0; i < callbacks.size(); ++i) {
			Item item = callbacks.get(i);
			int postExecutionState = item.getPostExecutionState();
			if (token.activity != null) {
				int closestPreExecutionState = getClosestPreExecutionState(postExecutionState);
				if (closestPreExecutionState != UNDEFINED)
					cycleToPath(closestPreExecutionState, false);
			}
			executeItem(item);
			if (postExecutionState != UNDEFINED && token.activity != null) {
				boolean shouldExcludeLastTransition = i == lastCallbackRequestingState && finalState == postExecutionState;
				cycleToPath(postExecutionState, shouldExcludeLastTransition);
			}
		}
	}

	private void executeLifecycleState() {
		if (lifecycleStateRequest == null || token.activity == null)
			return;
		cycleToPath(lifecycleStateRequest.getTargetState(), true);
		executeItem(lifecycleStateRequest);
	}

	private void executeItem(Item item) {
		switch (item.kind) {
			case LAUNCH:
				ActivityThread.handleLaunchActivity(token, item.results, item.intents, item.options);
				break;
			case NEW_INTENT:
				ActivityThread.handleNewIntent(token, item.intents);
				break;
			case RESULT:
				ActivityThread.handleSendResult(token, item.results);
				break;
			case RESUME:
				ActivityThread.handleResumeActivity(token, true);
				ActivityClient.activityResumed(token);
				break;
			case PAUSE:
				ActivityThread.handlePauseActivity(token, item.finished, item.userLeaving);
				if (!item.dontReport)
					ActivityClient.activityPaused(token);
				break;
			case STOP:
				ActivityThread.handleStopActivity(token);
				ActivityThread.reportStop(token);
				break;
			case DESTROY:
				ActivityThread.handleDestroyActivity(token, item.finished);
				break;
			case START:
				ActivityThread.handleStartActivity(token, item.options);
				break;
		}
	}

	private int lastCallbackRequestingState() {
		int lastRequestedState = UNDEFINED;
		int lastRequestingCallback = -1;
		for (int i = callbacks.size() - 1; i >= 0; i--) {
			int postExecutionState = callbacks.get(i).getPostExecutionState();
			if (postExecutionState != UNDEFINED) {
				if (lastRequestedState == UNDEFINED || lastRequestedState == postExecutionState) {
					lastRequestedState = postExecutionState;
					lastRequestingCallback = i;
				} else {
					break;
				}
			}
		}
		return lastRequestingCallback;
	}

	private void cycleToPath(int finish, boolean excludeLastState) {
		ArrayList<Integer> path = getLifecyclePath(token.lifecycleState, finish, excludeLastState);
		for (int state : path) {
			switch (state) {
				case ON_CREATE:
					ActivityThread.handleLaunchActivity(token, null, null, null);
					break;
				case ON_START:
					ActivityThread.handleStartActivity(token, null);
					break;
				case ON_RESUME:
					ActivityThread.handleResumeActivity(token, false);
					break;
				case ON_PAUSE:
					ActivityThread.handlePauseActivity(token, false, false);
					break;
				case ON_STOP:
					ActivityThread.handleStopActivity(token);
					break;
				case ON_DESTROY:
					ActivityThread.handleDestroyActivity(token, false);
					break;
				case ON_RESTART:
					break;
				default:
					throw new IllegalArgumentException("Unexpected lifecycle state: " + state);
			}
		}
	}

	private int getClosestPreExecutionState(int postExecutionState) {
		switch (postExecutionState) {
			case UNDEFINED:
				return UNDEFINED;
			case ON_RESUME:
				return getClosestOfStates(ON_RESUME_PRE_EXCUTION_STATES);
			default:
				throw new UnsupportedOperationException("Pre-execution states for state: " + postExecutionState + " is not supported.");
		}
	}

	private int getClosestOfStates(int[] finalStates) {
		int currentState = token.lifecycleState;
		int closestState = UNDEFINED;
		for (int i = 0, shortestPath = Integer.MAX_VALUE, pathLength; i < finalStates.length; i++) {
			ArrayList<Integer> path = getLifecyclePath(currentState, finalStates[i], false);
			pathLength = path.size();
			if (path.contains(ON_DESTROY))
				pathLength += DESTRUCTION_PENALTY;
			if (shortestPath > pathLength) {
				shortestPath = pathLength;
				closestState = finalStates[i];
			}
		}
		return closestState;
	}

	static ArrayList<Integer> getLifecyclePath(int start, int finish, boolean excludeLastState) {
		if (start == UNDEFINED || finish == UNDEFINED)
			throw new IllegalArgumentException("Can't resolve lifecycle path for undefined state");
		if (start == ON_RESTART || finish == ON_RESTART)
			throw new IllegalArgumentException("Can't start or finish in intermittent RESTART state");
		if (finish == PRE_ON_CREATE && start != finish)
			throw new IllegalArgumentException("Can only start in pre-onCreate state");
		ArrayList<Integer> sequence = new ArrayList<>();
		if (finish >= start) {
			if (start == ON_START && finish == ON_STOP) {
				sequence.add(ON_STOP);
			} else {
				for (int i = start + 1; i <= finish; i++)
					sequence.add(i);
			}
		} else {
			if (start == ON_PAUSE && finish == ON_RESUME) {
				sequence.add(ON_RESUME);
			} else if (start <= ON_STOP && finish >= ON_START) {
				for (int i = start + 1; i <= ON_STOP; i++)
					sequence.add(i);
				sequence.add(ON_RESTART);
				for (int i = ON_START; i <= finish; i++)
					sequence.add(i);
			} else {
				for (int i = start + 1; i <= ON_DESTROY; i++)
					sequence.add(i);
				for (int i = ON_CREATE; i <= finish; i++)
					sequence.add(i);
			}
		}
		if (excludeLastState && sequence.size() != 0)
			sequence.remove(sequence.size() - 1);
		return sequence;
	}
}
