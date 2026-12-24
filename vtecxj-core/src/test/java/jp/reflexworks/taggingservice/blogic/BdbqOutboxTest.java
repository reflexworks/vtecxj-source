package jp.reflexworks.taggingservice.blogic;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.Test;

import jp.reflexworks.atom.entry.EntryBase;
import jp.reflexworks.atom.entry.Link;
import jp.reflexworks.atom.mapper.FeedTemplateMapper;
import jp.reflexworks.taggingservice.util.TaggingEntryUtil;

/**
 * BDBQの配送待ち記録のテスト.
 */
public class BdbqOutboxTest {

	private static EntryBase newEntry() throws Exception {
		return TaggingEntryUtil.createEntry(new FeedTemplateMapper(
				new String[]{"default{}", "article", " title"}, null, 30, "secretkey"));
	}

	@Test
	public void editEntry() throws Exception {
		EntryBase entry = BdbqOutbox.editEntry(newEntry(), List.of("/a/1", "/a/2"),
				List.of("/a/3"), Map.of("article", "article_table"));

		assertTrue(entry.getMyUri().matches("/_bdbq/[0-9a-f\\-]{36}"));
		List<Link> vias = entry.link.stream()
				.filter(link -> Link.REL_VIA.equals(link._$rel)).toList();
		assertEquals(3, vias.size());
		assertEquals("/a/1", vias.get(0)._$href);
		assertEquals("i", vias.get(0)._$type);
		assertEquals("i", vias.get(1)._$type);
		assertEquals("/a/3", vias.get(2)._$href);
		assertEquals("d", vias.get(2)._$type);
		assertEquals("article", entry.category.get(0)._$scheme);
		assertEquals("article_table", entry.category.get(0)._$label);
	}

	@Test
	public void editEntry_uniqueKey_noTableNames() throws Exception {
		EntryBase entry1 = BdbqOutbox.editEntry(newEntry(), List.of("/a/1"), null, null);
		EntryBase entry2 = BdbqOutbox.editEntry(newEntry(), List.of("/a/1"), null, null);
		assertNotEquals(entry1.getMyUri(), entry2.getMyUri());
		assertNull(entry1.category);
	}

	@Test
	public void addCommitted() throws Exception {
		BdbqOutbox outbox = new BdbqOutbox(null);
		assertTrue(outbox.getCommittedUris().isEmpty());
		assertTrue(outbox.getDeletedTimes().isEmpty());

		EntryBase entry1 = BdbqOutbox.editEntry(newEntry(), List.of("/a/1"), List.of("/a/2"), null);
		entry1.updated = "2026-12-24T12:00:00.001+09:00";
		EntryBase entry2 = BdbqOutbox.editEntry(newEntry(), null, List.of("/a/3"), null);
		entry2.updated = "2026-12-24T12:00:00.002+09:00";
		outbox.addCommitted(entry1);
		outbox.addCommitted(entry2);

		assertEquals(List.of(entry1.getMyUri(), entry2.getMyUri()), outbox.getCommittedUris());
		// 削除したキーのみ、それぞれの記録の更新日時となる
		assertEquals(Map.of("/a/2", entry1.updated, "/a/3", entry2.updated),
				outbox.getDeletedTimes());
	}

	@Test
	public void isRetryTarget() {
		String checkDate = "2026-12-23T12:35:00.000+09:00";
		assertTrue(BigQueryBlogic.isRetryTarget("2026-12-23T12:34:59.999+09:00", checkDate));
		assertTrue(BigQueryBlogic.isRetryTarget(checkDate, checkDate));
		assertFalse(BigQueryBlogic.isRetryTarget("2026-12-23T12:35:00.001+09:00", checkDate));
		assertTrue(BigQueryBlogic.isRetryTarget(null, checkDate));
	}

}
