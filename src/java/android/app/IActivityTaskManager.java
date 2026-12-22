package android.app;

import android.os.Bundle;
import android.os.RemoteException;
import android.window.TaskSnapshot;

interface IActivityTaskManager {
	TaskSnapshot getTaskSnapshot(int taskId, boolean isLowResolution) throws RemoteException;

	Bundle getAssistContextExtras(int requestType) throws RemoteException;
}
