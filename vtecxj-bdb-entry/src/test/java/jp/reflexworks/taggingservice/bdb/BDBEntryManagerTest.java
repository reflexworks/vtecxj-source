package jp.reflexworks.taggingservice.bdb;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import jp.reflexworks.atom.entry.FeedBase;
import jp.reflexworks.atom.entry.Link;
import jp.reflexworks.taggingservice.context.BDBEntryContext;
import jp.reflexworks.taggingservice.env.BDBEnvConst;
import jp.reflexworks.taggingservice.exception.IllegalParameterException;
import jp.reflexworks.taggingservice.util.TaggingEntryUtil;

/**
 * 上書きしない登録と、照合付き削除のテスト.
 */
public class BDBEntryManagerTest {

	private static final String NS = "testns";

	private final BDBEntryManager manager = new BDBEntryManager();
	private final BDBEntryContext context = new BDBEntryContext(NS, NS, null, null);
	private TestBDBEnv env;

	@Before
	public void setUp() throws Exception {
		env = new TestBDBEnv();
	}

	@After
	public void tearDown() throws Exception {
		env.close();
	}

	private static byte[] bytes(String str) {
		return str.getBytes(StandardCharsets.UTF_8);
	}

	private byte[] get(String id) throws Exception {
		return manager.get(NS, id, NS, null, null);
	}

	private static FeedBase deleteFeed(String... idAndHashes) {
		FeedBase feed = TaggingEntryUtil.createAtomFeed();
		feed.link = new ArrayList<>();
		for (int i = 0; i < idAndHashes.length; i += 2) {
			Link link = new Link();
			link._$rel = Link.REL_SELF;
			link._$title = idAndHashes[i];
			link._$type = idAndHashes[i + 1];
			feed.link.add(link);
		}
		return feed;
	}

	/** 既に存在するEntryは上書きせず、IDを返す */
	@Test
	public void putIfAbsent() throws Exception {
		assertEquals(List.of(), context.putMultipleIfAbsent(List.of("/a,1"), List.of(bytes("a1"))));
		assertEquals(List.of("/a,1"), context.putMultipleIfAbsent(
				List.of("/a,1", "/b,1"), List.of(bytes("a2"), bytes("b1"))));
		assertArrayEquals(bytes("a1"), get("/a,1"));
		assertArrayEquals(bytes("b1"), get("/b,1"));
	}

	/** 最大サイズを超えるEntryは登録しない */
	@Test
	public void putIfAbsentTooLarge() throws Exception {
		assertThrows(IllegalParameterException.class, () -> context.putMultipleIfAbsent(
				List.of("/a,1"), List.of(new byte[(int)BDBEnvConst.ENTRY_MAX_BYTES_DEFAULT + 1])));
		assertNull(get("/a,1"));
	}

	/** これまでの登録更新は上書きする */
	@Test
	public void putMultiple() throws Exception {
		context.putMultiple(List.of("/a,1"), List.of(bytes("a1")));
		context.putMultiple(List.of("/a,1"), List.of(bytes("a2")));
		assertArrayEquals(bytes("a2"), get("/a,1"));
	}

	/** ハッシュ値の指定が無ければ、照合せずに削除する。既に無い場合も成功とする */
	@Test
	public void deleteOnce() throws Exception {
		context.putMultiple(List.of("/a,1"), List.of(bytes("a1")));
		assertEquals(List.of(), context.deleteOnce(deleteFeed("/a,1", null, "/b,1", null)));
		assertNull(get("/a,1"));
	}

	/** ハッシュ値が異なる場合は削除しない */
	@Test
	public void deleteOnceWithHash() throws Exception {
		context.putMultiple(List.of("/a,1", "/b,1"), List.of(bytes("a1"), bytes("changed")));
		String hashA = BDBEntryUtil.getHash(bytes("a1"));
		assertEquals(List.of("/b,1"), context.deleteOnce(
				deleteFeed("/a,1", hashA, "/b,1", BDBEntryUtil.getHash(bytes("b1")), "/c,1", hashA)));
		assertNull(get("/a,1"));
		assertArrayEquals(bytes("changed"), get("/b,1"));
	}

	/** IDの指定が無いものを含む場合は、1件も削除しない */
	@Test
	public void deleteOnceIllegal() throws Exception {
		context.putMultiple(List.of("/a,1"), List.of(bytes("a1")));
		assertThrows(IllegalParameterException.class,
				() -> context.deleteOnce(deleteFeed("/a,1", null, null, null)));
		assertArrayEquals(bytes("a1"), get("/a,1"));
	}

	/** SHA-256ハッシュ値 */
	@Test
	public void getHash() {
		assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
				BDBEntryUtil.getHash(bytes("abc")));
		assertTrue(BDBEntryUtil.getHash(new byte[0]).length() == 64);
		assertFalse(BDBEntryUtil.getHash(bytes("a")).equals(BDBEntryUtil.getHash(bytes("b"))));
	}

}
