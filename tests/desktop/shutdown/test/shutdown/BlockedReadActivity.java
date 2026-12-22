package test.shutdown;

import android.app.Activity;
import android.os.Bundle;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.CountDownLatch;

public class BlockedReadActivity extends Activity {
	private ServerSocket server;
	private Socket accepted;

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		final CountDownLatch connected = new CountDownLatch(1);
		new Thread("blocked reader") {
			@Override
			public void run() {
				try {
					InetAddress loopback = InetAddress.getLoopbackAddress();
					server = new ServerSocket(0, 1, loopback);
					Socket client = new Socket(loopback, server.getLocalPort());
					accepted = server.accept();
					connected.countDown();
					System.out.println("blocked reader: read returned " + client.getInputStream().read());
				} catch (IOException e) {
					connected.countDown();
					System.out.println("blocked reader: " + e);
				}
			}
		}.start();
		try {
			connected.await();
			Thread.sleep(300);
		} catch (InterruptedException e) {
			throw new RuntimeException(e);
		}
		finish();
	}
}
