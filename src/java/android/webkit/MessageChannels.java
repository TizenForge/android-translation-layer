package android.webkit;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/* The message ports and the visual state callbacks of a WebView. A port that goes to the page becomes one end of a
   MessageChannel there. The page sends the messages of the other end, and the visual states, through the atlPort
   message handler of the engine. As in the Chromium WebView, the page gets and sends only strings. */
final class MessageChannels {
	// window.__atlPorts keeps the ends of the channels that stay in the page, by the id of their Java port.
	private static final String PAGE = "var J=window.__atlPorts||(window.__atlPorts={});" +
		"function P(id){var c=new MessageChannel();J[id]=c.port1;c.port1.onmessage=function(e){" +
		"if(typeof e.data==='string')atlPort.postMessage(JSON.stringify(['p',id,e.data]));};return c.port2;}";

	private static final class VisualState {
		final long requestId;
		final WebView.VisualStateCallback callback;

		VisualState(long requestId, WebView.VisualStateCallback callback) {
			this.requestId = requestId;
			this.callback = callback;
		}
	}

	private final WebView view;
	private final Map<Integer, Port> pagePorts = new HashMap<Integer, Port>();
	private final Map<Integer, VisualState> visualStates = new HashMap<Integer, VisualState>();
	private int nextId = 1;

	MessageChannels(WebView view) {
		this.view = view;
	}

	WebMessagePort[] create() {
		Port first = new Port(), second = new Port();
		first.peer = second;
		second.peer = first;
		return new WebMessagePort[] {first, second};
	}

	void post(WebMessage message, Uri targetOrigin) {
		String origin = targetOrigin == null || Uri.EMPTY.equals(targetOrigin) ? "*" : targetOrigin.toString();
		if (origin.length() > 1 && origin.endsWith("/"))
			origin = origin.substring(0, origin.length() - 1);
		List<Port> moved = new ArrayList<Port>();
		String ids;
		synchronized (this) {
			ids = transfer(message.getPorts(), moved);
		}
		view.evaluateJavascript("(function(d,o,ids){if(o!=='*'&&o!==location.origin)return;" + PAGE +
		    "window.dispatchEvent(new MessageEvent('message',{data:d,ports:ids.map(P)}));})(" +
		    JSONObject.quote(message.getData()) + "," + JSONObject.quote(origin) + "," + ids + ")", null);
		sendPending(moved);
	}

	void postVisualState(long requestId, WebView.VisualStateCallback callback) {
		int id;
		synchronized (this) {
			id = nextId++;
			visualStates.put(id, new VisualState(requestId, callback));
		}
		// The callback of a frame runs before the frame is drawn, and the task after it runs once the frame is out.
		view.evaluateJavascript("requestAnimationFrame(function(){setTimeout(function(){atlPort.postMessage('[\"v\"," + id + "]');},0);});", null);
	}

	/* A new document has none of the ends of the old one. */
	synchronized void pageStarted() {
		pagePorts.clear();
	}

	/* Runs on the main thread. */
	void fromPage(String body) {
		try {
			JSONArray message = new JSONArray(body);
			if ("p".equals(message.getString(0))) {
				Port port;
				synchronized (this) {
					port = pagePorts.get(message.getInt(1));
				}
				if (port != null)
					port.receive(new WebMessage(message.getString(2)));
			} else if ("v".equals(message.getString(0))) {
				VisualState state;
				synchronized (this) {
					state = visualStates.remove(message.getInt(1));
				}
				if (state != null)
					state.callback.onComplete(state.requestId);
			}
		} catch (JSONException e) {
			Log.w("WebView", "bad message from the page: " + e.getMessage());
		}
	}

	/* Gives the ids of the ports as a JavaScript array, and adds the ports with waiting messages to moved. */
	private String transfer(WebMessagePort[] ports, List<Port> moved) {
		StringBuilder ids = new StringBuilder("[");
		if (ports == null)
			return ids.append(']').toString();
		for (WebMessagePort port : ports) {
			if (!(port instanceof Port) || ((Port)port).owner() != this)
				throw new IllegalStateException("Port is not of this WebView");
			if (((Port)port).closed || ((Port)port).transferred)
				throw new IllegalStateException("Port is already closed or transferred");
		}
		for (WebMessagePort sent : ports) {
			Port port = (Port)sent;
			port.transferred = true;
			int id = nextId++;
			port.peer.pageId = id;
			pagePorts.put(id, port.peer);
			if (!port.pending.isEmpty())
				moved.add(port);
			if (ids.length() > 1)
				ids.append(',');
			ids.append(id);
		}
		return ids.append(']').toString();
	}

	/* Messages to a port before its transfer go to its end in the page. */
	private void sendPending(List<Port> moved) {
		for (Port port : moved) {
			List<WebMessage> messages;
			synchronized (this) {
				messages = new ArrayList<WebMessage>(port.pending);
				port.pending.clear();
			}
			for (WebMessage message : messages)
				port.peer.postMessage(message);
		}
	}

	private final class Port extends WebMessagePort {
		Port peer;
		// The id of the end in the page when the peer went to the page, else 0.
		int pageId;
		boolean transferred;
		boolean closed;
		WebMessageCallback callback;
		Handler handler;
		final List<WebMessage> pending = new ArrayList<WebMessage>();

		MessageChannels owner() {
			return MessageChannels.this;
		}

		@Override
		public void postMessage(WebMessage message) {
			WebMessagePort[] ports = message.getPorts();
			List<Port> moved = new ArrayList<Port>();
			String ids;
			int id;
			synchronized (MessageChannels.this) {
				if (closed || transferred)
					throw new IllegalStateException("Port is already closed or transferred");
				if (ports != null)
					for (WebMessagePort port : ports)
						if (port == this || port == peer)
							throw new IllegalStateException("Port cannot be transferred through itself");
				id = pageId;
				ids = id == 0 ? null : transfer(ports, moved);
			}
			if (id == 0) {
				peer.receive(message);
				return;
			}
			view.evaluateJavascript("(function(id,d,ids){" + PAGE + "if(J[id])J[id].postMessage(d,ids.map(P));})(" + id + "," +
			    JSONObject.quote(message.getData()) + "," + ids + ")", null);
			sendPending(moved);
		}

		@Override
		public void close() {
			int id;
			synchronized (MessageChannels.this) {
				if (closed)
					return;
				closed = true;
				pending.clear();
				id = pageId;
				if (id != 0)
					pagePorts.remove(id);
			}
			if (id != 0)
				view.evaluateJavascript("(function(J){if(J&&J[" + id + "]){J[" + id + "].close();delete J[" + id + "];}})(window.__atlPorts)", null);
		}

		@Override
		public void setWebMessageCallback(WebMessageCallback callback) {
			setWebMessageCallback(callback, null);
		}

		@Override
		public void setWebMessageCallback(WebMessageCallback callback, Handler handler) {
			List<WebMessage> messages;
			synchronized (MessageChannels.this) {
				this.callback = callback;
				this.handler = handler;
				if (callback == null)
					return;
				messages = new ArrayList<WebMessage>(pending);
				pending.clear();
			}
			for (WebMessage message : messages)
				receive(message);
		}

		void receive(final WebMessage message) {
			final WebMessageCallback callback;
			Handler handler;
			synchronized (MessageChannels.this) {
				if (closed)
					return;
				if (this.callback == null || transferred) {
					pending.add(message);
					return;
				}
				callback = this.callback;
				handler = this.handler != null ? this.handler : new Handler(Looper.getMainLooper());
			}
			handler.post(new Runnable() {
				@Override
				public void run() {
					callback.onMessage(Port.this, message);
				}
			});
		}
	}
}
