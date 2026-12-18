package jp.reflexworks.taggingservice.passkey;

import java.util.Arrays;
import java.util.List;

/**
 * Passkey サービスごとの設定項目一覧.
 * ここに定義されている項目は、/_settings/properties に設定できます。
 * サービスの情報のみ使用し、システムの情報を無視する設定は「IGNORE_SYSTEM_INFO」に定義しています。
 */
public interface PasskeySettingConst {

	/** 設定 : Passkeyを使用しない場合true (デフォルトfalse) */
	public static final String PASSKEY_DISABLED = "_passkey.disabled";
	/** 設定 : RP ID (デフォルトはサービスのホスト名) */
	public static final String PASSKEY_RP_ID = "_passkey.rp_id";
	/** 設定 : RP名 (デフォルトはサービス名) */
	public static final String PASSKEY_RP_NAME = "_passkey.rp_name";
	/** 設定 : 許可するorigin (_passkey.origin.{連番}) */
	public static final String PASSKEY_ORIGIN_PREFIX = "_passkey.origin.";
	/** 設定 : challengeの有効時間(秒) */
	public static final String PASSKEY_CHALLENGE_EXPIRE_SEC = "_passkey.challenge.expire.sec";
	/** 設定 : 1ユーザが登録できるPasskeyの最大数 */
	public static final String PASSKEY_MAX = "_passkey.max";
	/** 設定 : 同一IPアドレスからのログインオプション取得の上限回数(1分あたり) */
	public static final String PASSKEY_LOGINOPTIONS_LIMIT = "_passkey.loginoptions.limit";
	/** 設定 : メールアドレス変更後、Passkeyを登録できるようになるまでの時間(時間)。0の場合は制限しない。 */
	public static final String PASSKEY_EMAIL_CHANGE_WAIT_HOUR = "_passkey.email.change.wait.hour";

	/**
	 * サービスの情報のみ使用し、システムの情報を無視する設定.
	 * RP ID、RP名はサービスごとに異なるため、システム管理サービスの設定を引き継がない。
	 * (この一覧は完全一致の項目のみ有効。前方一致のoriginは対象外)
	 */
	public static final List<String> IGNORE_SYSTEM_INFO =
			Arrays.asList(new String[]{
					PASSKEY_RP_ID,
					PASSKEY_RP_NAME,
			});

}
