package jp.reflexworks.taggingservice.bdbclient;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.Future;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jp.reflexworks.taggingservice.api.ConnectionInfo;
import jp.reflexworks.taggingservice.api.ReflexAuthentication;
import jp.reflexworks.taggingservice.api.ReflexContext;
import jp.reflexworks.taggingservice.api.RequestInfo;
import jp.reflexworks.taggingservice.env.TaggingEnvUtil;
import jp.reflexworks.taggingservice.exception.TaggingException;
import jp.reflexworks.taggingservice.index.FullTextIndexPutCallable;
import jp.reflexworks.taggingservice.index.InnerIndexPutCallable;
import jp.reflexworks.taggingservice.model.UpdatedInfo;
import jp.reflexworks.taggingservice.plugin.CallingAfterCommit;
import jp.reflexworks.taggingservice.service.BDBClientInitMainThreadAfterCommitCallable;
import jp.reflexworks.taggingservice.taskqueue.ReflexCallable;
import jp.reflexworks.taggingservice.taskqueue.TaskQueueUtil;
import jp.reflexworks.taggingservice.util.LogUtil;

/**
 * データ登録後の非同期処理.
 */
public class AfterCommitCallable extends ReflexCallable<Boolean> {

	/** 更新情報リスト */
	private List<UpdatedInfo> updatedInfos;
	/** 実行元サービス名 */
	private String originalServiceName;
	/** インデックス・全文検索インデックス更新を呼び出し元でまとめて行う場合true */
	private boolean isDeferredIndex;
	/** 更新前Entryを削除しない場合true */
	private boolean isSkipDeletePrevEntry;

	/** ロガー. */
	private Logger logger = LoggerFactory.getLogger(this.getClass());

	/**
	 * コンストラクタ
	 * @param updatedInfos 更新情報リスト
	 * @param originalServiceName 実行元サービス名
	 */
	public AfterCommitCallable(List<UpdatedInfo> updatedInfos, String originalServiceName) {
		this(updatedInfos, originalServiceName, false);
	}

	/**
	 * コンストラクタ
	 * @param updatedInfos 更新情報リスト
	 * @param originalServiceName 実行元サービス名
	 * @param isDeferredIndex インデックス・全文検索インデックス更新を呼び出し元でまとめて行う場合true
	 */
	public AfterCommitCallable(List<UpdatedInfo> updatedInfos, String originalServiceName,
			boolean isDeferredIndex) {
		this.updatedInfos = updatedInfos;
		this.originalServiceName = originalServiceName;
		this.isDeferredIndex = isDeferredIndex;
	}

	/**
	 * 更新前Entryを削除しないようにする.
	 * 他の更新が削除した場合と区別できないときに使用する。
	 */
	void skipDeletePrevEntry() {
		this.isSkipDeletePrevEntry = true;
	}

	/**
	 * 非同期処理登録.
	 * @param auth 認証情報
	 * @param requestInfo リクエスト情報
	 * @param sharingConnectionInfo 共有部分のみのコネクション情報 (ReadEntryMapを利用)
	 * @return Future
	 */
	public Future<Boolean> addTask(ReflexAuthentication auth, RequestInfo requestInfo,
			ConnectionInfo sharingConnectionInfo)
	throws IOException, TaggingException {
		return (Future<Boolean>)TaskQueueUtil.addTask(this, 0, auth, requestInfo,
				sharingConnectionInfo);
	}

	/**
	 * コミット後の非同期処理.
	 * @return true/false
	 */
	@Override
	public Boolean call() throws IOException, TaggingException {
		ReflexContext reflexContext = (ReflexContext)getReflexContext();
		ReflexAuthentication auth = getAuth();
		RequestInfo requestInfo = getRequestInfo();
		ConnectionInfo connectionInfo = reflexContext.getConnectionInfo();

		if (logger.isTraceEnabled()) {
			logger.trace(LogUtil.getRequestInfoStr(requestInfo) +
					"[afterCommit call] start.");
		}

		// 1つの処理の登録に失敗しても、残りの処理は登録する。

		// 古いリビジョンのEntry削除
		if (!isSkipDeletePrevEntry) {
			AfterCommitManager.run("deletePrevEntry", updatedInfos, requestInfo, () ->
					new BDBClientDeletePrevEntryCallable(updatedInfos).addTask(
							auth, requestInfo, connectionInfo));
		}

		// フォルダ削除の場合、インデックス更新は呼び出し元(DeleteFolderIndexBuffer)でまとめて行う。
		if (!isDeferredIndex) {
			// インデックス登録更新スレッド実行
			AfterCommitManager.run("innerIndex", updatedInfos, requestInfo, () ->
					new InnerIndexPutCallable(updatedInfos).addTask(
							auth, requestInfo, connectionInfo));

			// 全文検索インデックス登録更新スレッド実行
			AfterCommitManager.run("fullTextIndex", updatedInfos, requestInfo, () ->
					new FullTextIndexPutCallable(updatedInfos).addTask(
							auth, requestInfo, connectionInfo));
		}

		// リクエスト・メインスレッドキャッシュの更新スレッド実行
		AfterCommitManager.run("initMainThread", updatedInfos, requestInfo, () ->
				new BDBClientInitMainThreadAfterCommitCallable(updatedInfos,
						originalServiceName).addTask(auth, requestInfo, connectionInfo));
		
		// エントリー更新後に呼び出されるプラグイン
		List<CallingAfterCommit> callingAfterCommitList = TaggingEnvUtil.getCallingAfterCommitList();
		if (callingAfterCommitList != null) {
			for (CallingAfterCommit callingAfterCommit : callingAfterCommitList) {
				AfterCommitManager.run(callingAfterCommit.getClass().getSimpleName(),
						updatedInfos, requestInfo, () ->
						new AfterCommitPluginCallable(updatedInfos, callingAfterCommit).addTask(
								auth, requestInfo, connectionInfo));
			}
		}
		return true;
	}

}
