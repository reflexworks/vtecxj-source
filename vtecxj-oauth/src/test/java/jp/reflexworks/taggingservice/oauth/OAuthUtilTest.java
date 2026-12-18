package jp.reflexworks.taggingservice.oauth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import jp.reflexworks.taggingservice.exception.AuthenticationException;
import jp.reflexworks.taggingservice.exception.IllegalParameterException;
import jp.reflexworks.taggingservice.oauth.provider.LineProvider;

/**
 * OAuthUtil のテスト.
 * 環境(Redis、プロパティ)に依存しない処理のみ対象とする。
 */
public class OAuthUtilTest {

	/**
	 * PKCE code_challenge (S256) の計算.
	 * RFC 7636 Appendix B のテストベクタを使用する。
	 */
	@Test
	public void testGetCodeChallenge() {
		String codeVerifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
		assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
				OAuthUtil.getCodeChallenge(codeVerifier));
	}

	/**
	 * ソーシャルアカウントの文字種チェック : 正常.
	 */
	@Test
	public void testCheckSocialAccountValid() throws Exception {
		// LINEのユーザID形式
		OAuthUtil.checkSocialAccount("line", "U4af4980629a0f8a6c9a0a3b2c1d0e9f8");
		// 数字のみ、記号(- _ .)を含むもの
		OAuthUtil.checkSocialAccount("line", "1234567890");
		OAuthUtil.checkSocialAccount("line", "abc-DEF_123.xyz");
	}

	/**
	 * ソーシャルアカウントの文字種チェック : 使用できない文字を含む場合はエラー.
	 */
	@Test
	public void testCheckSocialAccountInvalid() {
		String[] invalids = {null, "", " ", "abc/def", "../abc", "abc?x=1", "abc def",
				"abc@@line", "abc#", "あいう", "abc%2F"};
		for (String invalid : invalids) {
			try {
				OAuthUtil.checkSocialAccount("line", invalid);
				fail("AuthenticationException is expected. value=" + invalid);
			} catch (AuthenticationException e) {
				// OK
			}
		}
	}

	/**
	 * プロバイダ名の検証 : 正常.
	 */
	@Test
	public void testGetOAuthProviderValid() {
		OAuthProvider provider = OAuthUtil.getOAuthProvider("line");
		assertTrue(provider instanceof LineProvider);
		assertEquals("line", provider.getProviderName());
	}

	/**
	 * プロバイダ名の検証 : 実装クラスがない、大文字小文字が異なる場合はエラー.
	 */
	@Test
	public void testGetOAuthProviderInvalid() {
		String[] invalids = {null, "", "Line", "LINE", "lINE", "line/x", "../line", "github", "google", "xxx"};
		for (String invalid : invalids) {
			try {
				OAuthUtil.getOAuthProvider(invalid);
				fail("IllegalParameterException is expected. value=" + invalid);
			} catch (IllegalParameterException e) {
				// OK
			}
		}
	}

}
