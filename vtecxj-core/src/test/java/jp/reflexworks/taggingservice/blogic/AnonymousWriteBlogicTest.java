package jp.reflexworks.taggingservice.blogic;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.regex.Pattern;

import org.junit.Test;

import jp.reflexworks.servlet.HttpStatus;
import jp.reflexworks.taggingservice.exception.InvalidServiceSettingException;
import jp.reflexworks.taggingservice.exception.RateLimitException;
import jp.reflexworks.taggingservice.util.ReflexCheckUtil;

/**
 * AnonymousWriteBlogic のテスト.
 */
public class AnonymousWriteBlogicTest {

	private static final String NAME = "_ratelimit.anonymous.write";
	private static final String FOLDER = "/shipper/1/tenant/2/shop/abc/ec_order";

	@Test
	public void parseLimit() throws Exception {
		AnonymousWriteBlogic.Limit limit = AnonymousWriteBlogic.parseLimit(NAME, " 20/60 ");
		assertEquals(20, limit.count());
		assertEquals(60, limit.sec());
		assertNull(AnonymousWriteBlogic.parseLimit(NAME, null));
		assertNull(AnonymousWriteBlogic.parseLimit(NAME, ""));
	}

	@Test
	public void parseLimit_invalid() {
		for (String value : new String[]{"20", "0/60", "20/0", "-1/60", "a/b", "20/60/1", "20 / 60"}) {
			try {
				AnonymousWriteBlogic.parseLimit(NAME, value);
				fail(value);
			} catch (InvalidServiceSettingException e) {
				assertTrue(e.getMessage().contains(NAME));
			}
		}
	}

	@Test
	public void checkSitekey() throws Exception {
		AnonymousWriteBlogic.checkSitekey("sitekey");
		for (String value : new String[]{null, ""}) {
			try {
				AnonymousWriteBlogic.checkSitekey(value);
				fail(value);
			} catch (InvalidServiceSettingException e) {
				assertTrue(e.getMessage().contains("_recaptcha.sitekey"));
			}
		}
	}

	@Test
	public void window() throws Exception {
		AnonymousWriteBlogic.Limit limit = AnonymousWriteBlogic.parseLimit(NAME, "20/60");
		assertEquals(limit.window(120), limit.window(179));
		assertNotEquals(limit.window(179), limit.window(180));
		assertEquals(60, limit.retryAfter(120));
		assertEquals(1, limit.retryAfter(179));
	}

	@Test
	public void toIpKey() {
		assertEquals("203.0.113.5", AnonymousWriteBlogic.toIpKey(" 203.0.113.5 "));
		// IPv6は先頭64ビットが同じなら同じキー
		assertEquals("2001_db8_1_2", AnonymousWriteBlogic.toIpKey("2001:db8:1:2::1"));
		assertEquals("2001_db8_1_2", AnonymousWriteBlogic.toIpKey("[2001:0DB8:1:2:ffff:1:2:3]"));
		assertEquals("0_0_0_0", AnonymousWriteBlogic.toIpKey("::1"));
		// IPv4射影アドレス
		assertEquals("203.0.113.5", AnonymousWriteBlogic.toIpKey("::ffff:203.0.113.5"));
	}

	@Test
	public void toIpKey_invalid() {
		for (String ip : new String[]{null, "", "unknown", "256.0.0.1", "1.2.3", "example.com",
				"203.0.113.5/../total", "203.0.113.5, 10.0.0.1", "1:2:3", "fe80::1%eth0"}) {
			assertNull(ip, AnonymousWriteBlogic.toIpKey(ip));
		}
	}

	@Test
	public void counterUri() {
		String uri = AnonymousWriteBlogic.getCounterUri(FOLDER, "2001_db8_1_2", 29000000L);
		// キーとして使用できる文字であること
		ReflexCheckUtil.checkUri(uri);
		assertEquals(5, uri.chars().filter(c -> c == '/').count());
		assertNotEquals(uri, AnonymousWriteBlogic.getCounterUri(FOLDER + "2", "2001_db8_1_2", 29000000L));
	}

	@Test
	public void matchesSelfOrParent() throws Exception {
		Pattern pattern = AnonymousWriteBlogic.parsePattern("_captcha.required.anonymous",
				"^/shipper/[0-9]+/tenant/[0-9]+/shop/[^/]+/ec_order$");
		assertTrue(AnonymousWriteBlogic.matchesSelfOrParent(pattern, FOLDER));
		assertTrue(AnonymousWriteBlogic.matchesSelfOrParent(pattern, FOLDER + "/_"));
		assertTrue(AnonymousWriteBlogic.matchesSelfOrParent(pattern, FOLDER + "/001/item/1"));
		assertFalse(AnonymousWriteBlogic.matchesSelfOrParent(pattern, FOLDER + "_card/001"));
		assertFalse(AnonymousWriteBlogic.matchesSelfOrParent(pattern, "/shipper/1"));
		assertFalse(AnonymousWriteBlogic.matchesSelfOrParent(null, FOLDER));
	}

	@Test(expected = InvalidServiceSettingException.class)
	public void parsePattern_invalid() throws Exception {
		AnonymousWriteBlogic.parsePattern("_captcha.required.anonymous", "^/a(");
	}

	@Test
	public void rateLimitException() {
		RateLimitException e = new RateLimitException(30, "folder=/a");
		assertEquals(30, e.getRetryAfterSec());
		assertEquals(429, HttpStatus.SC_TOO_MANY_REQUESTS);
		// レスポンスするメッセージにフォルダやIPアドレスを含めない
		assertEquals("Too many requests.", e.getMessage());
	}

}
