package jp.reflexworks.taggingservice.passkey;

import jp.reflexworks.taggingservice.plugin.PasskeyManager;
import jp.reflexworks.taggingservice.util.Constants;

/**
 * Passkey 定数.
 */
public interface PasskeyConst {

	/** 認証種別 : Passkey */
	public static final String AUTH_TYPE = PasskeyManager.AUTH_TYPE_PASSKEY;

	/** action : ログインオプション取得 (POST /k/login_options) */
	public static final String ACTION_LOGIN_OPTIONS = "login_options";
	/** action : ログイン (POST /k/login) */
	public static final String ACTION_LOGIN = "login";

	/** URI : credentialIdの逆引きエントリーの親フォルダ */
	public static final String URI_PASSKEY = PasskeyManager.URI_PASSKEY;
	/** URI : ユーザトップエントリー配下のPasskeyフォルダ (/_user/{UID}/passkey) */
	public static final String URI_LAYER_PASSKEY = PasskeyManager.URI_LAYER_PASSKEY;
	/** URI : メール設定エントリー */
	public static final String URI_SETTINGS_PASSKEYVERIFY = Constants.URI_SETTINGS + "/passkeyverify";
	/** URI : メールアドレス変更日時エントリー (/_user/{UID}/email_changed) */
	public static final String URI_LAYER_EMAIL_CHANGED = "/email_changed";

	/** キャッシュキー : 登録用challenge (/_passkeychallenge/register/{UID}) */
	public static final String CACHE_URI_CHALLENGE_REGISTER = "/_passkeychallenge/register/";
	/** キャッシュキー : ログイン用challenge (/_passkeychallenge/login/{challenge}) */
	public static final String CACHE_URI_CHALLENGE_LOGIN = "/_passkeychallenge/login/";
	/** キャッシュキー : ログインオプション取得回数 (/_passkeyloginoptions/{IPアドレス}) */
	public static final String CACHE_URI_LOGINOPTIONS = "/_passkeyloginoptions/";
	/** ログイン用challengeのキャッシュの値 */
	public static final String CACHE_VALUE_LOGIN_CHALLENGE = "1";
	/** ログインオプション取得回数の集計時間(秒) */
	public static final int LOGINOPTIONS_COUNT_SEC = 60;

	/** URN : ユーザハンドル */
	public static final String URN_USERHANDLE = "urn:vte.cx:passkey_userhandle:";
	/** URN : 公開鍵 */
	public static final String URN_PUBLICKEY = "urn:vte.cx:passkey:";

	/** challenge、ユーザハンドルのバイト数 */
	public static final int RANDOM_BYTES = 32;
	/** credentialIdの最大文字数 (base64url) */
	public static final int CREDENTIAL_ID_MAX_LEN = 256;
	/** 表示名の最大文字数 */
	public static final int TITLE_MAX_LEN = 100;
	/** 表示名を指定しない場合の接頭辞 */
	public static final String TITLE_DEFAULT_PREFIX = "Passkey ";
	/** 表示名を指定しない場合の日付書式 */
	public static final String TITLE_DEFAULT_DATE_FORMAT = "yyyy-MM-dd";

	/** 設定デフォルト : challengeの有効時間(秒) */
	public static final int CHALLENGE_EXPIRE_SEC_DEFAULT = 300;
	/** 設定デフォルト : 1ユーザが登録できるPasskeyの最大数 */
	public static final int MAX_DEFAULT = 10;
	/** 設定デフォルト : 同一IPアドレスからのログインオプション取得の上限回数(1分あたり) */
	public static final int LOGINOPTIONS_LIMIT_DEFAULT = 30;
	/** 設定デフォルト : メールアドレス変更後、Passkeyを登録できるようになるまでの時間(時間) */
	public static final int EMAIL_CHANGE_WAIT_HOUR_DEFAULT = 24;

	/** summary JSON : signCount */
	public static final String JSON_SIGNCOUNT = "signCount";
	/** summary JSON : transports */
	public static final String JSON_TRANSPORTS = "transports";
	/** summary JSON : backupEligible */
	public static final String JSON_BACKUP_ELIGIBLE = "backupEligible";
	/** summary JSON : backupState */
	public static final String JSON_BACKUP_STATE = "backupState";
	/** 登録用challengeのキャッシュ JSON : challenge */
	public static final String JSON_CHALLENGE = "challenge";
	/** 登録用challengeのキャッシュ JSON : userHandle */
	public static final String JSON_USERHANDLE = "userHandle";

	/** メッセージ : Passkey無効 */
	public static final String MSG_DISABLED = "Passkey is disabled.";
	/** メッセージ : 認証エラー (エラー原因はレスポンスに含めない) */
	public static final String MSG_AUTH_FAILED = "Passkey authentication failed.";
	/** メッセージ : ログインオプション取得の回数超過 */
	public static final String MSG_TOO_MANY_REQUESTS = "Too many requests. Please try again later.";

}
