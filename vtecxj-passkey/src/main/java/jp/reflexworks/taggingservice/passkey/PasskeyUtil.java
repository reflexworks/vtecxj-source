package jp.reflexworks.taggingservice.passkey;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import com.webauthn4j.converter.exception.DataConversionException;
import com.webauthn4j.converter.util.ObjectConverter;
import com.webauthn4j.data.AuthenticatorTransport;
import com.webauthn4j.data.attestation.authenticator.COSEKey;

import tools.jackson.core.JacksonException;

import jp.reflexworks.atom.entry.Contributor;
import jp.reflexworks.atom.entry.EntryBase;
import jp.reflexworks.servlet.util.UrlUtil;
import jp.reflexworks.taggingservice.env.TaggingEnvUtil;
import jp.reflexworks.taggingservice.exception.IllegalParameterException;
import jp.reflexworks.taggingservice.exception.InvalidServiceSettingException;
import jp.reflexworks.taggingservice.plugin.ServiceManager;
import jp.reflexworks.taggingservice.plugin.def.UserManagerDefaultConst;
import jp.sourceforge.reflex.util.StringUtils;

/**
 * Passkey ユーティリティ.
 */
public final class PasskeyUtil {

	/** 乱数生成 */
	private static final SecureRandom SECURE_RANDOM = new SecureRandom();
	/** base64url エンコーダ (パディングなし) */
	private static final Base64.Encoder BASE64URL_ENCODER = Base64.getUrlEncoder().withoutPadding();
	/** base64url デコーダ */
	private static final Base64.Decoder BASE64URL_DECODER = Base64.getUrlDecoder();
	/** base64url 文字列パターン */
	private static final Pattern PATTERN_BASE64URL = Pattern.compile("^[A-Za-z0-9_\\-]+$");
	/** キャッシュキーに使用できない文字 */
	private static final Pattern PATTERN_INVALID_KEY_CHAR = Pattern.compile("[^A-Za-z0-9_\\-\\.]");
	/** webauthn4j のデータ変換 (スレッドセーフ) */
	private static final ObjectConverter OBJECT_CONVERTER = new ObjectConverter();

	/**
	 * コンストラクタ.
	 */
	private PasskeyUtil() {
	}

	/**
	 * webauthn4j のデータ変換オブジェクトを取得.
	 * @return ObjectConverter
	 */
	public static ObjectConverter getObjectConverter() {
		return OBJECT_CONVERTER;
	}

	// ---------- サービス設定 ----------

	/**
	 * Passkeyが無効なサービスかどうか.
	 * @param serviceName サービス名
	 * @return `_passkey.disabled`がtrueの場合true
	 */
	public static boolean isDisabled(String serviceName)
	throws InvalidServiceSettingException {
		return TaggingEnvUtil.getPropBoolean(serviceName,
				PasskeySettingConst.PASSKEY_DISABLED, false);
	}

	/**
	 * Passkeyが無効なサービスの場合エラー.
	 * @param serviceName サービス名
	 */
	public static void checkEnabled(String serviceName)
	throws InvalidServiceSettingException {
		if (isDisabled(serviceName)) {
			throw new IllegalParameterException(PasskeyConst.MSG_DISABLED);
		}
	}

	/**
	 * RP IDを取得.
	 * 設定がない場合はサービスのホスト名(ポートを除く)。
	 * @param serviceName サービス名
	 * @return RP ID
	 */
	public static String getRpId(String serviceName)
	throws InvalidServiceSettingException {
		String rpId = TaggingEnvUtil.getProp(serviceName,
				PasskeySettingConst.PASSKEY_RP_ID, null);
		if (!StringUtils.isBlank(rpId)) {
			return rpId;
		}
		String rpIdDefault = UrlUtil.getHostWithoutPort(getServiceServerContextpath(serviceName));
		if (StringUtils.isBlank(rpIdDefault)) {
			throw new InvalidServiceSettingException("Passkey RP ID is not set. " +
					PasskeySettingConst.PASSKEY_RP_ID);
		}
		return rpIdDefault;
	}

	/**
	 * RP名を取得.
	 * 設定がない場合はサービス名。
	 * @param serviceName サービス名
	 * @return RP名
	 */
	public static String getRpName(String serviceName) {
		String rpName = TaggingEnvUtil.getProp(serviceName,
				PasskeySettingConst.PASSKEY_RP_NAME, null);
		if (!StringUtils.isBlank(rpName)) {
			return rpName;
		}
		return serviceName;
	}

	/**
	 * 許可するoriginを取得.
	 * 設定がない場合は設定無しエラー。
	 * @param serviceName サービス名
	 * @return 許可するorigin
	 * @throws InvalidServiceSettingException _passkey.origin.{連番} が設定されていない場合
	 */
	public static Set<String> getOrigins(String serviceName)
	throws InvalidServiceSettingException {
		Set<String> origins = new LinkedHashSet<>();
		Set<String> settingOrigins = TaggingEnvUtil.getPropSet(serviceName,
				PasskeySettingConst.PASSKEY_ORIGIN_PREFIX);
		if (settingOrigins != null) {
			for (String origin : settingOrigins) {
				String tmp = editOrigin(origin);
				if (!StringUtils.isBlank(tmp)) {
					origins.add(tmp);
				}
			}
		}
		if (origins.isEmpty()) {
			throw new InvalidServiceSettingException("Passkey origin is not set. " +
					PasskeySettingConst.PASSKEY_ORIGIN_PREFIX);
		}
		return origins;
	}

	/**
	 * challengeの有効時間(秒)を取得.
	 * @param serviceName サービス名
	 * @return challengeの有効時間(秒)
	 */
	public static int getChallengeExpireSec(String serviceName)
	throws InvalidServiceSettingException {
		return TaggingEnvUtil.getPropInt(serviceName,
				PasskeySettingConst.PASSKEY_CHALLENGE_EXPIRE_SEC,
				PasskeyConst.CHALLENGE_EXPIRE_SEC_DEFAULT);
	}

	/**
	 * 1ユーザが登録できるPasskeyの最大数を取得.
	 * @param serviceName サービス名
	 * @return 1ユーザが登録できるPasskeyの最大数
	 */
	public static int getMax(String serviceName)
	throws InvalidServiceSettingException {
		return TaggingEnvUtil.getPropInt(serviceName, PasskeySettingConst.PASSKEY_MAX,
				PasskeyConst.MAX_DEFAULT);
	}

	/**
	 * 同一IPアドレスからのログインオプション取得の上限回数(1分あたり)を取得.
	 * @param serviceName サービス名
	 * @return 上限回数
	 */
	public static int getLoginOptionsLimit(String serviceName)
	throws InvalidServiceSettingException {
		return TaggingEnvUtil.getPropInt(serviceName,
				PasskeySettingConst.PASSKEY_LOGINOPTIONS_LIMIT,
				PasskeyConst.LOGINOPTIONS_LIMIT_DEFAULT);
	}

	/**
	 * メールアドレス変更後、Passkeyを登録できるようになるまでの時間(時間)を取得.
	 * @param serviceName サービス名
	 * @return 時間。0以下の場合は制限しない。
	 */
	public static int getEmailChangeWaitHour(String serviceName)
	throws InvalidServiceSettingException {
		return TaggingEnvUtil.getPropInt(serviceName,
				PasskeySettingConst.PASSKEY_EMAIL_CHANGE_WAIT_HOUR,
				PasskeyConst.EMAIL_CHANGE_WAIT_HOUR_DEFAULT);
	}

	/**
	 * サービスのURL(コンテキストパスまで)を取得.
	 * @param serviceName サービス名
	 * @return サービスのURL
	 */
	private static String getServiceServerContextpath(String serviceName) {
		ServiceManager serviceManager = TaggingEnvUtil.getServiceManager();
		return serviceManager.getServiceServerContextpath(serviceName);
	}

	/**
	 * 設定されたoriginを編集.
	 * 前後の空白と末尾の"/"を除く。
	 * @param origin 設定されたorigin
	 * @return 編集したorigin
	 */
	static String editOrigin(String origin) {
		if (origin == null) {
			return null;
		}
		String tmp = origin.trim();
		while (tmp.endsWith("/")) {
			tmp = tmp.substring(0, tmp.length() - 1);
		}
		return tmp;
	}

	// ---------- 乱数・エンコード ----------

	/**
	 * 乱数をbase64url(パディングなし)で生成.
	 * challenge、ユーザハンドルに使用する。
	 * @return 乱数のbase64url文字列
	 */
	public static String createRandomBase64Url() {
		byte[] bytes = new byte[PasskeyConst.RANDOM_BYTES];
		SECURE_RANDOM.nextBytes(bytes);
		return encodeBase64Url(bytes);
	}

	/**
	 * base64url(パディングなし)エンコード.
	 * @param bytes バイト配列
	 * @return base64url文字列。引数がnullの場合null。
	 */
	public static String encodeBase64Url(byte[] bytes) {
		if (bytes == null) {
			return null;
		}
		return BASE64URL_ENCODER.encodeToString(bytes);
	}

	/**
	 * base64urlデコード.
	 * @param str base64url文字列
	 * @return バイト配列
	 * @throws IllegalParameterException base64url形式でない場合
	 */
	public static byte[] decodeBase64Url(String str) {
		if (!isBase64Url(str)) {
			throw new IllegalParameterException("Invalid base64url string.");
		}
		try {
			return BASE64URL_DECODER.decode(str);
		} catch (IllegalArgumentException e) {
			throw new IllegalParameterException("Invalid base64url string.");
		}
	}

	/**
	 * base64url(パディングなし)形式の文字列かどうか.
	 * @param str 文字列
	 * @return base64url形式の場合true
	 */
	public static boolean isBase64Url(String str) {
		return !StringUtils.isBlank(str) && PATTERN_BASE64URL.matcher(str).matches();
	}

	/**
	 * キーに使用できるcredentialIdかどうか.
	 * @param credentialId credentialId
	 * @return キーに使用できる場合true
	 */
	public static boolean isValidCredentialId(String credentialId) {
		return isBase64Url(credentialId) &&
				credentialId.length() <= PasskeyConst.CREDENTIAL_ID_MAX_LEN;
	}

	/**
	 * credentialIdのチェック.
	 * @param credentialId credentialId
	 * @throws IllegalParameterException キーに使用できない場合
	 */
	public static void checkCredentialId(String credentialId) {
		if (!isValidCredentialId(credentialId)) {
			throw new IllegalParameterException("Invalid credentialId.");
		}
	}

	/**
	 * IPアドレスをキャッシュキーに使用できる文字列に変換.
	 * IPv6の":"等を"_"に置き換える。
	 * @param ip IPアドレス
	 * @return キャッシュキーに使用できる文字列
	 */
	public static String editIpForKey(String ip) {
		if (StringUtils.isBlank(ip)) {
			return "unknown";
		}
		return PATTERN_INVALID_KEY_CHAR.matcher(ip).replaceAll("_");
	}

	// ---------- URI ----------

	/**
	 * ユーザハンドルエントリー(Passkeyの親フォルダ)のURIを取得.
	 * @param userTopUri ユーザトップエントリーのURI (/_user/{UID})
	 * @return /_user/{UID}/passkey
	 */
	public static String getUserHandleUri(String userTopUri) {
		return userTopUri + PasskeyConst.URI_LAYER_PASSKEY;
	}

	/**
	 * PasskeyエントリーのURIを取得.
	 * @param userTopUri ユーザトップエントリーのURI (/_user/{UID})
	 * @param credentialId credentialId
	 * @return /_user/{UID}/passkey/{credentialId}
	 */
	public static String getPasskeyUri(String userTopUri, String credentialId) {
		return getUserHandleUri(userTopUri) + "/" + credentialId;
	}

	/**
	 * credentialIdの逆引きエントリー(エイリアス)のURIを取得.
	 * @param credentialId credentialId
	 * @return /_passkey/{credentialId}
	 */
	public static String getPasskeyAlias(String credentialId) {
		return PasskeyConst.URI_PASSKEY + "/" + credentialId;
	}

	/**
	 * Passkey登録の確認コードのキャッシュキーの上位部分を取得.
	 * @param uid UID
	 * @return /_passkeyverify/{UID}
	 */
	public static String getVerifyCacheTopUri(String uid) {
		return UserManagerDefaultConst.URI_PASSKEYVERIFY + "/" + uid;
	}

	/**
	 * Passkey登録の確認コードのキャッシュキーを取得.
	 * @param uid UID
	 * @return /_passkeyverify/{UID}/verify
	 */
	public static String getVerifyCodeCacheUri(String uid) {
		return getVerifyCacheTopUri(uid) + UserManagerDefaultConst.URI_VERIFY;
	}

	/**
	 * Passkey登録の確認コード不一致回数のキャッシュキーを取得.
	 * @param uid UID
	 * @return /_passkeyverify/{UID}/error_count
	 */
	public static String getVerifyErrorCountCacheUri(String uid) {
		return getVerifyCacheTopUri(uid) + UserManagerDefaultConst.URI_ERROR_COUNT;
	}

	/**
	 * 登録用challengeのキャッシュキーを取得.
	 * @param uid UID
	 * @return /_passkeychallenge/register/{UID}
	 */
	public static String getRegisterChallengeCacheUri(String uid) {
		return PasskeyConst.CACHE_URI_CHALLENGE_REGISTER + uid;
	}

	/**
	 * ログイン用challengeのキャッシュキーを取得.
	 * @param challenge challenge
	 * @return /_passkeychallenge/login/{challenge}
	 */
	public static String getLoginChallengeCacheUri(String challenge) {
		return PasskeyConst.CACHE_URI_CHALLENGE_LOGIN + challenge;
	}

	/**
	 * ログインオプション取得回数のキャッシュキーを取得.
	 * @param ip IPアドレス
	 * @return /_passkeyloginoptions/{IPアドレス}
	 */
	public static String getLoginOptionsCacheUri(String ip) {
		return PasskeyConst.CACHE_URI_LOGINOPTIONS + editIpForKey(ip);
	}

	// ---------- エントリーの項目 ----------

	/**
	 * ユーザハンドルエントリーからユーザハンドルを取得.
	 * @param userHandleEntry ユーザハンドルエントリー
	 * @return ユーザハンドル。存在しない場合null。
	 */
	public static String getUserHandle(EntryBase userHandleEntry) {
		return getContributorUriValue(userHandleEntry, PasskeyConst.URN_USERHANDLE);
	}

	/**
	 * Passkeyエントリーから公開鍵(COSE形式のbase64url)を取得.
	 * @param passkeyEntry Passkeyエントリー
	 * @return 公開鍵。存在しない場合null。
	 */
	public static String getPublicKey(EntryBase passkeyEntry) {
		return getContributorUriValue(passkeyEntry, PasskeyConst.URN_PUBLICKEY);
	}

	/**
	 * contributor.uri から指定されたURNの値を取得.
	 * @param entry エントリー
	 * @param urn URN
	 * @return URNに続く値。存在しない場合null。
	 */
	private static String getContributorUriValue(EntryBase entry, String urn) {
		if (entry == null || entry.contributor == null) {
			return null;
		}
		for (Contributor contributor : entry.contributor) {
			if (contributor != null && contributor.uri != null &&
					contributor.uri.startsWith(urn)) {
				return contributor.uri.substring(urn.length());
			}
		}
		return null;
	}

	/**
	 * contributor.uri にURNと値を設定.
	 * @param entry エントリー
	 * @param urn URN
	 * @param value 値
	 */
	public static void addContributorUri(EntryBase entry, String urn, String value) {
		if (entry.contributor == null) {
			entry.contributor = new ArrayList<>();
		}
		Contributor contributor = new Contributor();
		contributor.uri = urn + value;
		entry.contributor.add(contributor);
	}

	// ---------- COSE公開鍵 ----------

	/**
	 * COSE形式の公開鍵をbase64url文字列に変換.
	 * @param coseKey COSE形式の公開鍵
	 * @return base64url文字列
	 * @throws DataConversionException CBOR変換エラー
	 */
	public static String serializeCOSEKey(COSEKey coseKey) {
		byte[] bytes;
		try {
			bytes = OBJECT_CONVERTER.getCborMapper().writeValueAsBytes(coseKey);
		} catch (JacksonException e) {
			// 従来のCborConverterと同様にWebAuthnExceptionとしてスローする
			throw new DataConversionException(e);
		}
		return encodeBase64Url(bytes);
	}

	/**
	 * base64url文字列をCOSE形式の公開鍵に変換.
	 * @param str base64url文字列
	 * @return COSE形式の公開鍵
	 * @throws DataConversionException CBOR変換エラー
	 */
	public static COSEKey deserializeCOSEKey(String str) {
		byte[] bytes = decodeBase64Url(str);
		try {
			return OBJECT_CONVERTER.getCborMapper().readValue(bytes, COSEKey.class);
		} catch (JacksonException e) {
			// 従来のCborConverterと同様にWebAuthnExceptionとしてスローする
			throw new DataConversionException("Input data does not match expected form", e);
		}
	}

	// ---------- summary JSON ----------

	/**
	 * Passkeyエントリーのsummary(JSON)の内容.
	 */
	public static class PasskeySummary {
		/** 最後に検証したsignCount */
		public long signCount;
		/** 認証器の通信方式 */
		public List<String> transports = new ArrayList<>();
		/** 同期型Passkeyの場合true */
		public boolean backupEligible;
		/** バックアップ済みの場合true */
		public boolean backupState;

		/**
		 * 認証器の通信方式をwebauthn4jの形式で取得.
		 * @return 認証器の通信方式
		 */
		public Set<AuthenticatorTransport> getAuthenticatorTransports() {
			Set<AuthenticatorTransport> ret = new LinkedHashSet<>();
			for (String transport : transports) {
				ret.add(AuthenticatorTransport.create(transport));
			}
			return ret;
		}
	}

	/**
	 * Passkeyエントリーのsummary(JSON)を生成.
	 * @param summary summaryの内容
	 * @return JSON文字列
	 */
	public static String toSummaryJson(PasskeySummary summary) {
		JSONObject json = new JSONObject();
		json.put(PasskeyConst.JSON_SIGNCOUNT, summary.signCount);
		json.put(PasskeyConst.JSON_TRANSPORTS, new JSONArray(summary.transports));
		json.put(PasskeyConst.JSON_BACKUP_ELIGIBLE, summary.backupEligible);
		json.put(PasskeyConst.JSON_BACKUP_STATE, summary.backupState);
		return json.toString();
	}

	/**
	 * Passkeyエントリーのsummary(JSON)を解析.
	 * @param jsonStr JSON文字列
	 * @return summaryの内容。nullまたは不正な形式の場合は初期値。
	 */
	public static PasskeySummary parseSummaryJson(String jsonStr) {
		PasskeySummary summary = new PasskeySummary();
		if (StringUtils.isBlank(jsonStr)) {
			return summary;
		}
		try {
			JSONObject json = new JSONObject(jsonStr);
			summary.signCount = json.optLong(PasskeyConst.JSON_SIGNCOUNT, 0);
			JSONArray transports = json.optJSONArray(PasskeyConst.JSON_TRANSPORTS);
			if (transports != null) {
				for (int i = 0; i < transports.length(); i++) {
					String transport = transports.optString(i, null);
					if (!StringUtils.isBlank(transport)) {
						summary.transports.add(transport);
					}
				}
			}
			summary.backupEligible = json.optBoolean(PasskeyConst.JSON_BACKUP_ELIGIBLE, false);
			summary.backupState = json.optBoolean(PasskeyConst.JSON_BACKUP_STATE, false);
		} catch (JSONException e) {
			// 初期値を返す
		}
		return summary;
	}

	/**
	 * 登録用challengeのキャッシュの値(JSON)を生成.
	 * @param challenge challenge
	 * @param userHandle ユーザハンドル
	 * @return JSON文字列
	 */
	public static String toRegisterChallengeJson(String challenge, String userHandle) {
		JSONObject json = new JSONObject();
		json.put(PasskeyConst.JSON_CHALLENGE, challenge);
		json.put(PasskeyConst.JSON_USERHANDLE, userHandle);
		return json.toString();
	}

	/**
	 * 登録用challengeのキャッシュの値(JSON)を解析.
	 * @param jsonStr JSON文字列
	 * @return [0]challenge、[1]ユーザハンドル。不正な形式の場合null。
	 */
	public static String[] parseRegisterChallengeJson(String jsonStr) {
		if (StringUtils.isBlank(jsonStr)) {
			return null;
		}
		try {
			JSONObject json = new JSONObject(jsonStr);
			String challenge = json.optString(PasskeyConst.JSON_CHALLENGE, null);
			String userHandle = json.optString(PasskeyConst.JSON_USERHANDLE, null);
			if (StringUtils.isBlank(challenge) || StringUtils.isBlank(userHandle)) {
				return null;
			}
			return new String[]{challenge, userHandle};
		} catch (JSONException e) {
			return null;
		}
	}

}
