package jp.reflexworks.taggingservice.index;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Test;

import jp.reflexworks.atom.entry.EntryBase;
import jp.reflexworks.taggingservice.exception.EntryDuplicatedException;
import jp.reflexworks.taggingservice.exception.OptimisticLockingException;
import jp.reflexworks.taggingservice.model.UpdatedInfo;
import jp.reflexworks.taggingservice.util.Constants.OperationType;

/**
 * Entry本体の、上書きしない登録のテスト.
 */
public class EntryAbsentPutterTest {

	/** 登録済みの本体とManifestを持つリクエスト先 */
	private static class TestSource implements EntryAbsentPutter.Source {
		final Set<String> bodies = new HashSet<>();
		final Map<String, String> manifest = new HashMap<>();
		final List<List<String>> puts = new ArrayList<>();
		boolean isAlwaysExist;

		@Override
		public Set<String> putIfAbsent(List<EntryBase> entries) {
			List<String> ids = new ArrayList<>();
			Set<String> existIds = new HashSet<>();
			for (EntryBase entry : entries) {
				ids.add(entry.id);
				if (isAlwaysExist || !bodies.add(entry.id)) {
					existIds.add(entry.id);
				}
			}
			puts.add(ids);
			return existIds;
		}

		@Override
		public Map<String, String> getIds(List<String> uris) {
			return manifest;
		}
	}

	private static EntryBase entry(String id) {
		if (id == null) {
			return null;
		}
		EntryBase entry = new TestEntry();
		entry.id = id;
		return entry;
	}

	private static UpdatedInfo info(OperationType flg, String id, String prevId) {
		return new UpdatedInfo(flg, entry(id), entry(prevId));
	}

	@Test
	public void put_keepsIdWhenAbsent() throws Exception {
		TestSource source = new TestSource();
		UpdatedInfo update = info(OperationType.UPDATE, "/a,3", "/a,2");
		new EntryAbsentPutter(source).put(Arrays.asList(update,
				info(OperationType.DELETE, null, "/b,5")));
		assertEquals("/a,3", update.getUpdEntry().id);
		assertEquals(Arrays.asList(Arrays.asList("/a,3")), source.puts);
	}

	@Test
	public void put_advancesOnlyExistingEntryByDoubling() throws Exception {
		TestSource source = new TestSource();
		source.manifest.put("/a", "/a,2");
		source.bodies.addAll(Arrays.asList("/a,3", "/a,4", "/a,5", "/a,6"));
		UpdatedInfo a = info(OperationType.UPDATE, "/a,3", "/a,2");
		UpdatedInfo b = info(OperationType.INSERT, "/b,1", null);
		new EntryAbsentPutter(source).put(Arrays.asList(a, b));
		// 3 -> 4 -> 6 -> 10
		assertEquals("/a,10", a.getUpdEntry().id);
		assertEquals("/b,1", b.getUpdEntry().id);
		assertEquals(Arrays.asList(Arrays.asList("/a,3", "/b,1"), Arrays.asList("/a,4"),
				Arrays.asList("/a,6"), Arrays.asList("/a,10")), source.puts);
	}

	@Test
	public void put_updateConflict() throws Exception {
		TestSource source = new TestSource();
		source.manifest.put("/a", "/a,3");
		source.bodies.add("/a,3");
		try {
			new EntryAbsentPutter(source).put(Arrays.asList(
					info(OperationType.UPDATE, "/a,3", "/a,2")));
			fail("例外が発生しない");
		} catch (OptimisticLockingException e) {
			assertTrue(e.getMessage(), e.getMessage().endsWith("/a"));
		}
		assertEquals(1, source.puts.size());
	}

	@Test
	public void put_insertConflictAndUnusedBody() throws Exception {
		TestSource source = new TestSource();
		source.bodies.add("/a,1");
		// Manifestに無ければ、使われない本体が残っているだけなので登録できる
		UpdatedInfo a = info(OperationType.INSERT, "/a,1", null);
		new EntryAbsentPutter(source).put(Arrays.asList(a));
		assertEquals("/a,2", a.getUpdEntry().id);

		source.manifest.put("/a", "/a,1");
		try {
			new EntryAbsentPutter(source).put(Arrays.asList(
					info(OperationType.INSERT, "/a,1", null)));
			fail("例外が発生しない");
		} catch (EntryDuplicatedException e) {
			assertEquals(EntryDuplicatedException.MESSAGE + " /a", e.getMessage());
		}
	}

	@Test
	public void put_limit() throws Exception {
		TestSource source = new TestSource();
		source.isAlwaysExist = true;
		source.manifest.put("/a", "/a,2");
		try {
			new EntryAbsentPutter(source).put(Arrays.asList(
					info(OperationType.UPDATE, "/a,3", "/a,2")));
			fail("例外が発生しない");
		} catch (OptimisticLockingException e) {
			assertEquals(EntryAbsentPutter.RETRY_LIMIT + 1, source.puts.size());
		}
	}

}
