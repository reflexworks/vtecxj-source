package jp.reflexworks.taggingservice.oauth;

import java.io.IOException;

import jp.reflexworks.taggingservice.api.RequestInfo;
import jp.reflexworks.taggingservice.exception.TaggingException;

/**
 * OAuth2 provider interface.
 * <p>
 * 実装クラスは以下の命名規則に従うこと。
 * <ul>
 * <li>パッケージ: jp.reflexworks.taggingservice.oauth.provider</li>
 * <li>クラス名: プロバイダ名(先頭のみ大文字) + "Provider"</li>
 * </ul>
 * プロバイダとのやりとり(認可URLの生成、トークン交換、ユーザ識別情報の取得)は全て実装クラスで行う。
 * client_secret はvte.cxの外に出さない。
 * </p>
 */
public interface OAuthProvider {

	/**
	 * OAuthプロバイダ名を取得.
	 * @return OAuthプロバイダ名
	 */
	public String getProviderName();

	/**
	 * 認可リクエストURLを生成.
	 * @param state state
	 * @param codeChallenge PKCEのcode_challenge (S256)
	 * @param serviceName サービス名
	 * @return 認可リクエストURL
	 */
	public String getAuthorizationUrl(String state, String codeChallenge, String serviceName)
	throws IOException, TaggingException;

	/**
	 * 認可コードをアクセストークンに交換し、ユーザ識別情報を取得する.
	 * @param code 認可コード
	 * @param codeVerifier PKCEのcode_verifier
	 * @param serviceName サービス名
	 * @param requestInfo リクエスト情報 (ログ用)
	 * @return ユーザ識別情報
	 */
	public OAuthInfo getOAuthInfo(String code, String codeVerifier, String serviceName,
			RequestInfo requestInfo)
	throws IOException, TaggingException;

}
