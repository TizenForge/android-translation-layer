package test.junit;

import android.content.Intent;
import test.junit.TaskActivity.NoHistory;
import test.junit.TaskActivity.OtherAffinity;
import test.junit.TaskActivity.SingleTop;
import test.junit.TaskActivity.Standard;

public class TaskFlagsTest extends TaskCase {
	private static final int NEW_TASK = Intent.FLAG_ACTIVITY_NEW_TASK;

	private void openOtherTask() {
		start(OtherAffinity.class, 1, NEW_TASK);
		awaitEvents(opened("Root1", "OtherAffinity1", 1));
	}

	public void testNewTaskUsesTheAffinity() {
		openOtherTask();
		assertTasks("Root1:t1r,OtherAffinity1:t2r");
		start(Standard.class, 2, NEW_TASK);
		awaitEvents(opened("OtherAffinity1", "Standard1", 2));
		assertTasks("Root1:t1r,OtherAffinity1:t2r,Standard1:t1");
	}

	public void testNewTaskWithTheSameRootStartsNothing() {
		openOtherTask();
		start(OtherAffinity.class, 2, NEW_TASK);
		start(OtherAffinity.class, 3);
		awaitEvents(opened("OtherAffinity1", "OtherAffinity2", 3));
		assertTasks("Root1:t1r,OtherAffinity1:t2r,OtherAffinity2:t2");
	}

	public void testNewTaskWithTheSameRootBringsTheTaskToTheFront() {
		openOtherTask();
		start(OtherAffinity.class, 2);
		awaitEvents(opened("OtherAffinity1", "OtherAffinity2", 2));
		start(Standard.class, 3, NEW_TASK);
		awaitEvents(opened("OtherAffinity2", "Standard1", 3));
		start(OtherAffinity.class, 4, NEW_TASK);
		awaitEvents("Standard1.pause:false,OtherAffinity2.restart,OtherAffinity2.start,OtherAffinity2.resume:2,Standard1.stop:false");
	}

	public void testMultipleTaskAlwaysStartsATask() {
		start(Standard.class, 1, NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
		awaitEvents(opened("Root1", "Standard1", 1));
		assertTasks("Root1:t1r,Standard1:t2r");
	}

	public void testClearTaskFinishesTheOldTask() {
		startStandardOn("Root1", "Standard1", 1);
		start(SingleTop.class, 2);
		awaitEvents(opened("Standard1", "SingleTop1", 2));
		start(OtherAffinity.class, 3, NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
		awaitEvents(opened("SingleTop1", "OtherAffinity1", 3));
		start(Standard.class, 4, NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
		awaitEvents("SingleTop1.destroy:true,Standard1.destroy:true,Root1.destroy:true,OtherAffinity1.pause:false,Standard2.create:4,Standard2.start,Standard2.resume:4,OtherAffinity1.stop:false");
		assertTasks("OtherAffinity1:t2r,Standard2:t1r");
	}

	public void testClearTaskFinishesItsOwnTask() {
		startStandardOn("Root1", "Standard1", 1);
		start(SingleTop.class, 2, NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
		awaitEvents("Standard1.pause:true,Root1.destroy:true,SingleTop1.create:2,SingleTop1.start,SingleTop1.resume:2,Standard1.stop:true,Standard1.destroy:true");
		assertTasks("SingleTop1:t1r");
	}

	public void testFinishAndRemoveTask() {
		start(Standard.class, 1, NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
		awaitEvents(opened("Root1", "Standard1", 1));
		startStandardOn("Standard1", "Standard2", 2);
		finishAndRemoveTask("Standard2");
		awaitEvents(closed("Standard2", "Standard1", 1));
		startStandardOn("Standard1", "Standard3", 3);
		finishAndRemoveTask("Standard1");
		awaitEvents("Standard3.pause:true,Standard1.destroy:true,Root1.restart,Root1.start,Root1.resume:0,Standard3.stop:true,Standard3.destroy:true");
		assertTasks("Root1:t1r");
	}

	private void finishAndRemoveTask(String name) {
		final TaskActivity activity = at(name);
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.finishAndRemoveTask();
			}
		});
	}

	private boolean moveToBack(final boolean nonRoot) {
		final boolean[] moved = {false};
		onMain(new Runnable() {
			@Override
			public void run() {
				moved[0] = TaskActivity.top.moveTaskToBack(nonRoot);
			}
		});
		return moved[0];
	}

	public void testMoveTaskToBack() {
		openOtherTask();
		start(Standard.class, 2, NEW_TASK);
		awaitEvents(opened("OtherAffinity1", "Standard1", 2));
		assertFalse(moveToBack(false));
		assertTrue(moveToBack(true));
		awaitEvents("Standard1.pause:false,OtherAffinity1.restart,OtherAffinity1.start,OtherAffinity1.resume:1,Standard1.stop:false");
		start(Standard.class, 3, NEW_TASK);
		awaitEvents(opened("OtherAffinity1", "Standard2", 3));
		assertTasks("Root1:t1r,OtherAffinity1:t2r,Standard1:t1,Standard2:t1");
	}

	public void testNoHistoryActivityEndsWhenItIsLeft() {
		start(NoHistory.class, 1);
		awaitEvents(opened("Root1", "NoHistory1", 1));
		start(Standard.class, 2);
		awaitEvents(opened("NoHistory1", "Standard1", 2) + ",NoHistory1.destroy:true");
	}

	public void testNoHistoryFlagEndsTheActivityWhenItIsLeft() {
		start(Standard.class, 1, Intent.FLAG_ACTIVITY_NO_HISTORY);
		awaitEvents(opened("Root1", "Standard1", 1));
		start(SingleTop.class, 2);
		awaitEvents(opened("Standard1", "SingleTop1", 2) + ",Standard1.destroy:true");
	}
}
