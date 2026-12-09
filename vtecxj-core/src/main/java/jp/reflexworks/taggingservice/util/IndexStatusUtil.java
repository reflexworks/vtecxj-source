package jp.reflexworks.taggingservice.util;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jp.reflexworks.atom.entry.Category;
import jp.reflexworks.atom.entry.EntryBase;
import jp.reflexworks.taggingservice.api.ReflexAuthentication;
import jp.reflexworks.taggingservice.api.RequestInfo;
import jp.reflexworks.taggingservice.api.ConnectionInfo;
import jp.reflexworks.taggingservice.exception.TaggingException;
import jp.reflexworks.taggingservice.model.UpdatedInfo;
import jp.reflexworks.taggingservice.sys.SystemContext;
import jp.reflexworks.taggingservice.util.Constants.OperationType;
import jp.sourceforge.reflex.util.StringUtils;

/**
 * インデックス状態管理 (building / ready) ユーティリティ.
 * <p>
 * 状態は /_settings/indexstatus エントリーの category に保持する。
 * <ul>
 *   <li>scheme : {親キー}#{項目名} (項目名は複合インデックスの場合 項目1+項目2[+項目3])</li>
 *   <li>label : building または ready</li>
 * </ul>
 * テンプレート更新時に、追加・変更されたインデックス項目を building にする。(自動再作成はしない)
 * インデックス再作成(_updateindex)が完了すると ready にする。
 * building の間、そのインデックスは検索に使用しない(インメモリ検索)。
 * 対象は、インデックスのURLパターンが単一の親キー(正規表現でないパス)のもののみ。
 * </p>
 */
public final class IndexStatusUtil {

	/** インデックス定義 : DISTKEY */
	private static final String DEF_DISTKEY = "::";
	/** インデックス定義 : インデックス */
	private static final String DEF_INDEX = ":";
	/** インデックス定義 : 全文検索インデックス */
	private static final String DEF_FULLTEXT = ";";
	/** インデックス定義 : 項目ACL */
	private static final String DEF_ACL = "=";
	/** 正規表現の特殊文字 (これらを含むパターンは単一の親キーとみなさない) */
	private static final Pattern PATTERN_REGEX_META = Pattern.compile("[.*+?\\[\\](){}|\\\\]");

	/** ロガー. */
	private static final Logger logger = LoggerFactory.getLogger(IndexStatusUtil.class);

	/**
	 * コンストラクタ.
	 */
	private IndexStatusUtil() {
	}

	/**
	 * テンプレート更新後の処理.
	 * 更新情報にテンプレート(/_settings/template)が含まれる場合、
	 * 旧定義と新定義を比較して、追加・変更されたインデックス項目を building にする。
	 * @param updatedInfos 更新情報
	 * @param auth 認証情報
	 * @param requestInfo リクエスト情報
	 * @param connectionInfo コネクション情報
	 */
	public static void afterUpdate(List<UpdatedInfo> updatedInfos,
			ReflexAuthentication auth, RequestInfo requestInfo,
			ConnectionInfo connectionInfo)
	throws IOException, TaggingException {
		if (updatedInfos == null) {
			return;
		}
		for (UpdatedInfo updatedInfo : updatedInfos) {
			OperationType flg = updatedInfo.getFlg();
			if (flg != OperationType.INSERT && flg != OperationType.UPDATE) {
				continue;
			}
			EntryBase updEntry = updatedInfo.getUpdEntry();
			if (updEntry == null) {
				continue;
			}
			String uri = TaggingEntryUtil.getUriById(updEntry.id);
			if (!Constants.URI_SETTINGS_TEMPLATE.equals(uri)) {
				continue;
			}
			EntryBase prevEntry = updatedInfo.getPrevEntry();
			String prevRights = prevEntry != null ? prevEntry.rights : null;
			markBuildingByTemplate(prevRights, updEntry.rights, auth, requestInfo,
					connectionInfo);
		}
	}

	/**
	 * テンプレートの旧定義と新定義を比較し、追加・変更されたインデックス項目を building にする.
	 * @param prevRights 旧テンプレートのrights (インデックス・項目ACL定義)
	 * @param newRights 新テンプレートのrights
	 * @param auth 認証情報
	 * @param requestInfo リクエスト情報
	 * @param connectionInfo コネクション情報
	 */
	public static void markBuildingByTemplate(String prevRights, String newRights,
			ReflexAuthentication auth, RequestInfo requestInfo,
			ConnectionInfo connectionInfo)
	throws IOException, TaggingException {
		Map<String, String> prevIndexes = getIndexDefinitions(prevRights);
		Map<String, String> newIndexes = getIndexDefinitions(newRights);

		// キー:{親キー}#{項目名}、値:状態
		Map<String, String> changes = new LinkedHashMap<>();
		for (Map.Entry<String, String> mapEntry : newIndexes.entrySet()) {
			String item = mapEntry.getKey();
			String pattern = mapEntry.getValue();
			if (pattern.equals(prevIndexes.get(item))) {
				continue;	// 変更なし
			}
			String parentUri = getLiteralParentUri(pattern);
			if (parentUri == null) {
				// 単一の親キーでない場合は状態管理の対象外 (従来どおり)
				if (logger.isDebugEnabled()) {
					logger.debug(LogUtil.getRequestInfoStr(requestInfo) +
							"[markBuildingByTemplate] not a single parent key. item=" + item +
							", pattern=" + pattern);
				}
				continue;
			}
			changes.put(IndexUtil.getIndexStatusKey(parentUri, item),
					Constants.INDEXSTATUS_BUILDING);
		}
		// 削除・変更された定義の状態を削除する
		List<String> removeKeys = new ArrayList<>();
		for (Map.Entry<String, String> mapEntry : prevIndexes.entrySet()) {
			String item = mapEntry.getKey();
			String pattern = mapEntry.getValue();
			if (pattern.equals(newIndexes.get(item))) {
				continue;
			}
			String parentUri = getLiteralParentUri(pattern);
			if (parentUri != null) {
				String key = IndexUtil.getIndexStatusKey(parentUri, item);
				if (!changes.containsKey(key)) {
					removeKeys.add(key);
				}
			}
		}
		if (changes.isEmpty() && removeKeys.isEmpty()) {
			return;
		}
		updateStatus(changes, removeKeys, auth, requestInfo, connectionInfo);
	}

	/**
	 * インデックス再作成完了時に、対象のインデックス項目を ready にする.
	 * building でない項目(状態管理対象外を含む)は何もしない。
	 * @param parentUri 親キー
	 * @param items インデックス項目
	 * @param auth 認証情報
	 * @param requestInfo リクエスト情報
	 * @param connectionInfo コネクション情報
	 */
	public static void markReady(String parentUri, Collection<String> items,
			ReflexAuthentication auth, RequestInfo requestInfo,
			ConnectionInfo connectionInfo)
	throws IOException, TaggingException {
		if (StringUtils.isBlank(parentUri) || items == null || items.isEmpty()) {
			return;
		}
		SystemContext systemContext = new SystemContext(auth, requestInfo, connectionInfo);
		EntryBase statusEntry = systemContext.getEntry(Constants.URI_SETTINGS_INDEXSTATUS,
				false);
		if (statusEntry == null || statusEntry.category == null) {
			return;
		}
		Map<String, String> changes = new LinkedHashMap<>();
		for (String item : items) {
			String key = IndexUtil.getIndexStatusKey(parentUri, item);
			for (Category category : statusEntry.category) {
				if (key.equals(category._$scheme) &&
						Constants.INDEXSTATUS_BUILDING.equals(category._$label)) {
					changes.put(key, Constants.INDEXSTATUS_READY);
				}
			}
		}
		if (changes.isEmpty()) {
			return;
		}
		updateStatus(changes, null, auth, requestInfo, connectionInfo);
	}

	/**
	 * インデックス状態エントリーを更新する.
	 * @param changes 更新する状態 (キー:{親キー}#{項目名}、値:状態)
	 * @param removeKeys 削除する状態のキー
	 * @param auth 認証情報
	 * @param requestInfo リクエスト情報
	 * @param connectionInfo コネクション情報
	 */
	private static void updateStatus(Map<String, String> changes, List<String> removeKeys,
			ReflexAuthentication auth, RequestInfo requestInfo,
			ConnectionInfo connectionInfo)
	throws IOException, TaggingException {
		SystemContext systemContext = new SystemContext(auth, requestInfo, connectionInfo);
		EntryBase currentEntry = systemContext.getEntry(Constants.URI_SETTINGS_INDEXSTATUS,
				false);
		// 現在の状態 (順序を保持)
		Map<String, String> statuses = new LinkedHashMap<>();
		if (currentEntry != null && currentEntry.category != null) {
			for (Category category : currentEntry.category) {
				if (!StringUtils.isBlank(category._$scheme)) {
					statuses.put(category._$scheme, category._$label);
				}
			}
		}
		if (removeKeys != null) {
			for (String removeKey : removeKeys) {
				statuses.remove(removeKey);
			}
		}
		statuses.putAll(changes);

		EntryBase statusEntry = TaggingEntryUtil.createEntry(systemContext.getServiceName());
		statusEntry.setMyUri(Constants.URI_SETTINGS_INDEXSTATUS);
		List<Category> categories = new ArrayList<>();
		for (Map.Entry<String, String> mapEntry : statuses.entrySet()) {
			Category category = new Category();
			category._$scheme = mapEntry.getKey();
			category._$label = mapEntry.getValue();
			categories.add(category);
		}
		statusEntry.category = categories;
		systemContext.put(statusEntry);

		if (logger.isInfoEnabled()) {
			logger.info(LogUtil.getRequestInfoStr(requestInfo) +
					"[updateStatus] index status changed. " + changes +
					(removeKeys != null && !removeKeys.isEmpty() ? " removed=" + removeKeys : ""));
		}
	}

	/**
	 * テンプレートのrightsからインデックス定義(インデックス・複合インデックス)を抽出する.
	 * 全文検索インデックス、DISTKEY、暗号化、項目ACLのみの定義は対象外。
	 * @param rights テンプレートのrights
	 * @return インデックス定義 (キー:項目名、値:URLパターン)
	 */
	static Map<String, String> getIndexDefinitions(String rights) {
		Map<String, String> indexes = new LinkedHashMap<>();
		if (StringUtils.isBlank(rights)) {
			return indexes;
		}
		String[] lines = FileReaderUtil.convertArray(rights);
		if (lines == null) {
			return indexes;
		}
		for (String line : lines) {
			if (StringUtils.isBlank(line)) {
				continue;
			}
			// 半角文字のみ (FeedTemplateMapperの解析に合わせる)
			String tmpLine = line.replaceAll("[^(\\x20-\\x7F)]", "");
			int aclIdx = tmpLine.indexOf(DEF_ACL);
			if (aclIdx > -1) {
				tmpLine = tmpLine.substring(0, aclIdx);
			}
			if (tmpLine.contains(DEF_DISTKEY) || tmpLine.contains(DEF_FULLTEXT)) {
				continue;
			}
			int idx = tmpLine.indexOf(DEF_INDEX);
			if (idx <= 0) {
				continue;
			}
			String item = tmpLine.substring(0, idx).trim();
			String pattern = tmpLine.substring(idx + 1).trim();
			if (!item.isEmpty() && !pattern.isEmpty()) {
				indexes.put(item, pattern);
			}
		}
		return indexes;
	}

	/**
	 * URLパターンが単一の親キー(正規表現でないパス)の場合、その親キーを返す.
	 * 先頭の^と末尾の$は除いて判定する。
	 * @param pattern URLパターン
	 * @return 親キー。単一の親キーでない場合null。
	 */
	static String getLiteralParentUri(String pattern) {
		if (StringUtils.isBlank(pattern)) {
			return null;
		}
		String tmp = pattern.trim();
		if (tmp.startsWith("^")) {
			tmp = tmp.substring(1);
		}
		if (tmp.endsWith("$")) {
			tmp = tmp.substring(0, tmp.length() - 1);
		}
		if (!tmp.startsWith("/") || tmp.contains("^") || tmp.contains("$")) {
			return null;
		}
		if (PATTERN_REGEX_META.matcher(tmp).find()) {
			return null;
		}
		return TaggingEntryUtil.removeLastSlash(tmp);
	}

}
