package test.junit;

import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import java.util.Arrays;

public class JavascriptInterfaceTest extends WebTestCase {
	private static final String WRONG_OBJECT = "error:Java bridge method can't be invoked on a non-injected object";

	private WebView view;
	private Client client;

	public static class Inner {
		@JavascriptInterface
		public int value() {
			return 7;
		}
	}

	public static class Bridge {
		private final Inner inner = new Inner();

		@JavascriptInterface
		public int add(int a, int b) {
			return a + b;
		}

		@JavascriptInterface
		public String text(String value) {
			return "[" + value + "]";
		}

		@JavascriptInterface
		public int integer(int value) {
			return value;
		}

		@JavascriptInterface
		public long longer(long value) {
			return value;
		}

		@JavascriptInterface
		public int character(char value) {
			return value;
		}

		@JavascriptInterface
		public boolean bool(boolean value) {
			return value;
		}

		@JavascriptInterface
		public double half(int value) {
			return value / 2.0;
		}

		@JavascriptInterface
		public float nan() {
			return Float.NaN;
		}

		@JavascriptInterface
		public long big() {
			return 1L << 40;
		}

		@JavascriptInterface
		public char letter() {
			return 'B';
		}

		@JavascriptInterface
		public String nullText() {
			return null;
		}

		@JavascriptInterface
		public int[] array() {
			return new int[] {1};
		}

		@JavascriptInterface
		public int sum(int[] values) {
			if (values == null)
				return -1;
			int sum = 0;
			for (int value : values)
				sum += value;
			return sum;
		}

		@JavascriptInterface
		public String texts(String[] values) {
			return Arrays.toString(values);
		}

		@JavascriptInterface
		public Inner inner() {
			return inner;
		}

		@JavascriptInterface
		public Inner nullInner() {
			return null;
		}

		@JavascriptInterface
		public boolean same(Object value) {
			return value == this;
		}

		@JavascriptInterface
		public String type(Object value) {
			return value == null ? "null" : value.getClass().getSimpleName();
		}

		@JavascriptInterface
		public int valueOf(Inner value) {
			return value.value();
		}

		@JavascriptInterface
		public void fail() {
			throw new IllegalStateException("x");
		}

		@JavascriptInterface
		public String thread() {
			return Thread.currentThread().getName();
		}

		public int hidden() {
			return 1;
		}
	}

	@Override
	protected void runTest() throws Throwable {
		client = new Client();
		view = newView(client);
		onMain(new Runnable() {
			@Override
			public void run() {
				view.addJavascriptInterface(new Bridge(), "bridge");
				view.addJavascriptInterface(new Bridge(), "removed");
				view.removeJavascriptInterface("removed");
				view.addJavascriptInterface(null, "nothing");
			}
		});
		load(view, page("<script>var early=typeof bridge;</script>"));
		waitForPages(client, 1);
		super.runTest();
	}

	private String js(String expression) {
		String value = evaluate(view, "(function(){try{return String(" + expression + ");}catch(e){return 'error:'+e.message;}})()");
		return value.startsWith("\"") ? value.substring(1, value.length() - 1) : value;
	}

	private void assertJs(String expected, String expression) {
		assertEquals(expression, expected, js(expression));
	}

	public void testPageSeesOnlyTheAnnotatedMethods() {
		assertJs("object", "early");
		assertJs("object", "typeof bridge");
		assertJs("undefined", "typeof removed");
		assertJs("undefined", "typeof nothing");
		assertJs("function", "typeof bridge.add");
		assertJs("undefined", "typeof bridge.hidden");
		assertJs("undefined", "typeof bridge.getClass");
	}

	public void testMethodCalls() {
		assertJs("number", "typeof bridge.add(2, 3)");
		assertJs("5", "bridge.add(2, 3)");
		assertJs("error:Method not found", "bridge.add(1)");
		assertJs(WRONG_OBJECT, "(0, bridge.add)(1, 2)");
		assertJs(WRONG_OBJECT, "({f: bridge.add}).f(1, 2)");
		assertJs("error:bridge.add is not a constructor", "new bridge.add(1, 2)");
		assertJs("JavaBridge", "bridge.thread()");
		assertJs("error:Java exception was raised during method invocation", "bridge.fail()");
	}

	public void testStringArguments() {
		assertJs("[h\u00e9llo]", "bridge.text('h\\u00e9llo')");
		assertJs("[1.5]", "bridge.text(1.5)");
		assertJs("[7]", "bridge.text(7)");
		assertJs("[true]", "bridge.text(true)");
		assertJs("[null]", "bridge.text(null)");
		assertJs("[undefined]", "bridge.text(undefined)");
		assertJs("[undefined]", "bridge.text({})");
		assertJs("[undefined]", "bridge.text([1])");
		assertJs("[1e+21]", "bridge.text(1e21)");
		assertJs("[0.3]", "bridge.text(0.1 + 0.2)");
		assertJs("[-0]", "bridge.text(-0)");
		assertJs("[nan]", "bridge.text(NaN)");
		assertJs("[0.333333]", "bridge.text(1/3)");
	}

	public void testNumberAndBooleanArguments() {
		assertJs("2,-2,0,0,0,2147483647,-2147483648,0,2147483647",
				"[2.7, -2.7, '5', true, NaN, 1e10, -1e10, null, 4294967295].map(function(v){return bridge.integer(v);})");
		assertJs("1000000000000000000,-2,9223372036854776000,3", "[1e18, -2.5, Infinity, 3].map(function(v){return bridge.longer(v);})");
		assertJs("65,0,0,0", "[65, 65.5, 'A', true].map(function(v){return bridge.character(v);})");
		assertJs("true,false,false,false", "[true, 1, 'true', null].map(function(v){return bridge.bool(v);})");
	}

	public void testArrayArguments() {
		assertJs("6", "bridge.sum([1, 2, 3])");
		assertJs("11", "bridge.sum({length: 2, 0: 5, 1: 6})");
		assertJs("3", "bridge.sum(new Int32Array([1, 2]))");
		assertJs("3", "bridge.sum(new Float64Array([1.9, 2.9]))");
		assertJs("-1", "bridge.sum('x')");
		assertJs("-1", "bridge.sum(null)");
		assertJs("-1", "bridge.sum({length: -1})");
		assertJs("1", "bridge.sum([1, 'a', true, null, [2]])");
		assertJs("[a, null, null, null]", "bridge.texts(['a', 1, null, undefined])");
	}

	public void testObjectArguments() {
		assertJs("true", "bridge.same(bridge)");
		assertJs("false", "bridge.same(1)");
		assertJs("null", "bridge.type({})");
		assertJs("null", "bridge.type('s')");
		assertJs("Bridge", "bridge.type(bridge)");
		assertJs("7", "bridge.valueOf(bridge.inner())");
		assertJs("error:The type of the object passed to the method is incompatible with the type of method's argument", "bridge.valueOf(bridge)");
	}

	public void testResults() {
		assertJs("1.5", "bridge.half(3)");
		assertJs("NaN", "bridge.nan()");
		assertJs("1099511627776", "bridge.big()");
		assertJs("66", "bridge.letter()");
		assertJs("undefined", "typeof bridge.nullText()");
		assertJs("undefined", "typeof bridge.array()");
		assertJs("null", "bridge.nullInner()");
		assertJs("object", "typeof bridge.inner()");
		assertJs("7", "bridge.inner().value()");
		assertJs("true", "bridge.inner() === bridge.inner()");
		assertJs("undefined", "typeof bridge.inner().add");
	}

	public void testChangesArriveWithTheNextPage() {
		onMain(new Runnable() {
			@Override
			public void run() {
				view.removeJavascriptInterface("bridge");
				view.addJavascriptInterface(new Bridge(), "later");
			}
		});
		assertJs("2", "bridge.add(1, 1)");
		assertJs("undefined", "typeof later");
		load(view, page("next"));
		waitForPages(client, 2);
		assertJs("undefined", "typeof bridge");
		assertJs("9", "later.add(4, 5)");
	}
}
