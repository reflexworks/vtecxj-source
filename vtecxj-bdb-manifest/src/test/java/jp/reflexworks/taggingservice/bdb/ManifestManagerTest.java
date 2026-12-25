package jp.reflexworks.taggingservice.bdb;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import jp.reflexworks.atom.entry.FeedBase;
import jp.reflexworks.atom.entry.Link;
import jp.reflexworks.taggingservice.exception.EntryDuplicatedException;
import jp.reflexworks.taggingservice.exception.IllegalParameterException;
import jp.reflexworks.taggingservice.exception.OptimisticLockingException;
import jp.reflexworks.taggingservice.util.Constants;
import jp.reflexworks.taggingservice.util.TaggingEntryUtil;

/**
 * Manifest照合付き更新のテスト.
 */
public class ManifestManagerTest {

	private static final String NS = "testns";
	private static final String NOT_EXIST = Constants.MANIFEST_NOT_EXIST;

	private final ManifestManager manager = new ManifestManager();
	private TestBDBEnv env;

	@Before
	public void setUp() throws Exception {
		env = new TestBDBEnv();
	}

	@After
	public void tearDown() throws Exception {
		env.close();
	}

	private static Link link(String href, String title, String type) {
		Link link = new Link();
		link._$rel = Link.REL_SELF;
		link._$href = href;
		link._$title = title;
		link._$type = type;
		return link;
	}

	private static Link delete(String id) {
		return link("_delete", id, id);
	}

	private void putIfMatch(Link... links) throws Exception {
		FeedBase feed = TaggingEntryUtil.createAtomFeed();
		feed.link = new ArrayList<>(List.of(links));
		manager.putIfMatch(NS, feed, NS, null, null);
	}

	private String getId(String uri) throws Exception {
		FeedBase feed = TaggingEntryUtil.createAtomFeed();
		feed.link = new ArrayList<>(List.of(link(uri, null, null)));
		return manager.getEntryKeys(NS, feed, NS, null, null).link.get(0)._$title;
	}

	/** 登録、更新、削除 */
	@Test
	public void insertUpdateDelete() throws Exception {
		putIfMatch(link("/a", "/a,1", NOT_EXIST), link("/alias", "/a,1", null));
		assertEquals("/a,1", getId("/a"));
		assertEquals("/a,1", getId("/alias"));
		// リビジョンは連続しなくてよい。エイリアスを外すと、エイリアスのキーは無くなる。
		putIfMatch(link("/a", "/a,4", "/a,1"));
		assertEquals("/a,4", getId("/a"));
		assertNull(getId("/alias"));
		putIfMatch(delete("/a,4"));
		assertNull(getId("/a"));
	}

	/** ルートのキー */
	@Test
	public void root() throws Exception {
		putIfMatch(link("/", "/,1", NOT_EXIST));
		putIfMatch(link("/", "/,2", "/,1"));
		assertEquals("/,2", getId("/"));
	}

	/** 更新で期待するIDと異なる場合、全体を更新しない */
	@Test
	public void updateUnmatch() throws Exception {
		putIfMatch(link("/a", "/a,1", NOT_EXIST), link("/b", "/b,1", NOT_EXIST));
		putIfMatch(link("/b", "/b,2", "/b,1"));
		OptimisticLockingException e = assertThrows(OptimisticLockingException.class,
				() -> putIfMatch(link("/a", "/a,2", "/a,1"), link("/c", "/c,1", NOT_EXIST),
						link("/b", "/b,3", "/b,1")));
		// APサーバはこの文字列でEntryDuplicatedExceptionと区別する。
		assertTrue(e.getMessage().startsWith(OptimisticLockingException.MSG));
		assertEquals("/a,1", getId("/a"));
		assertEquals("/b,2", getId("/b"));
		assertNull(getId("/c"));
	}

	/** 登録で既に存在する場合、全体を更新しない */
	@Test
	public void insertDuplicated() throws Exception {
		putIfMatch(link("/b", "/b,1", NOT_EXIST));
		EntryDuplicatedException e = assertThrows(EntryDuplicatedException.class,
				() -> putIfMatch(link("/a", "/a,1", NOT_EXIST), link("/b", "/b,2", NOT_EXIST)));
		assertEquals("Duplicated key. /b", e.getMessage());
		assertNull(getId("/a"));
		assertEquals("/b,1", getId("/b"));
	}

	/** 自分の再送は成功とする */
	@Test
	public void resend() throws Exception {
		putIfMatch(link("/a", "/a,1", NOT_EXIST));
		putIfMatch(link("/a", "/a,1", NOT_EXIST));
		putIfMatch(link("/a", "/a,2", "/a,1"));
		putIfMatch(link("/a", "/a,2", "/a,1"));
		assertEquals("/a,2", getId("/a"));
	}

	/** 削除で既に無い場合、または変更されている場合はエラー */
	@Test
	public void deleteUnmatch() throws Exception {
		assertThrows(OptimisticLockingException.class, () -> putIfMatch(delete("/a,1")));
		putIfMatch(link("/a", "/a,2", NOT_EXIST));
		assertThrows(OptimisticLockingException.class, () -> putIfMatch(delete("/a,1")));
		assertEquals("/a,2", getId("/a"));
	}

	/** 照合の指定漏れなど、不正なリクエスト */
	@Test
	public void illegalRequest() throws Exception {
		assertThrows(IllegalParameterException.class,
				() -> putIfMatch(link("/a", "/a,1", null)));
		assertThrows(IllegalParameterException.class,
				() -> putIfMatch(link("/alias", "/a,1", null)));
		assertThrows(IllegalParameterException.class,
				() -> putIfMatch(link("/a", "/a,1", NOT_EXIST), link("/alias", "/a,1", NOT_EXIST)));
		assertThrows(IllegalParameterException.class,
				() -> putIfMatch(link("_delete", "/a,1", null)));
		assertThrows(IllegalParameterException.class,
				() -> putIfMatch(link("/a", "/a,1", NOT_EXIST), link("/a", "/a,2", NOT_EXIST)));
		assertNull(getId("/a"));
	}

	/** 照合なしの更新は、これまでどおり上書きする */
	@Test
	public void putWithoutMatch() throws Exception {
		putIfMatch(link("/a", "/a,5", NOT_EXIST));
		FeedBase feed = TaggingEntryUtil.createAtomFeed();
		feed.link = new ArrayList<>(List.of(link("/a", "/a,1", null)));
		manager.put(NS, feed, NS, null, null);
		assertEquals("/a,1", getId("/a"));
	}

	/** 同時に登録・更新・削除すると、1件だけ成功する */
	@Test
	public void concurrent() throws Exception {
		assertEquals(1, countSuccess(i -> new Link[] {link("/a", "/a," + i, NOT_EXIST)}));
		String id = getId("/a");
		assertEquals(1, countSuccess(i -> new Link[] {link("/a", "/a," + (100 + i), id)}));
		String id2 = getId("/a");
		assertEquals(1, countSuccess(i -> new Link[] {delete(id2)}));
		assertNull(getId("/a"));
	}

	/** 指定する順番が異なる複数件の更新を同時に行っても、1件だけ成功する */
	@Test
	public void concurrentMultiple() throws Exception {
		putIfMatch(link("/a", "/a,1", NOT_EXIST), link("/b", "/b,1", NOT_EXIST));
		assertEquals(1, countSuccess(i -> {
			Link a = link("/a", "/a," + (100 + i), "/a,1");
			Link b = link("/b", "/b," + (100 + i), "/b,1");
			return i % 2 == 0 ? new Link[] {a, b} : new Link[] {b, a};
		}));
		assertEquals(getId("/a").substring(3), getId("/b").substring(3));
	}

	private interface LinkCreator {
		Link[] create(int i);
	}

	private int countSuccess(LinkCreator creator) throws Exception {
		int threads = 10;
		ExecutorService executor = Executors.newFixedThreadPool(threads);
		CountDownLatch start = new CountDownLatch(1);
		try {
			List<Future<Boolean>> futures = new ArrayList<>();
			for (int i = 1; i <= threads; i++) {
				Link[] links = creator.create(i);
				futures.add(executor.submit((Callable<Boolean>)() -> {
					start.await();
					try {
						putIfMatch(links);
						return true;
					} catch (EntryDuplicatedException | OptimisticLockingException e) {
						return false;
					}
				}));
			}
			start.countDown();
			int success = 0;
			for (Future<Boolean> future : futures) {
				if (future.get()) {
					success++;
				}
			}
			return success;
		} finally {
			executor.shutdownNow();
		}
	}

}
