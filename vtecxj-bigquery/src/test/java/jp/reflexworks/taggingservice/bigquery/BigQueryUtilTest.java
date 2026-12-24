package jp.reflexworks.taggingservice.bigquery;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Date;

import org.junit.Test;

import jp.reflexworks.taggingservice.util.MetadataUtil;
import jp.sourceforge.reflex.util.DateUtil;

/**
 * BigQueryUtilのテスト.
 */
public class BigQueryUtilTest {

	/** yyyy-MM-dd HH:mm:ss.SSSSSS */
	private static final String PATTERN = "\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\\.\\d{6}";

	@Test
	public void convertBdbUpdated() throws Exception {
		// BDBの更新日時と同じ生成方法
		String bdbUpdated = MetadataUtil.getCurrentTime();
		String result = BigQueryUtil.convertBdbUpdated(bdbUpdated);
		assertTrue(result, result.matches(PATTERN));
		// ミリ秒まで一致する
		assertEquals(bdbUpdated.substring(0, 23).replace('T', ' '), result.substring(0, 23));
	}

	@Test
	public void convertBdbUpdated_timeZone() throws Exception {
		// サーバのタイムゾーンの日時に変換される
		Date date = DateUtil.getDate("2026-12-24T03:00:00.123+00:00");
		assertEquals(BigQueryUtil.convertDateForBigquery(date),
				BigQueryUtil.convertBdbUpdated("2026-12-24T12:00:00.123+09:00").substring(0, 23));
	}

	@Test
	public void convertBdbUpdated_order() {
		// ミリ秒が異なれば、変換の順番に関わらず更新日時の順となる
		String newer = BigQueryUtil.convertBdbUpdated("2026-12-24T12:00:00.124+09:00");
		String older = BigQueryUtil.convertBdbUpdated("2026-12-24T12:00:00.123+09:00");
		assertTrue(newer.compareTo(older) > 0);
	}

	@Test
	public void convertBdbUpdated_noValue() {
		// BDBの更新日時がない、または不正な場合は現在日時
		for (String value : new String[]{null, "", "invalid-date"}) {
			String before = BigQueryUtil.convertDateForBigquery(new Date());
			String result = BigQueryUtil.convertBdbUpdated(value);
			assertTrue(result, result.matches(PATTERN));
			assertTrue(result.compareTo(before) >= 0);
		}
	}

}
