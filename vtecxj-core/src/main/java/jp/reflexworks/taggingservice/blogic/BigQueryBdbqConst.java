package jp.reflexworks.taggingservice.blogic;

/**
 * BDB+BigQuery定数クラス.
 */
public interface BigQueryBdbqConst {
	
	/** URI : BigQuery配送待ち記録の格納フォルダ */
	public static final String URI_BDBQ = "/_bdbq";
	
	/** 登録/削除区分 : 登録 */
	public static final String TYPE_INSERT = "i";
	/** 登録/削除区分 : 削除 */
	public static final String TYPE_DELETE = "d";

	/** 
	 * 定期チェックで再送対象とするまでの猶予時間(分).
	 * 送信中の記録を再送しないよう、登録からこの時間が経過していない記録は対象外とする。
	 */
	public static final int RETRY_GRACE_MIN = 5;

}
