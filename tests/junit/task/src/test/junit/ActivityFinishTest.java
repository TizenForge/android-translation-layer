package test.junit;

import android.app.Activity;
import android.content.Intent;
import test.junit.TaskActivity.OtherAffinity;
import test.junit.TaskActivity.SingleInstance;
import test.junit.TaskActivity.Standard;
import test.junit.TaskActivity.Translucent;
import test.junit.TaskActivity.TranslucentInstance;

public class ActivityFinishTest extends TaskCase {
	private static final int OK = Activity.RESULT_OK;

	public void testBackFinishesTheActivity() {
		startStandardOn("Root1", "Standard1", 1);
		pressBack();
		awaitEvents("Standard1.back," + closed("Standard1", "Root1", 0));
	}

	public void testBackInASingleInstanceReturnsToTheCaller() {
		start(SingleInstance.class, 1);
		awaitEvents(opened("Root1", "SingleInstance1", 1));
		pressBack();
		awaitEvents("SingleInstance1.back," + closed("SingleInstance1", "Root1", 0));
	}

	public void testResultComesBeforeRestart() {
		startForResult(Standard.class, 3, 0);
		awaitEvents(opened("Root1", "Standard1", 3));
		finishWithResult("Standard1", OK);
		awaitEvents("Standard1.pause:true,Root1.result:3/-1,Root1.restart,Root1.start,Root1.resume:0,Standard1.stop:true,Standard1.destroy:true");
	}

	public void testSingleInstanceForAResultStaysInTheTask() {
		startForResult(SingleInstance.class, 5, 0);
		awaitEvents(opened("Root1", "SingleInstance1", 5));
		assertTasks("Root1:t1r,SingleInstance1:t1");
		finishWithResult("SingleInstance1", OK);
		awaitEvents("SingleInstance1.pause:true,Root1.result:5/-1,Root1.restart,Root1.start,Root1.resume:0,SingleInstance1.stop:true,SingleInstance1.destroy:true");
	}

	public void testNewTaskCancelsTheResultAtOnce() {
		startForResult(Standard.class, 7, Intent.FLAG_ACTIVITY_NEW_TASK);
		awaitEvents("Root1.pause:false,Root1.result:7/0,Root1.resume:0," + opened("Root1", "Standard1", 7));
		assertTasks("Root1:t1r,Standard1:t1");
		finishWithResult("Standard1", OK);
		awaitEvents(closed("Standard1", "Root1", 0));
	}

	public void testResultOfACoveredActivityWaitsForTheCaller() {
		startForResult(Standard.class, 9, 0);
		awaitEvents(opened("Root1", "Standard1", 9));
		start(SingleInstance.class, 10);
		awaitEvents(opened("Standard1", "SingleInstance1", 10));
		finishWithResult("Standard1", OK);
		awaitEvents("Standard1.destroy:true");
		finish("SingleInstance1");
		awaitEvents("SingleInstance1.pause:true,Root1.result:9/-1,Root1.restart,Root1.start,Root1.resume:0,SingleInstance1.stop:true,SingleInstance1.destroy:true");
	}

	private void checkTranslucent(Class<? extends TaskActivity> type, String name, String tasks) {
		start(type, 1);
		awaitEvents("Root1.pause:false," + name + ".create:1," + name + ".start," + name + ".resume:1");
		assertTasks(tasks);
		finish(name);
		awaitEvents(name + ".pause:true,Root1.resume:0," + name + ".stop:true," + name + ".destroy:true");
	}

	public void testTranslucentActivityDoesNotStopTheOneBelow() {
		checkTranslucent(Translucent.class, "Translucent1", "Root1:t1r,Translucent1:t1");
	}

	public void testTranslucentTaskDoesNotStopTheTaskBelow() {
		checkTranslucent(TranslucentInstance.class, "TranslucentInstance1", "Root1:t1r,TranslucentInstance1:t2r");
	}

	public void testFinishOfTheRootKeepsTheTask() {
		startStandardOn("Root1", "Standard1", 1);
		finish("Root1");
		awaitEvents("Root1.destroy:true");
		assertTasks("Standard1:t1r");
	}

	public void testFinishOfTheLastActivityShowsTheTaskBelow() {
		startStandardOn("Root1", "Standard1", 1);
		start(OtherAffinity.class, 2, Intent.FLAG_ACTIVITY_NEW_TASK);
		awaitEvents(opened("Standard1", "OtherAffinity1", 2));
		finish("OtherAffinity1");
		awaitEvents(closed("OtherAffinity1", "Standard1", 1));
	}
}
