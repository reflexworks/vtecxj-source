package jp.reflexworks.taggingservice.index;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jp.reflexworks.atom.entry.Category;
import jp.reflexworks.atom.entry.EntryBase;
import jp.reflexworks.atom.entry.FeedBase;
import jp.reflexworks.taggingservice.api.ConnectionInfo;
import jp.reflexworks.taggingservice.api.ReflexAuthentication;
import jp.reflexworks.taggingservice.api.ReflexContext;
import jp.reflexworks.taggingservice.api.RequestInfo;
import jp.reflexworks.taggingservice.exception.IllegalParameterException;
import jp.reflexworks.taggingservice.exception.TaggingException;
import jp.reflexworks.taggingservice.model.EditedCondition;
import jp.reflexworks.taggingservice.model.InnerIndex;
import jp.reflexworks.taggingservice.model.UpdatedInfo;
import jp.reflexworks.taggingservice.requester.BDBClientServerConst.BDBIndexType;
import jp.reflexworks.taggingservice.util.Constants.OperationType;
import jp.reflexworks.taggingservice.util.LogUtil;
import jp.reflexworks.taggingservice.util.IndexUtil;
import jp.reflexworks.taggingservice.util.TaggingEntryUtil;
import jp.reflexworks.taggingservice.util.TaggingIndexUtil;

/**
 * インデックス管理クラス.
 */
public class InnerIndexManager extends IndexCommonManager {

	/** ロガー. */
	private Logger logger = LoggerFactory.getLogger(this.getClass());

	/**
	 * インデックス検索
	 * @param editedCondition 検索条件
	 * @param cursorStr カーソル
	 * @param limit 最大取得件数
	 * @param isCount 件数取得の場合true
	 * @param auth 認証情報
	 * @param requestInfo リクエスト情報
	 * @param connectionInfo コネクション情報
	 * @return 検索結果
	 */
	public FeedBase getByInnerIndex(EditedCondition editedCondition,
			String cursorStr, int limit, boolean isCount,
			ReflexAuthentication auth, RequestInfo requestInfo,
			ConnectionInfo connectionInfo)
	throws IOException, TaggingException {
		return getFeedByIndex(editedCondition, cursorStr, limit, isCount,
				BDBIndexType.INDEX, auth, requestInfo, connectionInfo);
	}

	/**
	 * インデックスの登録更新
	 * @param updatedInfos エントリー更新情報
	 * @param reflexContext ReflexContext (スーパーユーザが設定される想定)
	 * @return 登録更新を行った場合true、該当データが無い場合false
	 */
	public boolean putInnerIndex(List<UpdatedInfo> updatedInfos, ReflexContext reflexContext)
	throws IOException, TaggingException {
		String serviceName = reflexContext.getServiceName();
		RequestInfo requestInfo = reflexContext.getRequestInfo();
		if (logger.isTraceEnabled()) {
			logger.debug(LogUtil.getRequestInfoStr(requestInfo) +
					"[putInnerIndex] start.");
		}

		List<EntryBase> innerIndexInfos = new ArrayList<EntryBase>();
		List<EntryBase> deleteIndexInfos = new ArrayList<EntryBase>();
		for (UpdatedInfo updatedInfo : updatedInfos) {
			OperationType flg = updatedInfo.getFlg();
			if (flg != OperationType.DELETE) {
				// 登録更新
				List<EntryBase> tmpInnerIndexInfos = createInnerIndexInfos(
						updatedInfo.getUpdEntry(), false, serviceName, requestInfo);
				if (tmpInnerIndexInfos != null && !tmpInnerIndexInfos.isEmpty()) {
					innerIndexInfos.addAll(tmpInnerIndexInfos);
				}
			} else {
				// 削除
				List<EntryBase> tmpInnerIndexInfos = createInnerIndexInfos(
						updatedInfo.getPrevEntry(), true, serviceName, requestInfo);
				if (tmpInnerIndexInfos != null && !tmpInnerIndexInfos.isEmpty()) {
					deleteIndexInfos.addAll(tmpInnerIndexInfos);
				}
			}
		}

		return putIndex(innerIndexInfos, deleteIndexInfos, false, BDBIndexType.INDEX, reflexContext);
	}

	/**
	 * インデックス情報リストを生成.
	 * @param entry Entry
	 * @param isDelete 削除の場合true
	 * @param serviceName サービス名
	 * @param requestInfo リクエスト情報
	 * @return インデックス情報リスト
	 */
	public List<EntryBase> createInnerIndexInfos(EntryBase entry, boolean isDelete,
			String serviceName, RequestInfo requestInfo) {
		List<EntryBase> indexInfos = new ArrayList<EntryBase>();
		String idUri = entry.getMyUri();
		String id = entry.id;
		List<String> aliases = entry.getAlternate();
		// id uri
		List<InnerIndex> indexes = BDBClientIndexUtil.getInnerIndexesByUri(idUri, entry,
				serviceName, requestInfo);
		List<Category> distkeys = BDBClientIndexUtil.getDistkeysByUri(idUri, entry,
				serviceName, requestInfo);
		addInnerIndexInfos(indexInfos, indexes, distkeys, idUri, isDelete, entry.updated,
				serviceName);
		// DISTKEYの指定があれば、DISTKEYのみのインデックスも作成する。
		if (distkeys != null && !distkeys.isEmpty()) {
			InnerIndex emptyInnerIndex = new InnerIndex(idUri, id);
			indexInfos.add(createInnerIndexInfo(emptyInnerIndex, distkeys, isDelete,
					entry.updated));
		}
		// alias
		if (aliases != null) {
			for (String alias : aliases) {
				indexes = BDBClientIndexUtil.getInnerIndexesByUri(alias, entry,
						serviceName, requestInfo);
				distkeys = BDBClientIndexUtil.getDistkeysByUri(alias, entry,
						serviceName, requestInfo);
				addInnerIndexInfos(indexInfos, indexes, distkeys, alias, isDelete,
						entry.updated, serviceName);
				// DISTKEYの指定があれば、DISTKEYのみのインデックスも作成する。
				if (distkeys != null && !distkeys.isEmpty()) {
					InnerIndex emptyInnerIndex = new InnerIndex(alias, id);
					indexInfos.add(createInnerIndexInfo(emptyInnerIndex, distkeys, isDelete,
							entry.updated));
				}
			}
		}

		if (indexInfos.isEmpty()) {
			return null;
		}
		return indexInfos;
	}

	/**
	 * インデックス情報をEntry形式にしてリストに追加する.
	 * <ul>
	 *   <li>複合インデックス(項目1+項目2[+項目3])は、DISTKEY対象フォルダではDISTKEYの区画内に、
	 *       DISTKEYのないフォルダでは通常のインデックスと同じく親キーの下に作成する。
	 *       (DISTKEY対象フォルダで通常インデックスを併用する設定でも、DISTKEYなしの複合インデックスは作成しない)</li>
	 *   <li>DISTKEY対象フォルダで通常インデックスを併用する設定(opt-in)の場合、
	 *       DISTKEYなしの通常インデックスも作成する。</li>
	 * </ul>
	 * @param indexInfos 追加先リスト
	 * @param indexes インデックス情報
	 * @param distkeys DISTKEYリスト
	 * @param uri キー (ID URIまたはエイリアス)
	 * @param isDelete 削除の場合true
	 * @param updated 元Entryの更新日時
	 * @param serviceName サービス名
	 */
	private void addInnerIndexInfos(List<EntryBase> indexInfos, List<InnerIndex> indexes,
			List<Category> distkeys, String uri, boolean isDelete, String updated,
			String serviceName) {
		if (indexes == null || indexes.isEmpty()) {
			return;
		}
		boolean hasDistkey = distkeys != null && !distkeys.isEmpty();
		boolean plainIndexWithDistkey = false;
		if (hasDistkey) {
			String parentUri = TaggingEntryUtil.removeLastSlash(
					TaggingEntryUtil.getParentUri(uri));
			plainIndexWithDistkey = TaggingIndexUtil.isPlainIndexWithDistkey(parentUri,
					serviceName);
		}
		for (InnerIndex innerIndex : indexes) {
			if (IndexUtil.isCompositeIndexItem(innerIndex.getName())) {
				// 複合インデックス: DISTKEY対象フォルダはDISTKEYの区画内、DISTKEYのないフォルダは親キーの下
				// (DISTKEY対象フォルダのEntryは、DISTKEYの値がなくても空の値でDISTKEYが設定される)
				indexInfos.add(createInnerIndexInfo(innerIndex, distkeys, isDelete, updated));
				continue;
			}
			indexInfos.add(createInnerIndexInfo(innerIndex, distkeys, isDelete, updated));
			if (plainIndexWithDistkey) {
				// DISTKEYなしの通常インデックス
				indexInfos.add(createInnerIndexInfo(innerIndex, null, isDelete, updated));
			}
		}
	}

	/**
	 * インデックス情報をEntry形式にして生成.
	 * @param innerIndex インデックス情報
	 * @param distkeys DISTKEYリスト
	 * @param isDelete 削除の場合true
	 * @return インデックス情報をEntry形式にしたもの
	 */
	public EntryBase createInnerIndexInfo(InnerIndex innerIndex, List<Category> distkeys,
			boolean isDelete) {
		return createInnerIndexInfo(innerIndex, distkeys, isDelete, null);
	}

	/**
	 * インデックス情報をEntry形式にして生成.
	 * @param innerIndex インデックス情報
	 * @param distkeys DISTKEYリスト
	 * @param isDelete 削除の場合true
	 * @param updated 元Entryの更新日時 (インデックスサーバで版の判定に使用)
	 * @return インデックス情報をEntry形式にしたもの
	 */
	public EntryBase createInnerIndexInfo(InnerIndex innerIndex, List<Category> distkeys,
			boolean isDelete, String updated) {
		EntryBase entry = createAtomEntry();
		// link rel="self"のhrefにキー
		entry.setMyUri(innerIndex.getIndexUri());
		// titleに項目名
		entry.title = innerIndex.getName();
		if (!isDelete) {
			// summaryに値
			String text = null;
			Object indexObj = innerIndex.getIndexObj();
			if (indexObj == null) {
				text = "";
			} else {
				if (indexObj instanceof String) {
					text = (String)indexObj;
				} else {
					// インデックス用の文字列に変換する。
					text = IndexUtil.editIndexValue(indexObj);
				}
			}
			entry.summary = text;
		}
		// idにID
		entry.id = innerIndex.getId();
		// updatedに元Entryの更新日時
		entry.updated = updated;

		// DISTKEY
		entry.category = distkeys;

		return entry;
	}

	/**
	 * インデックス部分更新処理
	 * @param parentUri 親キー
	 * @param feed 更新対象Entryリスト
	 * @param items 更新対象項目リスト
	 * @param distkeyItems 更新対象DISTKEY項目リスト
	 * @param isDelete 削除の場合true
	 * @param serviceName サービス名
	 * @param reflexContext ReflexContext
	 */
	public void putIndexPartially(String parentUri, FeedBase feed, List<String> items,
			List<String> distkeyItems,
			boolean isDelete, String serviceName, ReflexContext reflexContext)
	throws IOException, TaggingException {
		RequestInfo requestInfo = reflexContext.getRequestInfo();
		List<EntryBase> tmpIndexInfos = new ArrayList<>();
		for (EntryBase entry : feed.entry) {
			// Entryを1件ずつ読み、指定された項目に値がある場合はインデックス登録を行う。
			String uri = TaggingEntryUtil.getUriByParent(parentUri, entry);
			try {
				List<InnerIndex> indexes = null;
				List<Category> distkeys = null;
				// 部分更新のため、指定されたインデックス項目のみ対象
				if (items != null && !items.isEmpty()) {
					indexes = BDBClientIndexUtil.getInnerIndexesByUri(uri, entry,
							items, serviceName, requestInfo);
				}
				// 部分更新のため、指定されたDISTKEYのみ対象
				if (distkeyItems != null && !distkeyItems.isEmpty()) {
					distkeys = BDBClientIndexUtil.getDistkeysByUri(uri, entry,
							distkeyItems, serviceName, requestInfo);
				}
				if (indexes != null) {
					// インデックス、またはDISTKEY+インデックス
					addInnerIndexInfos(tmpIndexInfos, indexes, distkeys, uri, isDelete,
							entry.updated, serviceName);
				} else {
					// DISTKEYのみのインデックス
					InnerIndex emptyInnerIndex = new InnerIndex(uri, entry.id);
					tmpIndexInfos.add(createInnerIndexInfo(emptyInnerIndex, distkeys, isDelete,
							entry.updated));
				}

			} catch (IllegalParameterException e) {
				String msg = e.getMessage();
				// "The item name is not defined. "エラーであれば読み飛ばす。その他はスローする。
				if (msg == null || !msg.startsWith(BDBClientIndexUtil.MSG_NOT_DEFINED_PREFIX)) {
					throw e;
				}
			}
		}

		// 部分更新
		List<EntryBase> innerIndexInfos = null;
		List<EntryBase> deleteIndexInfos = null;
		if (isDelete) {
			deleteIndexInfos = tmpIndexInfos;
		} else {
			innerIndexInfos = tmpIndexInfos;
		}
		putIndex(innerIndexInfos, deleteIndexInfos, true, BDBIndexType.INDEX, reflexContext);
	}

	/**
	 * インデックスの環境クローズ
	 * @param serviceName サービス名
	 * @param reflexContext ReflexContext
	 * @return リクエストを送った場合true、対象サーバが無い場合false
	 */
	public boolean closeInnerIndex(String serviceName, ReflexContext reflexContext)
	throws IOException, TaggingException {
		return closeIndex(BDBIndexType.INDEX, reflexContext);
	}

}
