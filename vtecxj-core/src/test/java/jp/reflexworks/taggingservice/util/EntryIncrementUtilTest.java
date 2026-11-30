package jp.reflexworks.taggingservice.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.text.ParseException;
import java.util.ArrayList;

import org.junit.Before;
import org.junit.Test;

import jp.reflexworks.atom.entry.EntryBase;
import jp.reflexworks.atom.mapper.FeedTemplateMapper;
import jp.reflexworks.taggingservice.exception.IllegalParameterException;

/**
 * EntryIncrementUtil のテスト.
 */
public class EntryIncrementUtilTest {

	private static final String SECRETKEY = "testsecret";

	private static final String[] TEMPLATE = {
		"default{}",
		"stock",
		" item_code",
		" allocation_number(int){0~2147483647}",
		" available_stock(int){0~2147483647}",
		" total_number(long)",
		" lots{}",
		"  lot_number",
		"  quantity(int)",
	};

	private FeedTemplateMapper mapper;

	@Before
	public void setUp() throws Exception {
		mapper = new FeedTemplateMapper(TEMPLATE, null, 30, SECRETKEY);
	}

	private EntryBase entry(String id, String uri, String stockJson) throws Exception {
		StringBuilder sb = new StringBuilder();
		sb.append("{\"entry\" : {");
		if (id != null) {
			sb.append("\"id\" : \"").append(id).append("\", ");
		}
		if (uri != null) {
			sb.append("\"link\" : [{\"___rel\" : \"self\", \"___href\" : \"").append(uri).append("\"}], ");
		}
		sb.append("\"stock\" : ").append(stockJson);
		sb.append("}}");
		return (EntryBase) mapper.fromJSON(sb.toString());
	}

	private void assertCheckFails(EntryBase entry, String expected) {
		try {
			EntryIncrementUtil.checkIncrementEntry(entry, mapper);
			fail("expected IllegalParameterException");
		} catch (IllegalParameterException e) {
			assertTrue(e.getMessage(), e.getMessage().indexOf(expected) >= 0);
		}
	}

	// --- isIncrement ---

	@Test
	public void testIsIncrement() throws Exception {
		assertTrue(EntryIncrementUtil.isIncrement(entry("?_increment", "/stock/S001", "{}")));
		assertTrue(EntryIncrementUtil.isIncrement(entry("/stock/S001,3?_increment", "/stock/S001", "{}")));
		assertFalse(EntryIncrementUtil.isIncrement(entry("?_delete", "/stock/S001", "{}")));
		assertFalse(EntryIncrementUtil.isIncrement(entry("/stock/S001,3", "/stock/S001", "{}")));
		assertFalse(EntryIncrementUtil.isIncrement(entry(null, "/stock/S001", "{}")));
	}

	// --- checkIncrementEntry ---

	@Test
	public void testCheckOk() throws Exception {
		EntryIncrementUtil.checkIncrementEntry(entry("?_increment", "/stock/S001",
				"{\"allocation_number\" : 3, \"available_stock\" : -3}"), mapper);
		EntryIncrementUtil.checkIncrementEntry(entry("?_increment", "/stock/S001",
				"{\"total_number\" : 10000000000}"), mapper);
	}

	@Test
	public void testCheckRequiresKey() throws Exception {
		assertCheckFails(entry("?_increment", null, "{\"allocation_number\" : 3}"),
				"The key");
		assertCheckFails(entry("?_increment", "/stock/#", "{\"allocation_number\" : 3}"),
				"The key");
	}

	@Test
	public void testCheckRejectsNonNumeric() throws Exception {
		assertCheckFails(entry("?_increment", "/stock/S001",
				"{\"allocation_number\" : 3, \"item_code\" : \"A001\"}"),
				"Only Integer or Long");
	}

	@Test
	public void testCheckRejectsAtomItem() throws Exception {
		EntryBase e = entry("?_increment", "/stock/S001", "{\"allocation_number\" : 3}");
		e.title = "title";
		assertCheckFails(e, "Only Integer or Long");
	}

	@Test
	public void testCheckRejectsArrayItem() throws Exception {
		assertCheckFails(entry("?_increment", "/stock/S001",
				"{\"lots\" : [{\"lot_number\" : \"L1\", \"quantity\" : 1}]}"),
				"Items in an array");
	}

	@Test
	public void testCheckRequiresTarget() throws Exception {
		assertCheckFails(entry("?_increment", "/stock/S001", "{}"),
				"No item to increment");
	}

	// --- apply ---

	@Test
	public void testApplyUpdate() throws Exception {
		EntryBase current = entry("/stock/S001,5", "/stock/S001",
				"{\"item_code\" : \"A001\", \"allocation_number\" : 5, \"available_stock\" : 10, \"total_number\" : 100}");
		EntryBase delta = entry("?_increment", "/stock/S001",
				"{\"allocation_number\" : 3, \"available_stock\" : -3}");

		EntryIncrementUtil.apply(current, delta, mapper);

		assertEquals(Integer.valueOf(8), delta.getValue("stock.allocation_number"));
		assertEquals(Integer.valueOf(7), delta.getValue("stock.available_stock"));
		// 指定していない項目は現在値が引き継がれる (マージで stock ごと置き換わっても消えない)
		assertEquals(Long.valueOf(100L), delta.getValue("stock.total_number"));
		assertEquals("A001", delta.getValue("stock.item_code"));
		// 現在のEntryは変更しない (変更前Entryとしてインデックス更新等に使われるため)
		assertEquals(Integer.valueOf(5), current.getValue("stock.allocation_number"));
		assertEquals(Integer.valueOf(10), current.getValue("stock.available_stock"));
	}

	@Test
	public void testMergeKeepsUnspecifiedItems() throws Exception {
		EntryBase current = entry("/stock/S001,5", "/stock/S001",
				"{\"item_code\" : \"A001\", \"allocation_number\" : 5, \"available_stock\" : 10}");
		EntryBase delta = entry("?_increment", "/stock/S001", "{\"allocation_number\" : 3}");
		delta.id = null;

		EntryIncrementUtil.apply(current, delta, mapper);
		EntryBase merged = TaggingEntryUtil.mergeUpdateEntry(current, delta, mapper);

		assertEquals(Integer.valueOf(8), merged.getValue("stock.allocation_number"));
		assertEquals(Integer.valueOf(10), merged.getValue("stock.available_stock"));
		assertEquals("A001", merged.getValue("stock.item_code"));
	}

	@Test
	public void testApplyInsertTreatsCurrentAsZero() throws Exception {
		EntryBase delta = entry("?_increment", "/stock/S001",
				"{\"allocation_number\" : 3, \"total_number\" : 10000000000}");

		EntryIncrementUtil.apply(null, delta, mapper);

		assertEquals(Integer.valueOf(3), delta.getValue("stock.allocation_number"));
		assertEquals(Long.valueOf(10000000000L), delta.getValue("stock.total_number"));
	}

	@Test
	public void testApplyCurrentNullItemTreatsAsZero() throws Exception {
		EntryBase current = entry("/stock/S001,1", "/stock/S001", "{\"item_code\" : \"A001\"}");
		EntryBase delta = entry("?_increment", "/stock/S001", "{\"allocation_number\" : 2}");

		EntryIncrementUtil.apply(current, delta, mapper);

		assertEquals(Integer.valueOf(2), delta.getValue("stock.allocation_number"));
	}

	@Test
	public void testApplyIntOverflow() throws Exception {
		EntryBase current = entry("/stock/S001,1", "/stock/S001",
				"{\"allocation_number\" : 2147483647}");
		EntryBase delta = entry("?_increment", "/stock/S001", "{\"allocation_number\" : 1}");
		try {
			EntryIncrementUtil.apply(current, delta, mapper);
			fail("expected IllegalParameterException");
		} catch (IllegalParameterException e) {
			assertTrue(e.getMessage(), e.getMessage().indexOf("Overflow") >= 0);
		}
	}

	@Test
	public void testValidateAfterApplyChecksMinimum() throws Exception {
		EntryBase current = entry("/stock/S001,1", "/stock/S001",
				"{\"available_stock\" : 2}");
		EntryBase delta = entry("?_increment", "/stock/S001", "{\"available_stock\" : -3}");

		EntryIncrementUtil.apply(current, delta, mapper);
		assertEquals(Integer.valueOf(-1), delta.getValue("stock.available_stock"));
		try {
			delta.validate("123", new ArrayList<String>());
			fail("expected ParseException");
		} catch (ParseException e) {
			assertTrue(e.getMessage(), e.getMessage().indexOf("Minimum number of 'available_stock' not met.") >= 0);
		}
	}
}
