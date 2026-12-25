package jp.reflexworks.taggingservice.bdbclient;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.TimeZone;

import org.junit.Test;

import jp.reflexworks.atom.entry.EntryBase;
import jp.sourceforge.reflex.util.DateUtil;

/**
 * 更新日時の決め方のテスト.
 */
public class UpdateTimeTest {

	private static final long NOW = 1798000000123L;

	private static EntryBase entry(String updated) {
		EntryBase entry = new TestEntry();
		entry.id = "/a,1";
		entry.updated = updated;
		return entry;
	}

	private static String format(long time) {
		return DateUtil.getDateTimeMillisec(new Date(time), TimeZone.getDefault().getID());
	}

	private static String updateTime(EntryBase... entries) {
		return BDBClientUtil.getUpdateTime(new Date(NOW), Arrays.asList(entries));
	}

	/** 登録、または現在のEntryが古い場合は現在時刻 */
	@Test
	public void now() {
		assertEquals(format(NOW), BDBClientUtil.getUpdateTime(new Date(NOW), Collections.emptyList()));
		assertEquals(format(NOW), updateTime(null, entry(format(NOW - 1000))));
	}

	/** 現在のEntryが同時刻、または先の時刻の場合は、最も新しいupdated + 1ミリ秒 */
	@Test
	public void afterCurrent() {
		assertEquals(format(NOW + 1), updateTime(entry(format(NOW))));
		assertEquals(format(NOW + 1001),
				updateTime(entry(format(NOW + 10)), null, entry(format(NOW + 1000))));
	}

	/** タイムゾーンが異なっても、日時として比較する */
	@Test
	public void timezone() {
		assertEquals(format(NOW + 1001),
				updateTime(entry(DateUtil.getDateTimeMillisec(new Date(NOW + 1000), "UTC"))));
	}

	/** 空、または日時として読めないupdatedは除く */
	@Test
	public void invalid() {
		assertEquals(format(NOW), updateTime(entry(null), entry(""), entry("abc"),
				entry("invalid-updated-value")));
	}

}
