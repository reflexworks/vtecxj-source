package jp.reflexworks.taggingservice.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jp.reflexworks.taggingservice.api.SettingConst;
import jp.reflexworks.taggingservice.env.TaggingEnvUtil;
import jp.reflexworks.taggingservice.exception.InvalidServiceSettingException;
import jp.reflexworks.taggingservice.plugin.ResourceMapperManager;
import jp.sourceforge.reflex.util.StringUtils;

/**
 * インデックスユーティリティ
 */
public class TaggingIndexUtil {

	/** インデックス再作成で複数のインデックス項目を指定する場合の区切り文字 */
	public static final String ITEM_NAMES_DELIMITER = ",";

	/** ロガー. */
	private static final Logger logger = LoggerFactory.getLogger(TaggingIndexUtil.class);

	/**
	 * インデックスを使用するかどうかチェックする.
	 * @param parentUri 親キー
	 * @param itemName 項目名。nullの場合親キーに何らかのインデックス指定があるかどうかチェックする。
	 * @param templateIndexMap インデックス情報 キー:項目、値:URLパターン
	 * @param templateFullTextIndexMap 全文検索インデックス情報 キー:項目、値:URLパターン
	 * @return インデックスを使用する場合true
	 */
	public static boolean useIndex(String parentUri, String itemName,
			Map<String, Pattern> templateIndexMap) {
		if (StringUtils.isBlank(parentUri) || templateIndexMap == null) {
			return false;
		}

		String tmpParamUri = TaggingEntryUtil.removeLastSlash(parentUri);
		if (!StringUtils.isBlank(itemName)) {
			// 項目名指定
			Pattern pattern = templateIndexMap.get(itemName);
			if (pattern != null) {
				Matcher matcher = pattern.matcher(tmpParamUri);
				if (matcher.matches()) {
					return true;
				}
			}
			return false;
		} else {
			// 親キーにインデックス指定があるかどうか
			List<String> indexItemNames = getIndexItemNames(parentUri, templateIndexMap);
			return indexItemNames != null && !indexItemNames.isEmpty();
		}
	}

	/**
	 * 親キーが対象のインデックス項目をすべて取得.
	 * @param parentUri 親キー
	 * @param templateIndexMap インデックス情報 キー:項目、値:URLパターン
	 * @return 対象のインデックス項目リスト
	 */
	public static List<String> getIndexItemNames(String parentUri,
			Map<String, Pattern> templateIndexMap) {
		if (StringUtils.isBlank(parentUri)) {
			return null;
		}
		String tmpParamUri = TaggingEntryUtil.removeLastSlash(parentUri);
		List<String> items = new ArrayList<>();
		// インデックス
		if (templateIndexMap != null) {
			for (Map.Entry<String, Pattern> mapEntry : templateIndexMap.entrySet()) {
				String tmpItem = mapEntry.getKey();
				Pattern pattern = mapEntry.getValue();
				Matcher matcher = pattern.matcher(tmpParamUri);
				if (matcher.matches()) {
					items.add(tmpItem);
				}
			}
		}
		return items;
	}

	/**
	 * インデックス再作成で指定されたインデックス項目(カンマ区切り)を分割.
	 * 各項目の前後の空白は除去し、空の項目は無視する。重複は除く。(指定順を保持)
	 * @param itemNamesStr インデックス項目 (カンマ区切りで複数指定可)
	 * @return インデックス項目リスト。指定が無い場合は空のリスト。
	 */
	public static List<String> getSpecifiedItemNames(String itemNamesStr) {
		Set<String> items = new LinkedHashSet<>();
		if (!StringUtils.isBlank(itemNamesStr)) {
			for (String itemName : itemNamesStr.split(ITEM_NAMES_DELIMITER)) {
				String tmpItemName = itemName.trim();
				if (!tmpItemName.isEmpty()) {
					items.add(tmpItemName);
				}
			}
		}
		return new ArrayList<>(items);
	}

	/**
	 * 作成中(building)のため検索に使用できないインデックスを取得.
	 * @param serviceName サービス名
	 * @return 作成中インデックス ({親キー}#{項目名}) のセット。ない場合は空のセット。
	 */
	public static Set<String> getBuildingIndexItems(String serviceName) {
		ResourceMapperManager resourceMapperManager = TaggingEnvUtil.getResourceMapperManager();
		if (resourceMapperManager == null) {
			return Collections.emptySet();
		}
		return resourceMapperManager.getBuildingIndexItems(serviceName);
	}

	/**
	 * DISTKEY対象フォルダで通常インデックスも作成・使用するかどうか (opt-in).
	 * <p>
	 * サービス設定 _distkey.plainindex.{連番}={親キーの正規表現} に一致する親キーの場合true。
	 * 初期状態ではどのフォルダも対象外。
	 * </p>
	 * @param parentUri 親キー
	 * @param serviceName サービス名
	 * @return DISTKEY対象フォルダで通常インデックスも作成・使用する場合true
	 */
	public static boolean isPlainIndexWithDistkey(String parentUri, String serviceName) {
		if (StringUtils.isBlank(parentUri) || StringUtils.isBlank(serviceName)) {
			return false;
		}
		Map<String, String> patterns = null;
		try {
			patterns = TaggingEnvUtil.getPropMap(serviceName,
					SettingConst.DISTKEY_PLAININDEX_PREFIX);
		} catch (InvalidServiceSettingException e) {
			logger.warn("[isPlainIndexWithDistkey] InvalidServiceSettingException: " +
					e.getMessage());
			return false;
		}
		if (patterns == null || patterns.isEmpty()) {
			return false;
		}
		String tmpParentUri = TaggingEntryUtil.removeLastSlash(parentUri);
		for (String patternStr : patterns.values()) {
			if (StringUtils.isBlank(patternStr)) {
				continue;
			}
			try {
				if (Pattern.compile(patternStr).matcher(tmpParentUri).matches()) {
					return true;
				}
			} catch (PatternSyntaxException e) {
				logger.warn("[isPlainIndexWithDistkey] PatternSyntaxException: " +
						SettingConst.DISTKEY_PLAININDEX_PREFIX + " " + patternStr);
			}
		}
		return false;
	}

}
