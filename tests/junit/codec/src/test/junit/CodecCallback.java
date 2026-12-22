package test.junit;

import android.media.MediaCodec;
import android.media.MediaFormat;
import java.util.ArrayDeque;

class CodecCallback extends MediaCodec.Callback {
	static class Output {
		final int index;
		final MediaCodec.BufferInfo info;

		Output(int index, MediaCodec.BufferInfo info) {
			this.index = index;
			this.info = info;
		}
	}

	private final ArrayDeque<Integer> inputs = new ArrayDeque<Integer>();
	private final ArrayDeque<Output> outputs = new ArrayDeque<Output>();
	private boolean ignored;
	final StringBuilder order = new StringBuilder();
	Thread thread;
	MediaFormat format;
	int inputEvents;
	int events;

	@Override
	public synchronized void onInputBufferAvailable(MediaCodec codec, int index) {
		thread = Thread.currentThread();
		events++;
		inputEvents++;
		if (!ignored)
			inputs.add(index);
	}

	@Override
	public synchronized void onOutputBufferAvailable(MediaCodec codec, int index, MediaCodec.BufferInfo info) {
		events++;
		order.append('O');
		if (!ignored)
			outputs.add(new Output(index, info));
		notifyAll();
	}

	@Override
	public synchronized void onError(MediaCodec codec, MediaCodec.CodecException error) {
		order.append("error ").append(error.getErrorCode());
	}

	@Override
	public synchronized void onOutputFormatChanged(MediaCodec codec, MediaFormat changed) {
		events++;
		order.append('F');
		format = changed;
	}

	synchronized Integer pollInput() {
		return inputs.poll();
	}

	synchronized Output takeOutput() throws InterruptedException {
		if (outputs.isEmpty())
			wait(10);
		return outputs.poll();
	}

	synchronized void ignoreBuffers() {
		ignored = true;
	}

	synchronized void useNewBuffers() {
		ignored = false;
		inputs.clear();
		outputs.clear();
	}

	synchronized int eventCount() {
		return events;
	}

	synchronized int inputEventCount() {
		return inputEvents;
	}

	synchronized boolean hasInput() {
		return !inputs.isEmpty();
	}
}
