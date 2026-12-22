package test.junit;

import android.media.AudioRouting;
import android.os.SystemClock;
import android.test.AndroidTestCase;

public class OpenSlTest extends AndroidTestCase {
	static {
		System.loadLibrary("confnative");
	}

	private static final int SUCCESS = 0;
	private static final int PRECONDITIONS_VIOLATED = 1;
	private static final int PARAMETER_INVALID = 2;
	private static final int BUFFER_INSUFFICIENT = 7;
	private static final int CONTENT_UNSUPPORTED = 9;
	private static final int FEATURE_UNSUPPORTED = 12;
	private static final int LOCATOR_BUFFER_QUEUE = 6;
	private static final int LOCATOR_SIMPLE_QUEUE = 0x800007BD;
	private static final int BIG_ENDIAN = 1;
	private static final int LITTLE_ENDIAN = 2;
	private static final int STOPPED = 1;
	private static final int PLAYING = 3;
	private static final int HALF_SECOND = 24000;
	private static final int SIGNED = 1;
	private static final int UNSIGNED = 2;
	private static final int FLOAT = 3;
	private static final int STREAM_TYPE = 0;
	private static final int PERFORMANCE_MODE = 1;
	private static final int UNKNOWN_KEY = 2;

	private static final String[] IIDS = {
		"3DCOMMIT", "80ad64350fdddb11199e0002a5d5c51b",
		"3DDOPPLER", "809a5cb4d2dddb1128b00002a5d5c51b",
		"3DGROUPING", "e044e8ebd2dddb1110b50002a5d5c51b",
		"3DLOCATION", "2080872bd3dddb11018a0002a5d5c51b",
		"3DMACROSCOPIC", "c0ae8950d3dddb11d39a0002a5d5c51b",
		"3DSOURCE", "007bbc70d3dddb1173a80002a5d5c51b",
		"AUDIODECODERCAPABILITIES", "a0a3e53fc6fcdb11ac940002a5d5c51b",
		"AUDIOENCODER", "7aafd5d71c35a641ec941ac95c71822c",
		"AUDIOENCODERCAPABILITIES", "40a3520fd1fcdb1193a90002a5d5c51b",
		"AUDIOIODEVICECAPABILITIES", "c04d56b2d3dddb1162bd0002a5d5c51b",
		"BASSBOOST", "20f23406d4dddb11fca00002a5d5c51b",
		"BUFFERQUEUE", "c09cc92bd4dddb11998d0002a5d5c51b",
		"DEVICEVOLUME", "604763e1e2f3db11a99c0002a5d5c51b",
		"DYNAMICINTERFACEMANAGEMENT", "4065936375f7db11c49c0002a5d5c51b",
		"DYNAMICSOURCE", "00c15cc58b03dc1145bb0002a5d5c51b",
		"EFFECTSEND", "00d2e756d4dddb11fbae0002a5d5c51b",
		"ENGINE", "60c2978dd4dddb118f950002a5d5c51b",
		"ENGINECAPABILITIES", "a0d02083d5dddb11b1a10002a5d5c51b",
		"ENVIRONMENTALREVERB", "f0d5e5c2bd946347ac9c4e234d06839e",
		"EQUALIZER", "0043ed0bd6dddb11348f0002a5d5c51b",
		"LED", "80cdc12cd6dddb117e800002a5d5c51b",
		"METADATAEXTRACTION", "801f5baad6dddb118eac0002a5d5c51b",
		"METADATATRAVERSAL", "c06236c4d6dddb11aba70002a5d5c51b",
		"MIDIMESSAGE", "20a8f4ddd6dddb1174b10002a5d5c51b",
		"MIDIMUTESOLO", "80af9e03d7dddb11029a0002a5d5c51b",
		"MIDITEMPO", "0074341fd7dddb11cea70002a5d5c51b",
		"MIDITIME", "e01da53dd7dddb1170af0002a5d5c51b",
		"MUTESOLO", "e0eb285ad7dddb1120820002a5d5c51b",
		"NULL", "ec7871ece1e53244f4a34657e6795210",
		"OBJECT", "60632179d7dddb1116ac0002a5d5c51b",
		"OUTPUTMIX", "600f7597d7dddb11b1920002a5d5c51b",
		"PITCH", "00eee8c7d7dddb112ca40002a5d5c51b",
		"PLAY", "c0d90befd7dddb1149bf0002a5d5c51b",
		"PLAYBACKRATE", "402a3b2edadddb1149a30002a5d5c51b",
		"PREFETCHSTATUS", "80ee412ad8dddb111fa40002a5d5c51b",
		"PRESETREVERB", "602d3847d8dddb113abf0002a5d5c51b",
		"RATEPITCH", "602eb661dadddb11b89e0002a5d5c51b",
		"RECORD", "a07a65c5dbdddb11f7820002a5d5c51b",
		"SEEK", "a03531d4dcdddb1158b40002a5d5c51b",
		"THREADSYNC", "406bacf6dcdddb112ea60002a5d5c51b",
		"VIBRA", "608d9a16dddddb113d920002a5d5c51b",
		"VIRTUALIZER", "002ccc37dddddb1177850002a5d5c51b",
		"VISUALIZATION", "a0266be4dddddb11fd8a0002a5d5c51b",
		"VOLUME", "e0ede809dedddb11f6b40002a5d5c51b",
		"ANDROIDEFFECT", "60da12aeac99df1156b40002a5d5c51b",
		"ANDROIDEFFECTCAPABILITIES", "606d4f6ae6b5df113bbb0002a5d5c51b",
		"ANDROIDEFFECTSEND", "c062e47b43bcdf1170860002a5d5c51b",
		"ANDROIDCONFIGURATION", "e0a7f689acbedf115c8b0002a5d5c51b",
		"ANDROIDSIMPLEBUFFERQUEUE", "40498e19d7c5df11a6a20002a5d5c51b",
		"ANDROIDBUFFERQUEUESOURCE", "60a4c17fc1eedf1106a30002a5d5c51b",
		"ANDROIDACOUSTICECHOCANCELLATION", "6014497b4d8de01161bd0002a5d5c51b",
		"ANDROIDAUTOMATICGAINCONTROL", "e0bf8a0a4c65e01126ba0002a5d5c51b",
		"ANDROIDNOISESUPPRESSION", "60b2b458068ee0118eaa0002a5d5c51b",
	};

	private static native String iid(int i);
	private static native int createEngine();
	private static native void destroyEngine();
	private static native int format(int type, int channels, int rate, int bits, int container, int mask, int endian, int representation);
	private static native int locator(int type, int buffers);
	private static native int playerWithout(int part);
	private static native int createPlayer(boolean withVolume);
	private static native void destroyPlayer();
	private static native int enqueue(int buffer, int frames);
	private static native int clear();
	private static native int registerCallback();
	private static native int callbacks();
	private static native int queueState(boolean index);
	private static native int queueStateWithoutResult();
	private static native int setState(int state);
	private static native int getState();
	private static native int position();
	private static native int setLevel(int level);
	private static native int level();
	private static native int maxLevel();
	private static native int levelWithoutResult();
	private static native int setMute(int mute);
	private static native int mute();
	private static native int setPan(int pan);
	private static native int pan();
	private static native int createConfiguredPlayer(boolean withConfiguration);
	private static native int realizePlayer();
	private static native int setConfiguration(int key, int value, int size);
	private static native int configurationSize(int key);
	private static native int configuration(int key, int size);
	private static native Object acquireProxy();
	private static native int acquireProxyResult(int type);
	private static native int releaseProxy(int type);
	private static native int enablePan(int enabled);
	private static native int panEnabled();

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		assertEquals(SUCCESS, createEngine());
	}

	@Override
	protected void tearDown() throws Exception {
		destroyPlayer();
		destroyEngine();
		super.tearDown();
	}

	private static void assertPcm(int expected, int channels, int rate, int bits, int container, int mask) {
		assertEquals(channels + " channels " + Integer.toHexString(mask) + ", " + rate + " Hz, " + bits + " bits in " + container, expected,
			format(2, channels, rate, bits, container, mask, LITTLE_ENDIAN, 0));
	}

	private static void assertMask(int expected, int channels, int... masks) {
		for (int mask : masks)
			assertPcm(expected, channels, 48000, 16, 16, mask);
	}

	private static void assertExtended(int expected, int channels, int bits, int mask, int representation) {
		assertEquals(channels + " channels, " + bits + " bits, representation " + representation, expected,
			format(4, channels, 48000, bits, bits, mask, LITTLE_ENDIAN, representation));
	}

	private static void enqueueHalfSeconds(int count) {
		for (int i = 0; i < count; i++)
			assertEquals(SUCCESS, enqueue(i, HALF_SECOND));
	}

	private static void awaitCallbacks(final int count) throws Exception {
		Wait.until(count + " callbacks", new Wait() {
			@Override
			boolean done() {
				return callbacks() >= count;
			}
		});
	}

	private static void awaitPosition(final int ms) throws Exception {
		Wait.until("position " + ms, new Wait() {
			@Override
			boolean done() {
				return position() >= ms;
			}
		});
	}

	private static void assertQueue(int count, int index) {
		assertEquals(count, queueState(false));
		assertEquals(index, queueState(true));
	}

	public void testInterfaceIds() {
		for (int i = 0; i < IIDS.length; i += 2)
			assertEquals(IIDS[i], IIDS[i + 1], iid(i / 2));
	}

	public void testPcmSampleSizes() {
		assertPcm(SUCCESS, 1, 48000, 8, 8, 4);
		assertPcm(SUCCESS, 2, 48000, 8, 8, 3);
		assertPcm(SUCCESS, 2, 48000, 16, 16, 3);
		assertPcm(SUCCESS, 2, 48000, 24, 24, 3);
		assertPcm(SUCCESS, 2, 48000, 32, 32, 3);
		assertPcm(CONTENT_UNSUPPORTED, 2, 48000, 24, 32, 3);
		assertPcm(CONTENT_UNSUPPORTED, 2, 48000, 12, 16, 3);
		assertPcm(CONTENT_UNSUPPORTED, 2, 48000, 8, 16, 3);
		assertPcm(CONTENT_UNSUPPORTED, 2, 48000, 20, 24, 3);
		assertPcm(PARAMETER_INVALID, 2, 48000, 0, 16, 3);
		assertPcm(PARAMETER_INVALID, 2, 48000, 20, 20, 3);
		assertPcm(PARAMETER_INVALID, 2, 48000, 28, 28, 3);
		assertPcm(PARAMETER_INVALID, 2, 48000, 16, 8, 3);
		assertPcm(PARAMETER_INVALID, 2, 48000, 16, 0, 3);
	}

	public void testPcmSampleRates() {
		for (int rate : new int[] {8000, 44100, 50000, 96000, 192000})
			assertPcm(SUCCESS, 2, rate, 16, 16, 3);
		assertPcm(CONTENT_UNSUPPORTED, 2, 7000, 16, 16, 3);
		assertPcm(CONTENT_UNSUPPORTED, 2, 384000, 16, 16, 3);
		assertPcm(PARAMETER_INVALID, 2, 0, 16, 16, 3);
	}

	public void testPcmByteOrder() {
		assertEquals(CONTENT_UNSUPPORTED, format(2, 2, 48000, 16, 16, 3, BIG_ENDIAN, 0));
		assertEquals(PARAMETER_INVALID, format(2, 2, 48000, 16, 16, 3, 0, 0));
	}

	public void testChannelMasksThatAndroidPlays() {
		assertMask(SUCCESS, 1, 0x4, 0x1, 0x2, 0x8);
		assertMask(SUCCESS, 2, 0x3, 0, 0x80000003, 0x80000005);
		assertMask(SUCCESS, 3, 0x7, 0xb);
		assertMask(SUCCESS, 4, 0x33, 0, 0xf, 0x603);
		assertMask(SUCCESS, 5, 0x37, 0x607);
		assertMask(SUCCESS, 6, 0x3f, 0, 0x60f);
		assertMask(SUCCESS, 7, 0x13f);
		assertMask(SUCCESS, 8, 0x63f);
	}

	public void testChannelMasksThatAndroidDoesNotPlay() {
		assertMask(CONTENT_UNSUPPORTED, 2, 0x5, 0x9, 0x101, 0x401, 0x801, 0x1001, 0x8001, 0x10001, 0x20001, 0x30000);
		assertMask(CONTENT_UNSUPPORTED, 3, 0xd, 0x13, 0x700);
		assertMask(CONTENT_UNSUPPORTED, 4, 0x1b);
		assertMask(CONTENT_UNSUPPORTED, 8, 0x33f);
		assertMask(CONTENT_UNSUPPORTED, 9, 0);
	}

	public void testChannelMaskMustHaveABitForEachChannel() {
		assertMask(PARAMETER_INVALID, 0, 0);
		assertMask(PARAMETER_INVALID, 2, 0x1, 0x7, 0x40001, 0x80000001, 0x80000007);
	}

	public void testExtendedPcmRepresentations() {
		assertExtended(SUCCESS, 2, 8, 3, UNSIGNED);
		assertExtended(SUCCESS, 2, 16, 3, SIGNED);
		assertExtended(SUCCESS, 2, 24, 3, SIGNED);
		assertExtended(SUCCESS, 2, 32, 3, SIGNED);
		assertExtended(SUCCESS, 2, 32, 3, FLOAT);
		assertExtended(SUCCESS, 1, 32, 4, FLOAT);
		assertExtended(SUCCESS, 6, 32, 0x3f, FLOAT);
		assertExtended(SUCCESS, 8, 32, 0x63f, FLOAT);
		assertExtended(SUCCESS, 8, 16, 0x63f, SIGNED);
		assertExtended(PARAMETER_INVALID, 2, 8, 3, SIGNED);
		assertExtended(PARAMETER_INVALID, 2, 16, 3, UNSIGNED);
		assertExtended(PARAMETER_INVALID, 2, 16, 3, FLOAT);
		assertExtended(PARAMETER_INVALID, 2, 64, 3, FLOAT);
		assertExtended(PARAMETER_INVALID, 2, 16, 3, 7);
	}

	public void testBufferQueueLocators() {
		assertEquals(SUCCESS, locator(LOCATOR_SIMPLE_QUEUE, 2));
		assertEquals(SUCCESS, locator(LOCATOR_BUFFER_QUEUE, 2));
		assertEquals(PARAMETER_INVALID, locator(LOCATOR_SIMPLE_QUEUE, 0));
	}

	public void testPlayerNeedsItsSourceAndSink() {
		assertEquals("source", PARAMETER_INVALID, playerWithout(0));
		assertEquals("source locator", CONTENT_UNSUPPORTED, playerWithout(1));
		assertEquals("source format", CONTENT_UNSUPPORTED, playerWithout(2));
		assertEquals("sink", PARAMETER_INVALID, playerWithout(3));
		assertEquals("sink locator", CONTENT_UNSUPPORTED, playerWithout(4));
	}

	public void testVolumeInterfaceMustBeRequested() {
		assertEquals(FEATURE_UNSUPPORTED, createPlayer(false));
		destroyPlayer();
		assertEquals(SUCCESS, createPlayer(true));
	}

	public void testVolumeLevel() {
		assertEquals(SUCCESS, createPlayer(true));
		assertEquals(0, level());
		assertEquals(0, maxLevel());
		assertEquals(SUCCESS, setLevel(-600));
		assertEquals(-600, level());
		assertEquals(PARAMETER_INVALID, setLevel(1));
		assertEquals(-600, level());
		assertEquals(SUCCESS, setLevel(Short.MIN_VALUE));
		assertEquals(Short.MIN_VALUE, level());
		assertEquals(PARAMETER_INVALID, levelWithoutResult());
	}

	public void testMuteIsABoolean() {
		assertEquals(SUCCESS, createPlayer(true));
		assertEquals(0, mute());
		assertEquals(SUCCESS, setMute(5));
		assertEquals(1, mute());
		assertEquals(SUCCESS, setMute(0));
		assertEquals(0, mute());
	}

	public void testStereoPosition() {
		assertEquals(SUCCESS, createPlayer(true));
		assertEquals(PARAMETER_INVALID, setPan(1001));
		assertEquals(SUCCESS, setPan(-500));
		assertEquals(-500, pan());
		assertEquals(0, panEnabled());
		assertEquals(SUCCESS, enablePan(7));
		assertEquals(1, panEnabled());
	}

	public void testQueueRefusesMissingData() {
		assertEquals(SUCCESS, createPlayer(true));
		assertEquals(PARAMETER_INVALID, enqueue(-1, 100));
		assertEquals(PARAMETER_INVALID, enqueue(0, 0));
		assertEquals(PARAMETER_INVALID, queueStateWithoutResult());
		assertQueue(0, 0);
	}

	public void testUnknownPlayStateIsRefused() {
		assertEquals(SUCCESS, createPlayer(true));
		assertEquals(PARAMETER_INVALID, setState(99));
		assertEquals(STOPPED, getState());
		assertEquals(SUCCESS, setState(PLAYING));
		assertEquals(PLAYING, getState());
	}

	public void testCallbackCannotChangeWhileThePlayerPlays() {
		assertEquals(SUCCESS, createPlayer(true));
		assertEquals(SUCCESS, registerCallback());
		assertEquals(SUCCESS, setState(PLAYING));
		assertEquals(PRECONDITIONS_VIOLATED, registerCallback());
	}

	public void testQueueCountsThePlayedBuffers() throws Exception {
		assertEquals(SUCCESS, createPlayer(true));
		assertEquals(SUCCESS, setState(PLAYING));
		for (int i = 0; i < 4; i++)
			assertEquals(SUCCESS, enqueue(i, 480));
		awaitCallbacks(4);
		assertQueue(0, 4);
		assertEquals(SUCCESS, clear());
		assertQueue(0, 0);
	}

	public void testStoppedPlayerPlaysItsQueueAfterTheStart() throws Exception {
		assertEquals(SUCCESS, createPlayer(true));
		enqueueHalfSeconds(2);
		assertQueue(2, 0);
		assertEquals(0, callbacks());
		assertEquals(SUCCESS, setState(PLAYING));
		awaitCallbacks(2);
		assertQueue(0, 2);
	}

	public void testStopKeepsTheBuffersThatDidNotPlay() throws Exception {
		assertEquals(SUCCESS, createPlayer(true));
		assertEquals(SUCCESS, setState(PLAYING));
		enqueueHalfSeconds(3);
		awaitCallbacks(1);
		assertEquals(SUCCESS, setState(STOPPED));
		int played = callbacks();
		assertTrue(played < 3);
		assertQueue(3 - played, played);
		assertEquals(0, position());
		assertEquals(SUCCESS, setState(PLAYING));
		awaitCallbacks(3);
		assertQueue(0, 3);
	}

	public void testClearKeepsThePosition() throws Exception {
		assertEquals(SUCCESS, createPlayer(true));
		assertEquals(SUCCESS, setState(PLAYING));
		enqueueHalfSeconds(3);
		awaitPosition(200);
		int before = position();
		assertEquals(SUCCESS, clear());
		int after = position();
		assertTrue(before + " and " + after, after >= before && after < before + 100);
	}

	public void testDestroyDoesNotWaitForTheQueue() throws Exception {
		assertEquals(SUCCESS, createPlayer(true));
		assertEquals(SUCCESS, setState(PLAYING));
		enqueueHalfSeconds(4);
		awaitPosition(100);
		long start = SystemClock.uptimeMillis();
		destroyPlayer();
		assertTrue(SystemClock.uptimeMillis() - start < 1000);
	}

	public void testConfigurationInterfaceMustBeRequested() {
		assertEquals(FEATURE_UNSUPPORTED, createConfiguredPlayer(false));
		destroyPlayer();
		assertEquals(SUCCESS, createConfiguredPlayer(true));
	}

	public void testStreamTypeIsSetBeforeThePlayerIsRealized() {
		assertEquals(SUCCESS, createConfiguredPlayer(true));
		assertEquals(3, configuration(STREAM_TYPE, 4));
		assertEquals(SUCCESS, setConfiguration(STREAM_TYPE, 4, 4));
		assertEquals(4, configuration(STREAM_TYPE, 4));
		assertEquals(SUCCESS, realizePlayer());
		assertEquals(PRECONDITIONS_VIOLATED, setConfiguration(STREAM_TYPE, 3, 4));
		assertEquals(4, configuration(STREAM_TYPE, 4));
	}

	public void testPerformanceMode() {
		assertEquals(SUCCESS, createConfiguredPlayer(true));
		assertEquals(1, configuration(PERFORMANCE_MODE, 4));
		assertEquals(SUCCESS, setConfiguration(PERFORMANCE_MODE, 3, 4));
		assertEquals(3, configuration(PERFORMANCE_MODE, 4));
		assertEquals(SUCCESS, realizePlayer());
		assertEquals(PRECONDITIONS_VIOLATED, setConfiguration(PERFORMANCE_MODE, 0, 4));
	}

	public void testWrongConfiguration() {
		assertEquals(SUCCESS, createConfiguredPlayer(true));
		assertEquals(PARAMETER_INVALID, setConfiguration(UNKNOWN_KEY, 3, 4));
		assertEquals(1000 + PARAMETER_INVALID, configuration(UNKNOWN_KEY, 4));
		assertEquals(PARAMETER_INVALID, setConfiguration(STREAM_TYPE, 6, 4));
		assertEquals(PARAMETER_INVALID, setConfiguration(PERFORMANCE_MODE, 4, 4));
		assertEquals(BUFFER_INSUFFICIENT, setConfiguration(STREAM_TYPE, 3, 2));
		assertEquals(1000 + BUFFER_INSUFFICIENT, configuration(STREAM_TYPE, 2));
		assertEquals(4, configurationSize(STREAM_TYPE));
		assertEquals(4, configurationSize(PERFORMANCE_MODE));
	}

	public void testRoutingProxy() {
		assertEquals(SUCCESS, createConfiguredPlayer(true));
		assertEquals(SUCCESS, realizePlayer());
		assertEquals(PARAMETER_INVALID, acquireProxyResult(0));
		assertEquals(PARAMETER_INVALID, releaseProxy(1));
		AudioRouting routing = (AudioRouting)acquireProxy();
		assertNotNull(routing);
		assertNull(routing.getPreferredDevice());
		assertEquals(PRECONDITIONS_VIOLATED, acquireProxyResult(1));
		assertEquals(SUCCESS, releaseProxy(1));
		assertEquals(SUCCESS, acquireProxyResult(1));
		assertEquals(SUCCESS, releaseProxy(1));
	}
}
