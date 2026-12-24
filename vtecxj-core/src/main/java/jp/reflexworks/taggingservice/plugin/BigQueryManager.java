package jp.reflexworks.taggingservice.plugin;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Future;

import jp.reflexworks.atom.entry.FeedBase;
import jp.reflexworks.taggingservice.api.ConnectionInfo;
import jp.reflexworks.taggingservice.api.ReflexAuthentication;
import jp.reflexworks.taggingservice.api.RequestInfo;
import jp.reflexworks.taggingservice.exception.TaggingException;

/**
 * BigQueryにEntryを登録・検索する管理インターフェース
 */
public interface BigQueryManager extends ReflexPlugin {

	/**
	 * BigQueryにEntryを登録する.
	 * @param feed Feed
	 * @param tableNames エンティティの第一階層と異なる名前をテーブル名にする場合に指定.
	 *                   キー:エンティティの第一階層名、値:BigQuery登録テーブル名
	 * @param async 非同期の場合true、同期の場合false
	 * @param addPrefixToFieldname フィールド名に接頭辞(第一階層)を付加する
	 * @param auth 認証情報
	 * @param requestInfo リクエスト情報
	 * @param connectionInfo コネクション情報
	 * @return Future 同期の場合はnull
	 */
	public Future postBq(FeedBase feed, Map<String, String> tableNames, boolean async,
			boolean addPrefixToFieldname, ReflexAuthentication auth,
			RequestInfo requestInfo, ConnectionInfo connectionInfo)
	throws IOException, TaggingException;

	/**
	 * BigQueryへデータ登録.
	 * Feedでなく、テーブル名と値のMapを指定するメソッド
	 * @param tableName テーブル名
	 * @param list 行 (キー:項目名、値:値) のリスト
	 * @param async 非同期の場合true、同期の場合false
	 * @param auth 認証情報
	 * @param requestInfo リクエスト情報
	 * @param connectionInfo コネクション情報
	 * @return Future 同期の場合はnull
	 */
	public Future postBq(String tableName, List<Map<String, Object>> list,
			boolean async, ReflexAuthentication auth,
			RequestInfo requestInfo, ConnectionInfo connectionInfo)
	throws IOException, TaggingException;

	/**
	 * BigQueryに削除データを登録する.
	 * @param uris 削除キーリスト
	 * @param tableNames エンティティの第一階層と異なる名前をテーブル名にする場合に指定.
	 *                   キー:エンティティの第一階層名、値:BigQuery登録テーブル名
	 * @param async 非同期の場合true、同期の場合false
	 * @param auth 認証情報
	 * @param requestInfo リクエスト情報
	 * @param connectionInfo コネクション情報
	 * @return Future 同期の場合はnull
	 */
	public Future deleteBq(String[] uris, Map<String, String> tableNames, boolean async,
			ReflexAuthentication auth,
			RequestInfo requestInfo, ConnectionInfo connectionInfo)
	throws IOException, TaggingException;

	/**
	 * BDBに確定したEntryをBigQueryに登録する. (BDBQ用、同期処理)
	 * updatedにはBDBの更新日時(Entryのupdated)を設定する。
	 * @param feed Feed
	 * @param tableNames エンティティの第一階層と異なる名前をテーブル名にする場合に指定.
	 *                   キー:エンティティの第一階層名、値:BigQuery登録テーブル名
	 * @param auth 認証情報
	 * @param requestInfo リクエスト情報
	 * @param connectionInfo コネクション情報
	 */
	public default void postBdbq(FeedBase feed, Map<String, String> tableNames,
			ReflexAuthentication auth, RequestInfo requestInfo, ConnectionInfo connectionInfo)
	throws IOException, TaggingException {
		postBq(feed, tableNames, false, false, auth, requestInfo, connectionInfo);
	}

	/**
	 * BDBから削除したEntryの削除データをBigQueryに登録する. (BDBQ用、同期処理)
	 * updatedにはBDBの削除日時を設定する。
	 * @param uris 削除キーリスト
	 * @param deletedTimes BDBの削除日時。キー:削除したEntryのキー、値:削除日時。
	 *                     値がない場合は現在日時とする。
	 * @param tableNames エンティティの第一階層と異なる名前をテーブル名にする場合に指定.
	 *                   キー:エンティティの第一階層名、値:BigQuery登録テーブル名
	 * @param auth 認証情報
	 * @param requestInfo リクエスト情報
	 * @param connectionInfo コネクション情報
	 */
	public default void deleteBdbq(String[] uris, Map<String, String> deletedTimes,
			Map<String, String> tableNames, ReflexAuthentication auth,
			RequestInfo requestInfo, ConnectionInfo connectionInfo)
	throws IOException, TaggingException {
		deleteBq(uris, tableNames, false, auth, requestInfo, connectionInfo);
	}

	/**
	 * BigQueryに対し指定された検索SQLを実行し結果を取得する.
	 * @param sql SQL
	 * @param auth 認証情報
	 * @param requestInfo リクエスト情報
	 * @param connectionInfo コネクション情報
	 * @return 検索結果
	 */
	public List<Map<String, Object>> queryBq(String sql, ReflexAuthentication auth,
			RequestInfo requestInfo, ConnectionInfo connectionInfo)
	throws IOException, TaggingException;

	/**
	 * BigQueryへデータ登録する際の入力チェック.
	 * エラーの場合例外がスローされる。
	 * @param feed Feed。deleteの場合null。
	 * @param auth 認証情報
	 * @param requestInfo リクエスト情報
	 * @param connectionInfo コネクション情報
	 */
	public void checkBq(FeedBase feed, ReflexAuthentication auth,
			RequestInfo requestInfo, ConnectionInfo connectionInfo)
	throws IOException, TaggingException;

}
