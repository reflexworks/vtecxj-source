package jp.reflexworks.taggingservice.plugin.def;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * LogManagerDefault のテスト.
 */
public class LogManagerDefaultTest {

	@Test
	public void maskRequestHeader() {
		assertEquals("abcde*****", LogManagerDefault.maskRequestHeader("X-APIKEY", "abcdefghijk"));
		assertEquals("abcde*****", LogManagerDefault.maskRequestHeader("x-apikey", "abcdefghijk"));
		assertEquals("APIKey abcde*****",
				LogManagerDefault.maskRequestHeader("Authorization", "APIKey abcdefghijk"));
		assertEquals("SID=abcde*****; a=b",
				LogManagerDefault.maskRequestHeader("Cookie", "SID=abcdefghijk; a=b"));
		assertEquals("203.0.113.1",
				LogManagerDefault.maskRequestHeader("X-Vtecx-Client-IP", "203.0.113.1"));
	}

}
