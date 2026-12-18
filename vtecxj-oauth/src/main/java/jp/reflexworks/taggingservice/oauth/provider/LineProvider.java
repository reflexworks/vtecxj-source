package jp.reflexworks.taggingservice.oauth.provider;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jp.reflexworks.servlet.HttpStatus;
import jp.reflexworks.servlet.ReflexServletConst;
import jp.reflexworks.taggingservice.api.RequestInfo;
import jp.reflexworks.taggingservice.exception.TaggingException;
import jp.reflexworks.taggingservice.oauth.OAuthConst;
import jp.reflexworks.taggingservice.oauth.OAuthInfo;
import jp.reflexworks.taggingservice.oauth.OAuthProvider;
import jp.reflexworks.taggingservice.oauth.OAuthResponseInfo;
import jp.reflexworks.taggingservice.oauth.OAuthUtil;
import jp.reflexworks.taggingservice.util.Constants;
import jp.reflexworks.taggingservice.util.LogUtil;
import jp.sourceforge.reflex.util.StringUtils;

/**
 * OAuthプロバイダ : LINE
 * <p>
 * LINEログイン v2.1 を使用する。scopeは profile のみ。
 * 認可コードフローにPKCE(S256)を使用する。
 * </p>
 */
public class LineProvider implements OAuthProvider {

	/** 認証URL (GET) */
	private static final String AUTHORIZATION_URL = "https://access.line.me/oauth2/v2.1/authorize";
	/** アクセストークンURL (POST) */
	private static final String ACCESSTOKEN_URL = "https://api.line.me/oauth2/v2.1/token";
	/** アクセストークン取得メソッド */
	private static final String ACCESSTOKEN_METHOD = Constants.POST;
	/**
	 * ユーザ情報取得URL (GET)
	 * Header
	 *   Authorization: Bearer {Access token}
	 */
	private static final String USER_URL = "https://api.line.me/v2/profile";
	/** ユーザ情報取得メソッド */
	private static final String USER_METHOD = Constants.GET;
	/** scope */
	private static final String SCOPE = "profile";
	/** ユーザ情報 : ユーザID (GUID) */
	private static final String GUID = "userId";
	/** ユーザ情報 : ニックネーム */
	private static final String NICKNAME = "displayName";
	/** エラーレスポンス : error_description */
	private static final String ERROR_DESCRIPTION = "error_description";

	/** ロガー. */
	private Logger logger = LoggerFactory.getLogger(this.getClass());

	/** プロバイダ名 */
	private final String providerName = OAuthUtil.getProviderName(this.getClass());

	/**
	 * プロバイダ名を取得.
	 * @return プロバイダ名
	 */
	@Override
	public String getProviderName() {
		return providerName;
	}

	/**
	 * 認可リクエストURLを生成.
	 * @param state state
	 * @param codeChallenge PKCEのcode_challenge (S256)
	 * @param serviceName サービス名
	 * @return 認可リクエストURL
	 */
	@Override
	public String getAuthorizationUrl(String state, String codeChallenge, String serviceName)
	throws IOException, TaggingException {
		String clientId = OAuthUtil.getClientId(getProviderName(), serviceName);
		String redirectUri = OAuthUtil.getRedirectUri(getProviderName(), serviceName);

		StringBuilder sb = new StringBuilder();
		sb.append(AUTHORIZATION_URL);
		sb.append("?");
		sb.append(OAuthConst.PARAM_RESPONSE_TYPE);
		sb.append("=");
		sb.append(OAuthConst.CODE);
		sb.append("&");
		sb.append(OAuthConst.PARAM_CLIENT_ID);
		sb.append("=");
		sb.append(OAuthUtil.urlEncode(clientId));	// チャネルID
		sb.append("&");
		sb.append(OAuthConst.PARAM_REDIRECT_URI);
		sb.append("=");
		sb.append(OAuthUtil.urlEncode(redirectUri));
		sb.append("&");
		sb.append(OAuthConst.PARAM_STATE);
		sb.append("=");
		sb.append(OAuthUtil.urlEncode(state));
		sb.append("&");
		sb.append(OAuthConst.PARAM_SCOPE);
		sb.append("=");
		sb.append(SCOPE);
		if (!StringUtils.isBlank(codeChallenge)) {
			sb.append("&");
			sb.append(OAuthConst.PARAM_CODE_CHALLENGE);
			sb.append("=");
			sb.append(OAuthUtil.urlEncode(codeChallenge));
			sb.append("&");
			sb.append(OAuthConst.PARAM_CODE_CHALLENGE_METHOD);
			sb.append("=");
			sb.append(OAuthConst.CODE_CHALLENGE_METHOD_S256);
		}
		return sb.toString();
	}

	/**
	 * 認可コードをアクセストークンに交換し、ユーザ識別情報を取得する.
	 * @param code 認可コード
	 * @param codeVerifier PKCEのcode_verifier
	 * @param serviceName サービス名
	 * @param requestInfo リクエスト情報 (ログ用)
	 * @return ユーザ識別情報
	 */
	@Override
	public OAuthInfo getOAuthInfo(String code, String codeVerifier, String serviceName,
			RequestInfo requestInfo)
	throws IOException, TaggingException {
		if (StringUtils.isBlank(code)) {
			throw OAuthUtil.newAuthenticationException(getProviderName(), "OAuth code is not specified.");
		}

		// アクセストークンを取得
		// レスポンスにはアクセストークン等が含まれるため、ログや例外メッセージに内容を出力しない。
		byte[] accessTokenData = getAccessTokenData(code, codeVerifier, serviceName);
		Map<String, String> accessTokenHeaders = new HashMap<>();
		accessTokenHeaders.put(ReflexServletConst.HEADER_CONTENT_TYPE, OAuthConst.CONTENT_TYPE_FORM);
		OAuthResponseInfo accessTokenRespInfo = OAuthUtil.request(ACCESSTOKEN_URL,
				ACCESSTOKEN_METHOD, accessTokenHeaders, accessTokenData);
		if (logger.isDebugEnabled()) {
			logger.debug(LogUtil.getRequestInfoStr(requestInfo) +
					"[getOAuthInfo] accessToken response status: " + accessTokenRespInfo.status);
		}
		if (accessTokenRespInfo.status != HttpStatus.SC_OK) {
			throw OAuthUtil.newAuthenticationException(getProviderName(),
					"Get access token failed. status=" + accessTokenRespInfo.status +
					getErrorInfo(accessTokenRespInfo));
		}
		Map<String, String> accessTokenDataMap = OAuthUtil.convertFromJson(getProviderName(),
				accessTokenRespInfo.data);
		String accessToken = OAuthUtil.getValue(accessTokenDataMap.get(OAuthConst.PARAM_ACCESS_TOKEN));
		if (StringUtils.isBlank(accessToken)) {
			throw OAuthUtil.newAuthenticationException(getProviderName(), "You could not get OAuth access token.");
		}

		// ユーザ情報を取得
		Map<String, String> userHeaders = OAuthUtil.getAuthorizationHeaders(accessToken,
				OAuthConst.HEADER_AUTHORIZATION_BEARER);
		OAuthResponseInfo userRespInfo = OAuthUtil.request(USER_URL, USER_METHOD, userHeaders);
		if (logger.isDebugEnabled()) {
			logger.debug(LogUtil.getRequestInfoStr(requestInfo) +
					"[getOAuthInfo] user response status: " + userRespInfo.status);
		}
		if (userRespInfo.status != HttpStatus.SC_OK) {
			throw OAuthUtil.newAuthenticationException(getProviderName(),
					"Get user information failed. status=" + userRespInfo.status +
					getErrorInfo(userRespInfo));
		}
		Map<String, String> userMap = OAuthUtil.convertFromJson(getProviderName(),
				userRespInfo.data);
		String guid = OAuthUtil.getValue(userMap.get(GUID));
		if (StringUtils.isBlank(guid)) {
			throw OAuthUtil.newAuthenticationException(getProviderName(), "You could not get OAuth guid.");
		}
		String nickname = OAuthUtil.getValue(userMap.get(NICKNAME));
		return new OAuthInfo(guid, null, nickname);
	}

	/**
	 * アクセストークン取得リクエストデータを取得
	 * @param code 認可コード
	 * @param codeVerifier PKCEのcode_verifier
	 * @param serviceName サービス名
	 * @return アクセストークン取得リクエストデータ (application/x-www-form-urlencoded)
	 */
	private byte[] getAccessTokenData(String code, String codeVerifier, String serviceName) {
		String clientId = OAuthUtil.getClientId(getProviderName(), serviceName);
		String clientSecret = OAuthUtil.getClientSecret(getProviderName(), serviceName);
		String redirectUri = OAuthUtil.getRedirectUri(getProviderName(), serviceName);

		StringBuilder sb = new StringBuilder();
		sb.append(OAuthConst.PARAM_GRANT_TYPE);
		sb.append("=");
		sb.append(OAuthConst.AUTHORIZATION_CODE);
		sb.append("&");
		sb.append(OAuthConst.PARAM_CODE);
		sb.append("=");
		sb.append(OAuthUtil.urlEncode(code));
		sb.append("&");
		sb.append(OAuthConst.PARAM_REDIRECT_URI);
		sb.append("=");
		sb.append(OAuthUtil.urlEncode(redirectUri));
		sb.append("&");
		sb.append(OAuthConst.PARAM_CLIENT_ID);
		sb.append("=");
		sb.append(OAuthUtil.urlEncode(clientId));
		sb.append("&");
		sb.append(OAuthConst.PARAM_CLIENT_SECRET);
		sb.append("=");
		sb.append(OAuthUtil.urlEncode(clientSecret));
		if (!StringUtils.isBlank(codeVerifier)) {
			sb.append("&");
			sb.append(OAuthConst.PARAM_CODE_VERIFIER);
			sb.append("=");
			sb.append(OAuthUtil.urlEncode(codeVerifier));
		}
		return sb.toString().getBytes(StandardCharsets.UTF_8);
	}

	/**
	 * エラーレスポンスからエラー情報(error、error_description)のみ取得する.
	 * @param respInfo レスポンス情報
	 * @return エラー情報の文字列。取得できない場合は空文字。
	 */
	private String getErrorInfo(OAuthResponseInfo respInfo) {
		try {
			Map<String, String> errorMap = OAuthUtil.convertFromJson(getProviderName(), respInfo.data);
			StringBuilder sb = new StringBuilder();
			String error = OAuthUtil.getValue(errorMap.get(OAuthConst.PARAM_ERROR));
			if (!StringUtils.isBlank(error)) {
				sb.append(" error=");
				sb.append(error);
			}
			String errorDescription = OAuthUtil.getValue(errorMap.get(ERROR_DESCRIPTION));
			if (!StringUtils.isBlank(errorDescription)) {
				sb.append(" error_description=");
				sb.append(errorDescription);
			}
			return sb.toString();
		} catch (IOException | RuntimeException e) {
			// JSONでない場合
			return "";
		}
	}

}
