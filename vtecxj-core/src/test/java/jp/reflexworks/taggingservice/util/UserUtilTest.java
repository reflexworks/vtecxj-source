package jp.reflexworks.taggingservice.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * UserUtil のテスト.
 */
public class UserUtilTest {

	/**
	 * editAccount : ソーシャルログイン以外のアカウントは、従来どおり小文字化・使用不可文字除去・@以前の"."除去を行うこと.
	 */
	@Test
	public void testEditAccount() {
		assertEquals("testuser@example.com", UserUtil.editAccount("Test.User+@Example.com"));
		assertEquals("testuser@example.com", UserUtil.editAccount("testuser@example.com"));
		assertEquals("abc", UserUtil.editAccount("ABC"));
		assertEquals("", UserUtil.editAccount("+&="));
		assertNull(UserUtil.editAccount(null));
	}

	/**
	 * editAccount : ソーシャルログインのアカウント(@@を含む)は小文字化しないこと.
	 */
	@Test
	public void testEditAccountSocial() {
		// LINEのアカウント
		assertEquals("U4af4980629a0f8a6c9a0a3b2c1d0e9f8@@line",
				UserUtil.editAccount("U4af4980629a0f8a6c9a0a3b2c1d0e9f8@@line"));
		// 小文字で指定された場合はそのまま (小文字のアカウントとして扱う)
		assertEquals("u4af4980629a0f8a6c9a0a3b2c1d0e9f8@@line",
				UserUtil.editAccount("u4af4980629a0f8a6c9a0a3b2c1d0e9f8@@line"));
		// 使用不可文字は除去する
		assertEquals("Uabcx@@line", UserUtil.editAccount("Uabc&x@@line"));
		// 使用不可文字の除去後に@@となる場合もソーシャルログインのアカウントとみなす
		assertEquals("Uabc@@line", UserUtil.editAccount("Uabc@+@line"));
		// "."は除去しない
		assertEquals("abc.XYZ@@line", UserUtil.editAccount("abc.XYZ@@line"));
		assertEquals("a.b-c_D@@line", UserUtil.editAccount("a.b-c_D@@line"));
	}

	/**
	 * isSocialAccount.
	 */
	@Test
	public void testIsSocialAccount() {
		assertTrue(UserUtil.isSocialAccount("Uabc@@line"));
		assertTrue(UserUtil.isSocialAccount("@@"));
		assertFalse(UserUtil.isSocialAccount("test@example.com"));
		assertFalse(UserUtil.isSocialAccount("abc@line@x"));
		assertFalse(UserUtil.isSocialAccount(""));
		assertFalse(UserUtil.isSocialAccount(null));
	}

}
