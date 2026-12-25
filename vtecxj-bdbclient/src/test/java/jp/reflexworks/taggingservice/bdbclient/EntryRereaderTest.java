package jp.reflexworks.taggingservice.bdbclient;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import jp.reflexworks.atom.entry.EntryBase;
import jp.reflexworks.atom.entry.Link;

/**
 * Entry本体の読み直しのテスト.
 */
public class EntryRereaderTest {

	/** 呼び出しごとに、キーに対応する次のIDを返すデータ取得元 */
	private static class TestSource implements EntryRereader.Source {
		final Map<String, Deque<String>> ids = new HashMap<>();
		final Map<String, EntryBase> bodies = new HashMap<>();
		final List<List<String>> idRequests = new ArrayList<>();
		int entryRequests = 0;

		TestSource ids(String uri, String... values) {
			ids.put(uri, new ArrayDeque<>(Arrays.asList(values)));
			return this;
		}

		EntryBase body(String id) {
			EntryBase entry = new TestEntry();
			entry.id = id;
			bodies.put(id, entry);
			return entry;
		}

		@Override
		public Map<String, String> getIds(List<String> uris) {
			idRequests.add(uris);
			Map<String, String> ret = new HashMap<>();
			for (String uri : uris) {
				Deque<String> deque = ids.get(uri);
				String id = deque.size() > 1 ? deque.poll() : deque.peek();
				ret.put(uri, id.isEmpty() ? null : id);
			}
			return ret;
		}

		@Override
		public Map<String, EntryBase> getEntries(List<String> reqIds) {
			entryRequests++;
			Map<String, EntryBase> ret = new HashMap<>();
			for (String id : reqIds) {
				ret.put(id, bodies.get(id));
			}
			return ret;
		}
	}

	private static Map<String, String> missing(String... uriAndIds) {
		Map<String, String> ret = new LinkedHashMap<>();
		for (int i = 0; i < uriAndIds.length; i += 2) {
			ret.put(uriAndIds[i], uriAndIds[i + 1]);
		}
		return ret;
	}

	/** IDが変わった場合、1回の読み直しで新しい本体を返す */
	@Test
	public void changedId() throws Exception {
		TestSource source = new TestSource().ids("/a", "/a,2");
		EntryBase body = source.body("/a,2");
		EntryRereader.Result result = new EntryRereader(source, 5, 0).reread(missing("/a", "/a,1"));
		assertSame(body, result.entries.get("/a"));
		assertEquals(1, source.idRequests.size());
		assertTrue(result.losts.isEmpty());
		assertTrue(result.exceededs.isEmpty());
	}

	/** IDが無くなった場合、データなしとする。本体は読まない */
	@Test
	public void deleted() throws Exception {
		TestSource source = new TestSource().ids("/a", "");
		EntryRereader.Result result = new EntryRereader(source, 5, 0).reread(missing("/a", "/a,1"));
		assertTrue(result.entries.isEmpty());
		assertTrue(result.losts.isEmpty());
		assertTrue(result.exceededs.isEmpty());
		assertEquals(0, source.entryRequests);
	}

	/** 同じIDが2回続いて本体が無い場合、失われたとみなして止まる */
	@Test
	public void lost() throws Exception {
		TestSource source = new TestSource().ids("/a", "/a,1");
		EntryRereader.Result result = new EntryRereader(source, 5, 0).reread(missing("/a", "/a,1"));
		assertEquals(Collections.singletonMap("/a", "/a,1"), result.losts);
		assertTrue(result.exceededs.isEmpty());
		assertEquals(2, source.idRequests.size());
	}

	/** 同じIDの後にIDが変わった場合は、失われたとみなさない */
	@Test
	public void sameThenChanged() throws Exception {
		TestSource source = new TestSource().ids("/a", "/a,1", "/a,2");
		EntryBase body = source.body("/a,2");
		EntryRereader.Result result = new EntryRereader(source, 5, 0).reread(missing("/a", "/a,1"));
		assertSame(body, result.entries.get("/a"));
	}

	/** 更新され続けた場合、上限回数で止まり、データなしと区別する */
	@Test
	public void exceeded() throws Exception {
		TestSource source = new TestSource().ids("/a", "/a,2", "/a,3", "/a,4", "/a,5", "/a,6", "/a,7");
		EntryRereader.Result result = new EntryRereader(source, 5, 0).reread(missing("/a", "/a,1"));
		assertEquals(Collections.singleton("/a"), result.exceededs);
		assertTrue(result.losts.isEmpty());
		assertEquals(5, source.idRequests.size());
	}

	/** 複数件は、残ったものだけをまとめて読み直す */
	@Test
	public void multiple() throws Exception {
		TestSource source = new TestSource().ids("/a", "/a,2").ids("/b", "").ids("/c", "/c,1");
		EntryBase body = source.body("/a,2");
		EntryRereader.Result result = new EntryRereader(source, 5, 0).reread(
				missing("/a", "/a,1", "/b", "/b,1", "/c", "/c,1"));
		assertSame(body, result.entries.get("/a"));
		assertEquals(1, result.entries.size());
		assertEquals(Collections.singletonMap("/c", "/c,1"), result.losts);
		assertEquals(Arrays.asList(Arrays.asList("/a", "/b", "/c"), Arrays.asList("/c")),
				source.idRequests);
	}

	/** IDが変わった場合は待たず、同じ場合だけ待つ */
	@Test
	public void waitOnlySameId() throws Exception {
		TestSource changed = new TestSource().ids("/a", "/a,2", "/a,3");
		changed.body("/a,3");
		long start = System.nanoTime();
		new EntryRereader(changed, 5, 300).reread(missing("/a", "/a,1"));
		assertTrue((System.nanoTime() - start) / 1000000 < 300);

		TestSource same = new TestSource().ids("/a", "/a,1");
		start = System.nanoTime();
		new EntryRereader(same, 5, 300).reread(missing("/a", "/a,1"));
		assertTrue((System.nanoTime() - start) / 1000000 >= 290);
	}

	/** 本体が取得できなかったキーだけを抽出する。IDなしと、取得済みのIDのエイリアスは含めない */
	@Test
	public void getMissingIds() {
		EntryBase entry = new TestEntry();
		entry.id = "/a,1";
		Map<String, String> ret = BDBClientRetrieveManager.getMissingIds(
				Arrays.asList(link("/a", "/a,1"), link("/alias", "/a,1"), link("/b", "/b,3"),
						link("/c", null)),
				Arrays.asList(entry, null));
		assertEquals(Collections.singletonMap("/b", "/b,3"), ret);
	}

	private static Link link(String uri, String id) {
		Link link = new Link();
		link._$href = uri;
		link._$title = id;
		return link;
	}

}
