package test.junit;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioManager;
import android.media.SoundPool;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

public class SoundPoolTest extends InstrumentationTestCase {
	private Context context;
	private SoundPool pool;
	private final Map<Integer, Integer> loaded = Collections.synchronizedMap(new TreeMap<Integer, Integer>());
	private volatile Looper callbackLooper;

	@Override
	protected void setUp() {
		context = getInstrumentation().getTargetContext();
	}

	@Override
	protected void tearDown() {
		if (pool != null)
			pool.release();
	}

	private int resource(String name) {
		return context.getResources().getIdentifier(name, "raw", context.getPackageName());
	}

	private void listen() {
		pool.setOnLoadCompleteListener(new SoundPool.OnLoadCompleteListener() {
			@Override
			public void onLoadComplete(SoundPool source, int sample, int status) {
				callbackLooper = Looper.myLooper();
				loaded.put(source == pool ? sample : -1, status);
			}
		});
	}

	private void create(final int streams) {
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				pool = new SoundPool.Builder().setMaxStreams(streams).build();
				listen();
			}
		});
	}

	private void waitForLoads(final int count) throws Exception {
		Wait.until(count + " loads", new Wait() {
			@Override
			boolean done() {
				return loaded.size() >= count;
			}
		});
	}

	private int load(String name) throws Exception {
		int count = loaded.size();
		int sound = pool.load(context, resource(name), 1);
		waitForLoads(count + 1);
		assertEquals(Integer.valueOf(0), loaded.get(sound));
		return sound;
	}

	private int play(int sound, int priority, int loop) {
		return pool.play(sound, 1f, 1f, priority, loop, 1f);
	}

	private long timeUntilFree(final int sound, final int priority) throws Exception {
		long start = SystemClock.elapsedRealtime();
		Wait.until("a free stream", new Wait() {
			@Override
			boolean done() {
				return play(sound, priority, 0) != 0;
			}
		});
		return SystemClock.elapsedRealtime() - start;
	}

	private File file(String name, InputStream in) throws Exception {
		File file = new File(context.getCacheDir(), name);
		FileOutputStream out = new FileOutputStream(file);
		byte[] buffer = new byte[4096];
		int count;
		while ((count = in.read(buffer)) > 0)
			out.write(buffer, 0, count);
		out.close();
		in.close();
		return file;
	}

	public void testBuilderRefusesBadValues() {
		try {
			new SoundPool.Builder().setMaxStreams(0);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		try {
			new SoundPool.Builder().setAudioAttributes(null);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testSoundsLoadFromEachSource() throws Exception {
		create(1);
		File copy = file("copy.wav", context.getResources().openRawResource(resource("click")));
		assertEquals(1, pool.load(context, resource("click"), 1));
		AssetFileDescriptor asset = context.getAssets().openFd("click.wav");
		assertEquals(2, pool.load(asset, 1));
		asset.close();
		assertEquals(3, pool.load(copy.getPath(), 1));
		FileInputStream in = new FileInputStream(copy);
		assertEquals(4, pool.load(in.getFD(), 0, copy.length(), 1));
		in.close();
		waitForLoads(4);
		assertEquals("{1=0, 2=0, 3=0, 4=0}", loaded.toString());
		assertSame(Looper.getMainLooper(), callbackLooper);
	}

	public void testMissingSourceHasNoId() {
		create(1);
		assertEquals(0, pool.load((AssetFileDescriptor)null, 1));
		assertEquals(0, pool.load("/nonexistent/sound.wav", 1));
	}

	public void testBrokenFileReportsAnError() throws Exception {
		create(1);
		int sound = pool.load(file("broken.wav", new java.io.ByteArrayInputStream("only some text, no sound".getBytes())).getPath(), 1);
		waitForLoads(1);
		assertTrue(loaded.get(sound) != 0);
		assertEquals(0, play(sound, 9, 0));
	}

	public void testCallbackComesOnTheLooperOfThePool() throws Exception {
		final HandlerThread thread = new HandlerThread("pool");
		thread.start();
		new Handler(thread.getLooper()).post(new Runnable() {
			@Override
			public void run() {
				SoundPool created = new SoundPool(1, AudioManager.STREAM_MUSIC, 0);
				pool = created;
				listen();
				created.load(context, resource("click"), 1);
			}
		});
		waitForLoads(1);
		assertSame(thread.getLooper(), callbackLooper);
		thread.quit();
	}

	public void testUnknownSoundDoesNotPlay() {
		create(1);
		assertEquals(0, play(99, 1, 0));
		assertEquals(0, play(0, 1, 0));
	}

	public void testStreamIdsIncrease() throws Exception {
		create(2);
		int sound = load("long");
		assertEquals(1, play(sound, 1, -1));
		assertEquals(2, pool.play(sound, 2f, -1f, 1, -1, 20f));
	}

	public void testLowerPriorityDoesNotTakeAStream() throws Exception {
		create(1);
		int sound = load("long");
		assertEquals(1, play(sound, 1, -1));
		assertEquals(0, play(sound, 0, -1));
		assertEquals(2, play(sound, 1, -1));
	}

	public void testSetPriorityChangesTheOwnerOfTheStream() throws Exception {
		create(1);
		int sound = load("long");
		int stream = play(sound, 5, -1);
		assertEquals(0, play(sound, 1, 0));
		pool.setPriority(stream, 0);
		assertTrue(play(sound, 1, 0) != 0);
	}

	public void testStopFreesTheStream() throws Exception {
		create(1);
		int sound = load("long");
		int stream = play(sound, 5, -1);
		assertEquals(0, play(sound, 1, 0));
		pool.stop(stream);
		timeUntilFree(sound, 1);
	}

	public void testStreamIsFreeAtTheEndOfTheSound() throws Exception {
		create(1);
		int sound = load("long");
		assertTrue(play(sound, 5, 0) != 0);
		long normal = timeUntilFree(sound, 1);
		assertTrue("normal " + normal, normal >= 1000);
		pool.play(sound, 1f, 1f, 5, 0, 2f);
		long fast = timeUntilFree(sound, 1);
		assertTrue("normal " + normal + ", fast " + fast, fast < normal * 3 / 4);
	}

	public void testSetLoopZeroEndsAPausedSound() throws Exception {
		create(1);
		int sound = load("long");
		int stream = play(sound, 5, -1);
		pool.pause(stream);
		pool.setLoop(stream, 0);
		pool.resume(stream);
		timeUntilFree(sound, 1);
	}

	public void testSetLoopDoesNotExtendAPlayingSound() throws Exception {
		create(1);
		int sound = load("long");
		int stream = play(sound, 5, 0);
		SystemClock.sleep(400);
		pool.setLoop(stream, -1);
		timeUntilFree(sound, 1);
	}

	public void testStreamCallsTakeEachId() throws Exception {
		create(1);
		int stream = play(load("long"), 1, -1);
		for (int id : new int[] {stream, 12345}) {
			pool.pause(id);
			pool.resume(id);
			pool.setVolume(id, 0.3f, 0.6f);
			pool.setRate(id, 2f);
			pool.setLoop(id, 3);
			pool.setPriority(id, 1);
			pool.stop(id);
		}
		pool.autoPause();
		pool.autoResume();
	}

	public void testUnloadedSoundDoesNotPlay() throws Exception {
		create(1);
		int sound = load("click");
		assertTrue(pool.unload(sound));
		assertFalse(pool.unload(sound));
		assertFalse(pool.unload(99));
		assertEquals(0, play(sound, 1, 0));
	}

	public void testUnloadBeforeTheLoadGivesAnError() throws Exception {
		create(1);
		for (int i = 0; i < 4; i++)
			pool.load(context, resource("long"), 1);
		int sound = pool.load(context, resource("click"), 1);
		assertTrue(pool.unload(sound));
		waitForLoads(5);
		assertEquals(Integer.valueOf(-19), loaded.get(sound));
		assertEquals(0, play(sound, 9, 0));
	}

	public void testReleasedPoolDoesNothing() throws Exception {
		create(1);
		int sound = load("click");
		pool.release();
		assertEquals(0, play(sound, 9, 0));
		assertEquals(0, pool.load(context, resource("click"), 1));
		assertFalse(pool.unload(sound));
		pool.stop(1);
		pool.release();
	}
}
