package jp.reflexworks.taggingservice.bdbclient;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Future;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jp.reflexworks.atom.entry.FeedBase;
import jp.reflexworks.atom.entry.Link;
import jp.reflexworks.taggingservice.api.ConnectionInfo;
import jp.reflexworks.taggingservice.api.ReflexAuthentication;
import jp.reflexworks.taggingservice.api.RequestInfo;
import jp.reflexworks.taggingservice.env.TaggingEnvUtil;
import jp.reflexworks.taggingservice.exception.TaggingException;
import jp.reflexworks.taggingservice.requester.BDBClientServerConst.BDBResponseType;
import jp.reflexworks.taggingservice.requester.BDBRequestOption;
import jp.reflexworks.taggingservice.requester.BDBRequestOption.ResendType;
import jp.reflexworks.taggingservice.requester.BDBRequester;
import jp.reflexworks.taggingservice.taskqueue.ReflexCallable;
import jp.reflexworks.taggingservice.taskqueue.TaskQueueUtil;
import jp.reflexworks.taggingservice.util.Constants;
import jp.reflexworks.taggingservice.util.LogUtil;
import jp.reflexworks.taggingservice.util.TaggingEntryUtil;

/**
 * Entryサーバへ更新前Entryの削除処理.
 * <p>
 * 削除を2回実行すると、同じキーで登録し直されたEntryを削除することがある。
 * (Entryを削除して登録し直すと、リビジョンが1に戻るため)
 * このため、サーバに届いたかもしれない失敗の後は再送しない。
 * 削除できなかったEntryは使用されないため、残っていても問題ない。
 * </p>
 */
public class BDBClientDeleteOnceCallable extends ReflexCallable<Boolean> {

	/** EntryサーバURL */
	private String entryServerUrl;
	/** 削除するEntryのIDリスト */
	private List<String> ids;

	/** ロガー. */
	private Logger logger = LoggerFactory.getLogger(this.getClass());

	/**
	 * コンストラクタ
	 * @param entryServerUrl EntryサーバURL
	 * @param ids 削除するEntryのIDリスト
	 */
	public BDBClientDeleteOnceCallable(String entryServerUrl, List<String> ids) {
		this.entryServerUrl = entryServerUrl;
		this.ids = ids;
	}

	/**
	 * 非同期処理登録.
	 * @param auth 認証情報
	 * @param requestInfo リクエスト情報
	 * @param connectionInfo コネクション情報 (ReadEntryMapを利用)
	 * @return Future
	 */
	public Future<Boolean> addTask(ReflexAuthentication auth, RequestInfo requestInfo,
			ConnectionInfo connectionInfo)
	throws IOException, TaggingException {
		return (Future<Boolean>)TaskQueueUtil.addTask(this, 0, auth, requestInfo,
				connectionInfo);
	}

	/**
	 * EntryサーバへEntry削除処理.
	 * @return 削除できた場合true
	 */
	@Override
	public Boolean call() throws IOException, TaggingException {
		RequestInfo requestInfo = getRequestInfo();
		if (logger.isTraceEnabled()) {
			logger.trace(LogUtil.getRequestInfoStr(requestInfo) +
					"[DeleteOnce call] start.");
		}

		FeedBase reqFeed = TaggingEntryUtil.createAtomFeed();
		reqFeed.link = new ArrayList<>();
		for (String id : ids) {
			Link link = new Link();
			link._$rel = Link.REL_SELF;
			link._$title = id;
			reqFeed.link.add(link);
		}

		try {
			BDBRequester<FeedBase> requester = new BDBRequester<>(BDBResponseType.FEED);
			requester.request(entryServerUrl, BDBClientUtil.getDeleteOnceEntryUri(),
					Constants.PUT, reqFeed, TaggingEnvUtil.getAtomResourceMapper(),
					getServiceName(), requestInfo, getConnectionInfo(),
					new BDBRequestOption(ResendType.ONCE));
			return true;

		} catch (IOException | TaggingException | RuntimeException e) {
			logger.warn(LogUtil.getRequestInfoStr(requestInfo) +
					"[DeleteOnce call] Unused entries may remain. ids=" + ids, e);
			return false;
		}
	}

}
