package jp.reflexworks.taggingservice.bdbclient;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import jp.reflexworks.atom.entry.EntryBase;
import jp.reflexworks.atom.entry.Link;
import jp.reflexworks.taggingservice.exception.EntryDuplicatedException;
import jp.reflexworks.taggingservice.exception.OptimisticLockingException;
import jp.reflexworks.taggingservice.model.UpdatedInfo;
import jp.reflexworks.taggingservice.util.Constants;
import jp.reflexworks.taggingservice.util.Constants.OperationType;

/**
 * 更新の確定に関する判定のテスト.
 */
public class BDBClientUpdateManagerTest {

	private static EntryBase entry(String id, String... aliases) {
		if (id == null) {
			return null;
		}
		EntryBase entry = new TestEntry();
		entry.id = id;
		entry.setMyUri(id.substring(0, id.indexOf(',')));
		for (String alias : aliases) {
			entry.addAlternate(alias);
		}
		return entry;
	}

	private static final UpdatedInfo INSERT =
			new UpdatedInfo(OperationType.INSERT, entry("/a,1", "/alias"), null);
	private static final UpdatedInfo UPDATE =
			new UpdatedInfo(OperationType.UPDATE, entry("/b,4"), entry("/b,2"));
	private static final UpdatedInfo DELETE =
			new UpdatedInfo(OperationType.DELETE, null, entry("/c,7"));

	private static void assertLink(Link link, String href, String title, String type) {
		assertEquals(href, link._$href);
		assertEquals(title, link._$title);
		assertEquals(type, link._$type);
	}

	@Test
	public void createPutManifestLinks() {
		List<Link> links = BDBClientUpdateManager.createPutManifestLinks(
				Arrays.asList(INSERT, UPDATE, DELETE));
		assertEquals(4, links.size());
		assertLink(links.get(0), "/a", "/a,1", Constants.MANIFEST_NOT_EXIST);
		assertLink(links.get(1), "/alias", "/a,1", null);
		assertLink(links.get(2), "/b", "/b,4", "/b,2");
		assertLink(links.get(3), "_delete", "/c,7", "/c,7");
	}

	@Test
	public void isCommitted() {
		List<UpdatedInfo> infos = Arrays.asList(INSERT, UPDATE, DELETE);
		Map<String, String> ids = new HashMap<>();
		ids.put("/a", "/a,1");
		ids.put("/b", "/b,4");
		ids.put("/c", null);
		assertTrue(BDBClientUpdateManager.isCommitted(infos, ids));
		ids.put("/c", "/c,7");
		assertFalse(BDBClientUpdateManager.isCommitted(infos, ids));
		ids.remove("/c");
		ids.put("/b", "/b,5");
		assertFalse(BDBClientUpdateManager.isCommitted(infos, ids));
		assertTrue(BDBClientUpdateManager.isDeleteOnly(Arrays.asList(DELETE)));
		assertFalse(BDBClientUpdateManager.isDeleteOnly(infos));
	}

	@Test
	public void convertDuplicatedByIncrement() {
		List<UpdatedInfo> infos = Arrays.asList(INSERT,
				new UpdatedInfo(OperationType.INSERT, entry("/d,1"), null));
		List<Boolean> increments = Arrays.asList(true, false);
		EntryDuplicatedException a = new EntryDuplicatedException(
				EntryDuplicatedException.MESSAGE + " /a");
		EntryDuplicatedException d = new EntryDuplicatedException(
				EntryDuplicatedException.MESSAGE + " /d");
		assertTrue(BDBClientUpdateManager.convertDuplicatedByIncrement(a, infos, increments)
				instanceof OptimisticLockingException);
		assertSame(d, BDBClientUpdateManager.convertDuplicatedByIncrement(d, infos, increments));
		assertSame(a, BDBClientUpdateManager.convertDuplicatedByIncrement(a, infos, null));
	}

	@Test
	public void checkDuplicatedUri() throws Exception {
		BDBClientUpdateManager.checkDuplicatedUri(Arrays.asList(entry("/a,1"), entry("/b,1")));
		try {
			BDBClientUpdateManager.checkDuplicatedUri(
					Arrays.asList(entry("/a,1"), entry("/b,1"), entry("/a,2")));
			fail("例外が発生しない");
		} catch (OptimisticLockingException e) {
			assertEquals(OptimisticLockingException.MSG_PREFIX + "/a", e.getMessage());
		}
	}

	@Test
	public void afterCommitRun_doesNotThrow() {
		AfterCommitManager.run("test", Arrays.asList(INSERT, DELETE), null, () -> {
			throw new IOException("test");
		});
		AfterCommitManager.run("test", Arrays.asList(INSERT, DELETE), null, () -> {
			throw new IllegalStateException("test");
		});
	}

}
