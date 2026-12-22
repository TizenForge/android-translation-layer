package test.junit;

import android.content.Intent;
import test.junit.TaskActivity.PerTask;
import test.junit.TaskActivity.SingleInstance;
import test.junit.TaskActivity.SingleTask;
import test.junit.TaskActivity.SingleTop;
import test.junit.TaskActivity.Standard;

public class LaunchModeTest extends TaskCase {
	public void testStandardMakesANewInstance() {
		startStandardOn("Root1", "Standard1", 1);
		startStandardOn("Standard1", "Standard2", 2);
		assertTasks("Root1:t1r,Standard1:t1,Standard2:t1");
	}

	public void testSingleTopOnTopGetsTheNewIntent() {
		start(SingleTop.class, 1);
		awaitEvents(opened("Root1", "SingleTop1", 1));
		start(SingleTop.class, 2);
		awaitEvents("SingleTop1.pause:false,SingleTop1.newIntent:2,SingleTop1.resume:1");
		assertTasks("Root1:t1r,SingleTop1:t1");
	}

	public void testSingleInstanceHasItsOwnTask() {
		start(SingleInstance.class, 1);
		awaitEvents(opened("Root1", "SingleInstance1", 1));
		assertTasks("Root1:t1r,SingleInstance1:t2r");
		startStandardOn("SingleInstance1", "Standard1", 2);
		assertTasks("Root1:t1r,SingleInstance1:t2r,Standard1:t1");
		start(SingleInstance.class, 3);
		awaitEvents("Standard1.pause:false,SingleInstance1.restart,SingleInstance1.start,SingleInstance1.newIntent:3,SingleInstance1.resume:1,Standard1.stop:false");
		start(SingleInstance.class, 4);
		awaitEvents("SingleInstance1.pause:false,SingleInstance1.newIntent:4,SingleInstance1.resume:1");
	}

	public void testSingleTaskFinishesTheActivitiesAboveIt() {
		start(SingleInstance.class, 1);
		awaitEvents(opened("Root1", "SingleInstance1", 1));
		start(SingleTask.class, 2);
		awaitEvents(opened("SingleInstance1", "SingleTask1", 2));
		assertTasks("Root1:t1r,SingleInstance1:t2r,SingleTask1:t1");
		startStandardOn("SingleTask1", "Standard1", 3);
		start(SingleTask.class, 4);
		awaitEvents("Standard1.pause:true,SingleTask1.restart,SingleTask1.start,SingleTask1.newIntent:4,SingleTask1.resume:2,Standard1.stop:true,Standard1.destroy:true");
	}

	public void testSingleInstancePerTaskStartsATask() {
		start(PerTask.class, 1);
		awaitEvents(opened("Root1", "PerTask1", 1));
		startStandardOn("PerTask1", "Standard1", 2);
		assertTasks("Root1:t1r,PerTask1:t2r,Standard1:t2");
		start(PerTask.class, 3);
		awaitEvents("Standard1.pause:true,PerTask1.restart,PerTask1.start,PerTask1.newIntent:3,PerTask1.resume:1,Standard1.stop:true,Standard1.destroy:true");
	}

	public void testClearTopReplacesAStandardActivity() {
		startStandardOn("Root1", "Standard1", 1);
		start(SingleTop.class, 2);
		awaitEvents(opened("Standard1", "SingleTop1", 2));
		start(Standard.class, 3, Intent.FLAG_ACTIVITY_CLEAR_TOP);
		awaitEvents("SingleTop1.pause:true,Standard1.destroy:true,Standard2.create:3,Standard2.start,Standard2.resume:3,SingleTop1.stop:true,SingleTop1.destroy:true");
		assertTasks("Root1:t1r,Standard2:t1");
	}

	public void testClearTopWithSingleTopKeepsTheActivity() {
		startStandardOn("Root1", "Standard1", 1);
		start(SingleTop.class, 2);
		awaitEvents(opened("Standard1", "SingleTop1", 2));
		start(Standard.class, 3, Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
		awaitEvents("SingleTop1.pause:true,Standard1.restart,Standard1.start,Standard1.newIntent:3,Standard1.resume:1,SingleTop1.stop:true,SingleTop1.destroy:true");
	}

	public void testClearTopCancelsTheResultOfTheFinishedActivity() {
		startStandardOn("Root1", "Standard1", 1);
		startForResult(SingleTop.class, 7, 0);
		awaitEvents(opened("Standard1", "SingleTop1", 7));
		start(Standard.class, 3, Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
		awaitEvents("SingleTop1.pause:true,Standard1.result:7/0,Standard1.restart,Standard1.start,Standard1.newIntent:3,Standard1.resume:1,SingleTop1.stop:true,SingleTop1.destroy:true");
	}

	public void testReorderToFrontKeepsBothActivities() {
		startStandardOn("Root1", "Standard1", 1);
		start(SingleTop.class, 2);
		awaitEvents(opened("Standard1", "SingleTop1", 2));
		start(Standard.class, 3, Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
		awaitEvents("SingleTop1.pause:false,Standard1.restart,Standard1.start,Standard1.newIntent:3,Standard1.resume:1,SingleTop1.stop:false");
		finish("Standard1");
		awaitEvents(closed("Standard1", "SingleTop1", 2));
	}
}
