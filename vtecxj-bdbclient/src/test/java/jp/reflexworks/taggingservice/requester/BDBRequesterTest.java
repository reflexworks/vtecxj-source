package jp.reflexworks.taggingservice.requester;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import jp.reflexworks.atom.entry.FeedBase;
import jp.reflexworks.atom.entry.Link;
import jp.reflexworks.atom.mapper.FeedTemplateMapper;
import jp.reflexworks.taggingservice.api.BaseReflexEnv;
import jp.reflexworks.taggingservice.api.ConnectionInfo;
import jp.reflexworks.taggingservice.api.ReflexStatic;
import jp.reflexworks.taggingservice.exception.EntryDuplicatedException;
import jp.reflexworks.taggingservice.requester.BDBClientServerConst.BDBResponseType;
import jp.reflexworks.taggingservice.requester.BDBRequestOption.ResendType;
import jp.reflexworks.taggingservice.util.TaggingEntryUtil;
import jp.sourceforge.reflex.util.DeflateUtil;

/**
 * 再送方法を指定したリクエストのテスト.
 * 実際のソケットで、接続の切断やタイムアウトを発生させる。
 */
public class BDBRequesterTest {

	/** リクエストを受け取った後、応答せず接続を切断 */
	private static final int CLOSE = -1;
	/** リクエストを受け取った後、応答しない */
	private static final int TIMEOUT = 0;

	private FeedTemplateMapper mapper;
	private TestServer server;

	/** 接続ごとに、指定された応答を順に返すサーバ. 最後の応答は繰り返す。 */
	private static class TestServer extends Thread {
		final ServerSocket serverSocket;
		final int[] statuses;
		final List<Socket> sockets = Collections.synchronizedList(new ArrayList<>());
		volatile int requests = 0;

		TestServer(int... statuses) throws IOException {
			this.serverSocket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
			this.statuses = statuses;
			setDaemon(true);
			start();
		}

		@Override
		public void run() {
			try {
				while (true) {
					Socket socket = serverSocket.accept();
					sockets.add(socket);
					readRequest(socket.getInputStream());
					int status = statuses[Math.min(requests, statuses.length - 1)];
					requests++;
					if (status == CLOSE) {
						socket.close();
					} else if (status != TIMEOUT) {
						socket.getOutputStream().write(("HTTP/1.1 " + status +
								" Test\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
								.getBytes(StandardCharsets.US_ASCII));
						socket.close();
					}
				}
			} catch (IOException e) {
				// 終了
			}
		}

		private void readRequest(InputStream in) throws IOException {
			StringBuilder header = new StringBuilder();
			int c;
			while (header.indexOf("\r\n\r\n") < 0 && (c = in.read()) >= 0) {
				header.append((char)c);
			}
			for (String line : header.toString().split("\r\n")) {
				if (line.toLowerCase().startsWith("content-length:")) {
					in.readNBytes(Integer.parseInt(line.substring(15).trim()));
				}
			}
		}

		String url() {
			return "http://127.0.0.1:" + serverSocket.getLocalPort() + "/b";
		}

		void close() throws IOException {
			serverSocket.close();
			synchronized (sockets) {
				for (Socket socket : sockets) {
					socket.close();
				}
			}
		}
	}

	@Before
	public void setUp() throws Exception {
		mapper = new FeedTemplateMapper(new String[] {"_test"}, null, 30, "testkey");
		BaseReflexEnv env = (BaseReflexEnv)Proxy.newProxyInstance(
				getClass().getClassLoader(), new Class<?>[] {BaseReflexEnv.class},
				(proxy, method, args) -> {
					if ("getResourceMapper".equals(method.getName()) ||
							"getAtomResourceMapper".equals(method.getName())) {
						return mapper;
					}
					if (!method.getName().startsWith("getSystemProp")) {
						throw new UnsupportedOperationException(method.getName());
					}
					if ("_bdbrequest.timeout.millis".equals(args[0])) {
						return 300;
					} else if ("_bdbrequest.retry.count".equals(args[0])) {
						return 2;
					} else if ("_bdbrequest.retry.waitmillis".equals(args[0])) {
						return 1;
					}
					return args.length > 1 ? args[1] : null;
				});
		ReflexStatic.setEnv(env);
	}

	@After
	public void tearDown() throws Exception {
		if (server != null) {
			server.close();
		}
		ReflexStatic.close();
	}

	private void request(String url, BDBRequestOption option) throws Exception {
		DeflateUtil deflateUtil = new DeflateUtil();
		ConnectionInfo connectionInfo = (ConnectionInfo)Proxy.newProxyInstance(
				getClass().getClassLoader(), new Class<?>[] {ConnectionInfo.class},
				(proxy, method, args) -> "getDeflateUtil".equals(method.getName()) ?
						deflateUtil : null);
		FeedBase feed = TaggingEntryUtil.createAtomFeed();
		feed.link = new ArrayList<>();
		Link link = new Link();
		link._$title = "/a,1";
		feed.link.add(link);
		new BDBRequester<FeedBase>(BDBResponseType.FEED).requestByUrl(url, "PUT", feed, "ns",
				null, null, null, null, mapper, "svc", null, connectionInfo, option);
	}

	private Exception requestError(BDBRequestOption option, int... statuses) throws Exception {
		server = new TestServer(statuses);
		try {
			request(server.url(), option);
		} catch (Exception e) {
			return e;
		}
		fail("例外が発生しない");
		return null;
	}

	@Test
	public void idempotent_resendsAfterDisconnect() throws Exception {
		server = new TestServer(CLOSE, 200);
		request(server.url(), new BDBRequestOption(ResendType.IDEMPOTENT));
		assertEquals(2, server.requests);
	}

	@Test
	public void idempotent_resendsAfterTimeout() throws Exception {
		server = new TestServer(TIMEOUT, 200);
		request(server.url(), new BDBRequestOption(ResendType.IDEMPOTENT));
		assertEquals(2, server.requests);
	}

	@Test
	public void idempotent_conflictAfterDisconnectMayBeDelivered() throws Exception {
		BDBRequestOption option = new BDBRequestOption(ResendType.IDEMPOTENT);
		Exception e = requestError(option, CLOSE, 409);
		assertTrue(e.toString(), e instanceof EntryDuplicatedException);
		assertTrue(option.isMaybeDelivered());
		assertEquals(2, server.requests);
	}

	@Test
	public void idempotent_conflictAtFirstIsNotDelivered() throws Exception {
		BDBRequestOption option = new BDBRequestOption(ResendType.IDEMPOTENT);
		Exception e = requestError(option, 409);
		assertTrue(e.toString(), e instanceof EntryDuplicatedException);
		assertFalse(option.isMaybeDelivered());
	}

	@Test
	public void idempotent_serverErrorMayBeDelivered() throws Exception {
		BDBRequestOption option = new BDBRequestOption(ResendType.IDEMPOTENT);
		Exception e = requestError(option, 500);
		assertTrue(e.toString(), e instanceof IOException);
		assertTrue(option.isMaybeDelivered());
		assertEquals(1, server.requests);
	}

	@Test
	public void idempotent_countsEveryRequest() throws Exception {
		BDBRequestOption option = new BDBRequestOption(ResendType.IDEMPOTENT);
		Exception e = requestError(option, CLOSE);
		assertTrue(e.toString(), e instanceof SocketException);
		// 1回目と再送2回。HttpURLConnectionによる自動の再送があると多くなる。
		assertEquals(3, server.requests);
	}

	@Test
	public void once_doesNotResendAfterDisconnect() throws Exception {
		BDBRequestOption option = new BDBRequestOption(ResendType.ONCE);
		Exception e = requestError(option, CLOSE, 200);
		assertTrue(e.toString(), e instanceof SocketException);
		assertEquals(1, server.requests);
	}

	@Test
	public void once_doesNotResendAfterTimeout() throws Exception {
		BDBRequestOption option = new BDBRequestOption(ResendType.ONCE);
		Exception e = requestError(option, TIMEOUT, 200);
		assertTrue(e.toString(), e instanceof SocketTimeoutException);
		assertEquals(1, server.requests);
	}

	@Test
	public void refusedConnectionIsNotDelivered() throws Exception {
		TestServer closed = new TestServer(200);
		closed.close();
		for (ResendType resendType : ResendType.values()) {
			BDBRequestOption option = new BDBRequestOption(resendType);
			try {
				request(closed.url(), option);
				fail("例外が発生しない");
			} catch (java.net.ConnectException e) {
				assertFalse(option.isMaybeDelivered());
				assertTrue(option.isRetry(e));
			}
		}
	}

}
