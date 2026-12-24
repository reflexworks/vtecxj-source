package jp.reflexworks.taggingservice.blogic;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;
import java.util.Date;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.Test;

import jp.reflexworks.taggingservice.api.ReflexAuthentication;
import jp.reflexworks.taggingservice.api.ReflexContext;

/**
 * PaginationLock のテスト.
 */
public class PaginationLockTest {

	private static final String LOCK = "lock";
	private static final String WAIT = "wait";
	private static final long EXPIRE_MILLIS = 60000;

	/** セッションの代わり */
	private final Map<String, Long> session = new ConcurrentHashMap<>();
	/** setSessionLongIfAbsentの登録失敗直後にロックが解除された状態を再現する場合true */
	private boolean releasedOnSet = false;
	/** 登録直後に他の処理の値で上書きされた状態を再現する場合true */
	private boolean overwrittenOnSet = false;

	private PaginationLock createLock() {
		ReflexAuthentication auth = (ReflexAuthentication)Proxy.newProxyInstance(
				getClass().getClassLoader(), new Class<?>[]{ReflexAuthentication.class},
				(proxy, method, args) -> "getSessionId".equals(method.getName()) ? "sid" : null);
		ReflexContext reflexContext = (ReflexContext)Proxy.newProxyInstance(
				getClass().getClassLoader(), new Class<?>[]{ReflexContext.class},
				(proxy, method, args) -> {
					switch (method.getName()) {
					case "getAuth":
						return auth;
					case "getSessionLong":
						return session.get(args[0]);
					case "setSessionLong":
						session.put((String)args[0], (Long)args[1]);
						return args[1];
					case "setSessionLongIfAbsent":
						if (releasedOnSet) {
							return null;
						}
						Long prev = session.putIfAbsent((String)args[0], (Long)args[1]);
						if (overwrittenOnSet) {
							session.put((String)args[0], (Long)args[1] + 1);
						}
						return prev;
					case "deleteSessionLong":
						session.remove(args[0]);
						return null;
					default:
						throw new UnsupportedOperationException(method.getName());
					}
				});
		return new PaginationLock(PaginationStore.of(reflexContext), LOCK, WAIT, EXPIRE_MILLIS);
	}

	private long now() {
		return new Date().getTime();
	}

	@Test
	public void tryLock() throws Exception {
		PaginationLock lock = createLock();
		assertFalse(lock.isLocked());
		assertTrue(lock.tryLock());
		assertTrue(lock.isLocked());
		assertFalse(createLock().tryLock());
	}

	@Test
	public void tryLock_expired() throws Exception {
		// 0、1は旧バージョンのロック値 (インクリメント値)
		for (long value : new long[]{0, 1, now() - EXPIRE_MILLIS - 1000}) {
			session.put(LOCK, value);
			PaginationLock lock = createLock();
			assertFalse(lock.isLocked());
			assertTrue(lock.tryLock());
			assertTrue(lock.isLocked());
		}
	}

	@Test
	public void tryLock_notRegistered() throws Exception {
		releasedOnSet = true;
		assertFalse(createLock().tryLock());
	}

	@Test
	public void tryLock_overwritten() throws Exception {
		overwrittenOnSet = true;
		assertFalse(createLock().tryLock());
	}

	@Test
	public void lockWithWait_free() throws Exception {
		assertTrue(createLock().lockWithWait(0, 10));
		assertNull(session.get(WAIT));
	}

	@Test
	public void lockWithWait_released() throws Exception {
		session.put(LOCK, now());
		PaginationLock lock = createLock();
		boolean[] waiting = new boolean[1];
		Throwable[] error = new Throwable[1];
		Thread holder = new Thread(() -> {
			try {
				// 待機側が印を付けたことを確認してからロックを解除する。
				long limit = now() + 5000;
				while (!waiting[0] && now() < limit) {
					waiting[0] = createLock().isWaiting(50);
					Thread.sleep(5);
				}
			} catch (Throwable e) {
				error[0] = e;
			} finally {
				session.remove(LOCK);
			}
		});
		holder.start();
		assertTrue(lock.lockWithWait(200, 50));
		holder.join();
		assertNull(error[0]);
		assertTrue(waiting[0]);
		assertTrue(lock.isLocked());
		assertNull(session.get(WAIT));
	}

	@Test
	public void lockWithWait_timeout() throws Exception {
		long lockTime = now();
		session.put(LOCK, lockTime);
		assertFalse(createLock().lockWithWait(3, 10));
		// 他の処理のロックは残し、待機の印は消す。
		assertEquals(Long.valueOf(lockTime), session.get(LOCK));
		assertNull(session.get(WAIT));
	}

	@Test
	public void isWaiting() throws Exception {
		PaginationLock lock = createLock();
		int waitMillis = 500;
		assertFalse(lock.isWaiting(waitMillis));
		session.put(WAIT, now());
		assertTrue(lock.isWaiting(waitMillis));
		session.put(WAIT, now() - waitMillis * 2L - PaginationLock.WAIT_MARGIN_MILLIS - 1000);
		assertFalse(lock.isWaiting(waitMillis));
	}

}
