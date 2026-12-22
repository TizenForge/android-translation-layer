package test.junit;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Flow;
import junit.framework.TestCase;

public class FlowTest extends TestCase {
	static class Recorder implements Flow.Processor<Integer, String> {
		final List<String> events = new ArrayList<String>();
		Flow.Subscription subscription;
		Flow.Subscriber<? super String> downstream;

		public void onSubscribe(Flow.Subscription s) {
			subscription = s;
			events.add("subscribe");
			s.request(2);
		}

		public void onNext(Integer item) {
			events.add("next " + item);
			if (downstream != null)
				downstream.onNext("v" + item);
		}

		public void onError(Throwable t) {
			events.add("error " + t.getMessage());
		}

		public void onComplete() {
			events.add("complete");
		}

		public void subscribe(Flow.Subscriber<? super String> s) {
			downstream = s;
		}
	}

	static class Source implements Flow.Publisher<Integer> {
		final List<String> requests = new ArrayList<String>();

		public void subscribe(final Flow.Subscriber<? super Integer> s) {
			s.onSubscribe(new Flow.Subscription() {
				public void request(long n) {
					requests.add("request " + n);
					for (int i = 1; i <= n; i++)
						s.onNext(i);
					s.onComplete();
				}

				public void cancel() {
					requests.add("cancel");
				}
			});
		}
	}

	public void testPublisherAndSubscriber() {
		Source source = new Source();
		Recorder recorder = new Recorder();
		source.subscribe(recorder);
		recorder.subscription.cancel();
		assertEquals("[subscribe, next 1, next 2, complete]", recorder.events.toString());
		assertEquals("[request 2, cancel]", source.requests.toString());
	}

	public void testProcessor() {
		Recorder processor = new Recorder();
		final List<String> out = new ArrayList<String>();
		processor.subscribe(new Flow.Subscriber<String>() {
			public void onSubscribe(Flow.Subscription s) {}

			public void onNext(String item) {
				out.add(item);
			}

			public void onError(Throwable t) {}

			public void onComplete() {}
		});
		processor.onNext(5);
		processor.onError(new RuntimeException("boom"));
		assertEquals("[v5]", out.toString());
		assertEquals("[next 5, error boom]", processor.events.toString());
	}

	public void testDefaultBufferSize() {
		assertEquals(256, Flow.defaultBufferSize());
	}
}
