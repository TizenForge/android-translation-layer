package test.junit;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Process;
import android.test.AndroidTestCase;
import java.util.Arrays;
import java.util.List;

public class ActivityManagerTest extends AndroidTestCase {
	private static final long MEBIBYTE = 1 << 20;
	private ActivityManager manager;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		manager = (ActivityManager)getContext().getSystemService(Context.ACTIVITY_SERVICE);
	}

	public void testMemoryClassIsTheHeapLimit() {
		assertEquals(Runtime.getRuntime().maxMemory(), manager.getMemoryClass() * MEBIBYTE);
		assertTrue(manager.getLargeMemoryClass() >= manager.getMemoryClass());
		assertTrue(manager.getMemoryClass() > 64);
		assertFalse(manager.isLowRamDevice());
	}

	public void testMemoryInfo() {
		ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
		manager.getMemoryInfo(info);
		assertTrue(info.totalMem > 256 * MEBIBYTE);
		assertTrue(info.availMem > 0 && info.availMem <= info.totalMem);
		assertTrue(info.threshold > 0 && info.threshold < info.totalMem);
		assertFalse(info.lowMemory);
	}

	public void testOwnProcessIsRunning() {
		List<ActivityManager.RunningAppProcessInfo> processes = manager.getRunningAppProcesses();
		assertEquals(1, processes.size());
		ActivityManager.RunningAppProcessInfo info = processes.get(0);
		assertEquals(Process.myPid(), info.pid);
		assertEquals(Process.myUid(), info.uid);
		assertEquals(getContext().getPackageName(), info.processName);
		assertEquals("[" + getContext().getPackageName() + "]", Arrays.toString(info.pkgList));
	}

	public void testOwnMemoryState() {
		ActivityManager.RunningAppProcessInfo state = new ActivityManager.RunningAppProcessInfo();
		ActivityManager.getMyMemoryState(state);
		assertEquals(Process.myPid(), state.pid);
		assertNull(state.processName);
		assertNull(state.pkgList);
	}

	public void testNewProcessInfoHasNoImportance() {
		assertEquals(0, new ActivityManager.RunningAppProcessInfo("x", 1, null).importance);
	}
}
