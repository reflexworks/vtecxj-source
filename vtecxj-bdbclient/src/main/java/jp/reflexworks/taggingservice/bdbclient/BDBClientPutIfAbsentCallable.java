package jp.reflexworks.taggingservice.bdbclient;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Future;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jp.reflexworks.atom.entry.EntryBase;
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

/**
 * EntryサーバへEntry登録処理.
 * 既に存在するEntryは上書きしない。
 */
public class BDBClientPutIfAbsentCallable extends ReflexCallable<List<String>> {

	/** EntryサーバURL */
	private String entryServerUrl;
	/** 登録Entryリスト */
	private List<EntryBase> entries;

	/** ロガー. */
	private Logger logger = LoggerFactory.getLogger(this.getClass());

	/**
	 * コンストラクタ
	 * @param entryServerUrl EntryサーバURL
	 * @param entries 登録Entryリスト
	 */
	public BDBClientPutIfAbsentCallable(String entryServerUrl, List<EntryBase> entries) {
		this.entryServerUrl = entryServerUrl;
		this.entries = entries;
	}

	/**
	 * 非同期処理登録.
	 * @param auth 認証情報
	 * @param requestInfo リクエスト情報
	 * @param connectionInfo コネクション情報 (ReadEntryMapを利用)
	 * @return Future
	 */
	public Future<List<String>> addTask(ReflexAuthentication auth, RequestInfo requestInfo,
			ConnectionInfo connectionInfo)
	throws IOException, TaggingException {
		return (Future<List<String>>)TaskQueueUtil.addTask(this, 0, auth, requestInfo,
				connectionInfo);
	}

	/**
	 * EntryサーバへEntry登録処理.
	 * @return 既に存在したため登録しなかったEntryのIDリスト
	 */
	@Override
	public List<String> call() throws IOException, TaggingException {
		RequestInfo requestInfo = getRequestInfo();
		if (logger.isTraceEnabled()) {
			logger.trace(LogUtil.getRequestInfoStr(requestInfo) +
					"[PutIfAbsent call] start.");
		}

		String serviceName = getServiceName();
		BDBRequester<FeedBase> requester = new BDBRequester<>(BDBResponseType.FEED);
		FeedBase respFeed = requester.request(entryServerUrl,
				BDBClientUtil.getPutIfAbsentEntryUri(), Constants.PUT, entries,
				TaggingEnvUtil.getResourceMapper(serviceName), serviceName, requestInfo,
				getConnectionInfo(), new BDBRequestOption(ResendType.IDEMPOTENT)).data;

		List<String> existIds = new ArrayList<>();
		if (respFeed != null && respFeed.link != null) {
			for (Link link : respFeed.link) {
				existIds.add(link._$title);
			}
		}
		return existIds;
	}

}
