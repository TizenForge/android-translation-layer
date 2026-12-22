package test.junit;

import junit.framework.Assert;

class EventLog {
	private final StringBuilder events = new StringBuilder();

	synchronized void add(String event) {
		if (events.length() > 0)
			events.append(',');
		events.append(event);
	}

	synchronized void clear() {
		events.setLength(0);
	}

	@Override
	public synchronized String toString() {
		return events.toString();
	}

	void await(final String expected) {
		new Condition() {
			@Override
			boolean met() {
				return EventLog.this.toString().length() >= expected.length();
			}
		}.metInTime();
		Assert.assertEquals(expected, toString());
	}
}
