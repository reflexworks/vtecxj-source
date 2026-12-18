package jp.reflexworks.taggingservice.plugin.def;

import jp.reflexworks.taggingservice.service.SystemServiceSettingConst;

/**
 * サービス管理の定数クラス
 */
public interface ServiceManagerDefaultConst {

	/** サービスの予約語設定 "_service.reserved.{連番}={予約語} */
	public static final String PROP_SERVICE_RESERVED_PREFIX = SystemServiceSettingConst.SERVICE_RESERVED_PREFIX;
	/** 設定 : アクセスカウンタの有効時間(時) */
	public static final String PROP_ACCESSCOUNT_EXPIRE_HOUR = "_accesscount.expire.hour";
	/** 設定 : 削除済みサービス(サービスステータス=deleted)のサービスエントリー削除待ち日数(日) */
	public static final String PROP_SERVICE_PENDING_DELETION_DAY = "_service.pending.deletion.day";
	/** サービス設定処理のアクセスログ（処理経過ログ）を出力するかどうか */
	public static final String SERVICESETTING_ENABLE_ACCESSLOG = "_servicesetting.enable.accesslog";
	/** 設定 : 未登録・停止・削除済みサービスのネガティブキャッシュ有効時間(秒)。0は無効 */
	public static final String PROP_SERVICE_DISABLED_CACHE_EXPIRE_SEC = "_service.disabled.cache.expire.sec";
	/** 設定 : 未登録・停止・削除済みサービスのネガティブキャッシュ最大件数 */
	public static final String PROP_SERVICE_DISABLED_CACHE_MAXSIZE = "_service.disabled.cache.maxsize";
	/** 設定デフォルト値 : アクセスカウンタの有効時間(時) */
	public static final int ACCESSCOUNT_EXPIRE_HOUR_DEFAULT = 72;
	/** 設定デフォルト値 : 削除済みサービス(サービスステータス=deleted)のサービスエントリー削除待ち日数(日) */
	public static final int SERVICE_PENDING_DELETION_DAY_DEFAULT = 90;
	/** 設定デフォルト値 : 未登録・停止・削除済みサービスのネガティブキャッシュ有効時間(秒) */
	public static final int SERVICE_DISABLED_CACHE_EXPIRE_SEC_DEFAULT = 10;
	/** 設定デフォルト値 : 未登録・停止・削除済みサービスのネガティブキャッシュ最大件数 */
	public static final int SERVICE_DISABLED_CACHE_MAXSIZE_DEFAULT = 10000;

	/** サービスを表す記号 */
	public static final String MARK_SERVICE = "@";
	
	/**
	 * サービス初期フォルダ
	 * {"登録順", "キー”} の配列で指定
	 */
	public static final String[][] CREATESERVICE_POSTFOLDER = {
		{"1", "/_group"},
		{"2", "/_group/$admin"},
		{"3", "/_group/$content"},
		{"4", "/_group/$useradmin"},
		{"5", "/_settings"},
		{"6", "/_settings/template"},
		{"7", "/_log"},
		{"8", "/_html"},
		{"9", "/_login_history"},
		{"10", "/_user"},
		{"11", "/_mq"},
		{"12", "/_bdbq"},
		{"51", "/_oauth"},
		{"52", "/_oauth/facebook"},
		{"53", "/_oauth/github"},
		{"54", "/_oauth/google"},
		{"55", "/_oauth/twitter"},
		{"56", "/_oauth/yahoo"},
		{"57", "/_oauth/line"},
		{"61", "/_passkey"}
	};
	
	/**
	 * サービス初期フォルダのACL
	 * {"フォルダ登録順", "ACL登録順", "ACL”} の配列で指定
	 */
	public static final String[][] CREATESERVICE_POSTFOLDER_ACL = {
		// /_group
		{"1", "1", "/_group/$admin,CRUD"},
		{"1", "2", "/_group/$useradmin,CRUD/"},
		// /_group/$admin
		{"2", "1", "/_group/$admin,CRUD"},
		// /_group/$content
		{"3", "1", "/_group/$admin,CRUD"},
		{"3", "2", "/_group/$useradmin,CRUD/"},
		// /_group/$useradmin
		{"4", "1", "/_group/$admin,CRUD"},
		{"4", "2", "/_group/$useradmin,CRUD/"},
		// /_html
		{"8", "1", "/_group/$admin,CRUD"},
		{"8", "2", "/_group/$content,CRUD/"},
		{"8", "3", "+,R/"},
		// /_user
		{"10", "1", "/_group/$admin,CRUD"},
		{"10", "2", "/_group/$useradmin,CRUD/"},
		// /_mq
		{"11", "1", "/_group/$admin,CRUD"},
		{"11", "2", "+,CE/"}
	};

}
