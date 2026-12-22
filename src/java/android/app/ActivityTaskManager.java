package android.app;

import android.os.Bundle;
import android.window.TaskSnapshot;

public class ActivityTaskManager {
	public static final int INVALID_TASK_ID = -1;
	public static final int INVALID_STACK_ID = -1;
	public static final int INVALID_WINDOWING_MODE = -1;

	private static final IActivityTaskManager service = new IActivityTaskManager() {
		@Override
		public TaskSnapshot getTaskSnapshot(int taskId, boolean isLowResolution) {
			return null;
		}

		@Override
		public Bundle getAssistContextExtras(int requestType) {
			return null;
		}
	};

	public static IActivityTaskManager getService() {
		return service;
	}
}
