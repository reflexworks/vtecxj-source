package jp.reflexworks.taggingservice.blogic;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jp.reflexworks.atom.entry.EntryBase;
import jp.reflexworks.atom.entry.FeedBase;
import jp.reflexworks.taggingservice.api.ConnectionInfo;
import jp.reflexworks.taggingservice.api.ReflexAuthentication;
import jp.reflexworks.taggingservice.api.RequestInfo;
import jp.reflexworks.taggingservice.env.TaggingEnvUtil;
import jp.reflexworks.taggingservice.exception.InvalidServiceSettingException;
import jp.reflexworks.taggingservice.exception.TaggingException;
import jp.reflexworks.taggingservice.plugin.BigQueryManager;
import jp.reflexworks.taggingservice.sys.SystemContext;
import jp.reflexworks.taggingservice.taskqueue.ReflexCallable;
import jp.reflexworks.taggingservice.util.LogUtil;
import jp.reflexworks.taggingservice.util.TaggingEntryUtil;

/**
 * BDB-BigQuery登録処理のうちの、BigQuery非同期登録処理.
 */
public class BigQueryBdbqCallable extends ReflexCallable<Boolean> {

	/** BigQuery登録データ */
	private FeedBase feed;
	/** BigQuery削除キーリスト */
	private String[] uris;
	/** BDBの削除日時。キー:削除したEntryのキー、値:削除日時 */
	private Map<String, String> deletedTimes;
	/** エンティティの第一階層と異なる名前をテーブル名にする場合に指定 */
	private Map<String, String> tableNames;
	/** BDBに確定した配送待ち記録のキーリスト */
	private List<String> outboxUris;

	/** ロガー. */
	private Logger logger = LoggerFactory.getLogger(this.getClass());

	/**
	 * コンストラクタ
	 * @param feed BigQuery登録データ。登録がない場合null。
	 * @param uris BigQuery削除キーリスト。削除がない場合null。
	 * @param tableNames エンティティの第一階層と異なる名前をテーブル名にする場合に指定
	 * @param outbox BDBに確定した配送待ち記録
	 */
	public BigQueryBdbqCallable(FeedBase feed, String[] uris, Map<String, String> tableNames,
			BdbqOutbox outbox) {
		this.feed = feed;
		this.uris = uris;
		this.tableNames = tableNames;
		this.outboxUris = outbox.getCommittedUris();
		this.deletedTimes = outbox.getDeletedTimes();
	}

	/**
	 * BDB-BigQuery登録処理のうちの、BigQuery非同期登録処理.
	 * 登録・削除がともに成功した場合、配送待ち記録を削除する。
	 * 失敗した場合は記録を残し、定期チェックで再送する。
	 */
	@Override
	public Boolean call() throws IOException, TaggingException {
		RequestInfo requestInfo = getRequestInfo();
		if (logger.isDebugEnabled()) {
			logger.debug(LogUtil.getRequestInfoStr(requestInfo) + "[bdbq call] start.");
		}

		try {
			sendBigQuery();
		} catch (IOException | TaggingException | RuntimeException | Error e) {
			logger.warn(LogUtil.getRequestInfoStr(requestInfo) +
					"[bdbq call] BigQuery error. It will be retried by the periodic check. outbox=" +
					outboxUris + " " + e.getClass().getName() + ": " + e.getMessage(), e);
			postOutboxIfAbsent();
			// エラースロー → 非同期処理の上記クラスでログエントリーにエラー情報を書き込む。
			throw e;
		}
		deleteOutbox();

		if (logger.isDebugEnabled()) {
			logger.debug(LogUtil.getRequestInfoStr(requestInfo) + "[bdbq call] end.");
		}
		return true;
	}

	/**
	 * BigQueryへの登録と削除データ登録.
	 * 登録に失敗しても削除データ登録は行い、最後に登録のエラーをスローする。
	 */
	private void sendBigQuery() throws IOException, TaggingException {
		ReflexAuthentication auth = getAuth();
		RequestInfo requestInfo = getRequestInfo();
		ConnectionInfo connectionInfo = getConnectionInfo();
		BigQueryManager manager = TaggingEnvUtil.getBigQueryManager();
		if (manager == null) {
			throw new InvalidServiceSettingException("BigQuery manager is nothing.");
		}
		try {
			if (feed != null) {
				manager.postBdbq(feed, tableNames, auth, requestInfo, connectionInfo);
			}
		} catch (IOException | TaggingException | RuntimeException | Error e) {
			try {
				deleteBq(manager, auth, requestInfo, connectionInfo);
			} catch (IOException | TaggingException | RuntimeException | Error de) {
				e.addSuppressed(de);
			}
			throw e;
		}
		deleteBq(manager, auth, requestInfo, connectionInfo);
	}

	/**
	 * BigQueryへの削除データ登録.
	 * @param manager BigQuery管理クラス
	 * @param auth 認証情報
	 * @param requestInfo リクエスト情報
	 * @param connectionInfo コネクション情報
	 */
	private void deleteBq(BigQueryManager manager, ReflexAuthentication auth,
			RequestInfo requestInfo, ConnectionInfo connectionInfo)
	throws IOException, TaggingException {
		if (uris != null) {
			manager.deleteBdbq(uris, deletedTimes, tableNames,
					auth, requestInfo, connectionInfo);
		}
	}

	/**
	 * 配送待ち記録を削除.
	 * 失敗しても定期チェックが再送して削除するため、エラーをスローしない。
	 */
	private void deleteOutbox() {
		try {
			BdbqOutbox.deleteEntries(outboxUris, createSystemContext());
		} catch (IOException | TaggingException | RuntimeException e) {
			logger.warn(LogUtil.getRequestInfoStr(getRequestInfo()) +
					"[bdbq call] Failed to delete outbox. outbox=" + outboxUris + " " +
					e.getClass().getName() + ": " + e.getMessage(), e);
		}
	}

	/**
	 * BDB更新時に配送待ち記録を登録できていない場合、ここで登録する.
	 * 利用者の権限に関わらず登録できるよう、システム権限で行う。
	 * 元のエラーを上書きしないよう、エラーをスローしない。
	 */
	private void postOutboxIfAbsent() {
		if (!outboxUris.isEmpty()) {
			return;
		}
		try {
			List<String> insertUris = new ArrayList<>();
			if (feed != null && feed.entry != null) {
				for (EntryBase entry : feed.entry) {
					insertUris.add(entry.getMyUri());
				}
			}
			List<String> deleteUris = uris != null ? List.of(uris) : null;
			EntryBase outboxEntry = BdbqOutbox.editEntry(
					TaggingEntryUtil.createEntry(getServiceName()), insertUris, deleteUris,
					tableNames);
			createSystemContext().post(outboxEntry);
		} catch (IOException | TaggingException | RuntimeException | Error e) {
			logger.error(LogUtil.getRequestInfoStr(getRequestInfo()) +
					"[bdbq call] Failed to post outbox. " +
					e.getClass().getName() + ": " + e.getMessage(), e);
		}
	}

	/**
	 * システム権限のコンテキストを生成.
	 * @return SystemContext
	 */
	private SystemContext createSystemContext() {
		return new SystemContext(getAuth(), getRequestInfo(), getConnectionInfo());
	}

}
