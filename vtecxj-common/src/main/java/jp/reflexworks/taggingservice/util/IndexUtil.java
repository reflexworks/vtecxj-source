package jp.reflexworks.taggingservice.util;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jp.reflexworks.atom.api.Condition;
import jp.reflexworks.atom.api.EntryUtil;
import jp.reflexworks.atom.mapper.FeedTemplateConst;
import jp.reflexworks.atom.mapper.FeedTemplateMapper.Meta;
import jp.reflexworks.taggingservice.exception.IllegalParameterException;
import jp.reflexworks.taggingservice.model.EditedCondition;
import jp.sourceforge.reflex.util.DateUtil;
import jp.sourceforge.reflex.util.StringUtils;

/**
 * Indexユーティリティ.
 */
public class IndexUtil {

	/** Date型インデックス項目のフォーマット */
	public static final String INDEX_DATE_FORMAT = "yyyyMMddHHmmssSSS";

	/** 複合インデックスの項目区切り文字 (テンプレートでの指定: 項目1+項目2[+項目3]) */
	public static final String COMPOSITE_INDEX_DELIMITER = "+";
	/** 複合インデックスの項目区切り文字 (正規表現) */
	public static final String COMPOSITE_INDEX_DELIMITER_REGEX = "\\+";
	/** 複合インデックスに指定できる最大項目数 */
	public static final int COMPOSITE_INDEX_MAX = 3;
	/**
	 * 複合インデックスの値の区切り文字.
	 * インデックスキーの selfid 区切り(\u0001)より大きく、各項目のインデックス値に現れない文字とする。
	 */
	public static final String COMPOSITE_VALUE_SEPARATOR = "\u0002";
	/** 複合インデックスの前方一致範囲の終端 (COMPOSITE_VALUE_SEPARATORの次の文字) */
	public static final String COMPOSITE_VALUE_SEPARATOR_END = "\u0003";
	/** インデックス利用不可(作成中)項目の、親キーと項目名の区切り文字 */
	public static final String UNAVAILABLE_ITEM_DELIMITER = "#";
	/** 文字列型 */
	private static final String META_TYPE_STRING = FeedTemplateConst.META_TYPE_STRING;

	/**
	 * フィード検索の条件指定を、各テーブルに合わせた形に変換する。
	 * @param parentUri 親階層またはURI前方一致条件
	 * @param isUriForwardMatch URI前方一致検索の場合true
	 * @param conditions 検索条件
	 * @param metalist Metalist
	 * @param templateIndexMap インデックス情報 キー:項目、値:URLパターン
	 * @param templateFullTextIndexMap 全文検索インデックス情報 キー:項目、値:URLパターン
	 * @param templateDistkeyMap DISTKEY情報 キー:項目、値:URLパターン
	 * @return BDB用の検索条件
	 */
	public static EditedCondition editCondition(String parentUri,
			boolean isUriForwardMatch, List<Condition> conditions,
			List<Meta> metalist, Map<String, Pattern> templateIndexMap,
			Map<String, Pattern> templateFullTextIndexMap,
			Map<String, Pattern> templateDistkeyMap) {
		return editCondition(parentUri, isUriForwardMatch, conditions, metalist,
				templateIndexMap, templateFullTextIndexMap, templateDistkeyMap,
				null, false);
	}

	/**
	 * フィード検索の条件指定を、各テーブルに合わせた形に変換する。
	 * <p>
	 * 以下を考慮する。
	 * <ul>
	 *   <li>複合インデックス (項目1+項目2[+項目3]) の利用 (DISTKEY対象フォルダはDISTKEY指定が必要)</li>
	 *   <li>作成中(building)のインデックスは使用しない (インメモリ検索)</li>
	 *   <li>DISTKEY対象フォルダで通常インデックスを併用する設定 (opt-in)</li>
	 * </ul>
	 * </p>
	 * @param parentUri 親階層またはURI前方一致条件
	 * @param isUriForwardMatch URI前方一致検索の場合true
	 * @param conditions 検索条件
	 * @param metalist Metalist
	 * @param templateIndexMap インデックス情報 キー:項目、値:URLパターン
	 * @param templateFullTextIndexMap 全文検索インデックス情報 キー:項目、値:URLパターン
	 * @param templateDistkeyMap DISTKEY情報 キー:項目、値:URLパターン
	 * @param unavailableIndexItems 作成中のため使用できないインデックス ({親キー}#{項目名}) のセット
	 * @param plainIndexWithDistkey DISTKEY対象フォルダで通常インデックスを併用する場合true
	 * @return BDB用の検索条件
	 */
	public static EditedCondition editCondition(String parentUri,
			boolean isUriForwardMatch, List<Condition> conditions,
			List<Meta> metalist, Map<String, Pattern> templateIndexMap,
			Map<String, Pattern> templateFullTextIndexMap,
			Map<String, Pattern> templateDistkeyMap,
			Set<String> unavailableIndexItems, boolean plainIndexWithDistkey) {
		return editCondition(parentUri, isUriForwardMatch, conditions, metalist,
				templateIndexMap, templateFullTextIndexMap, templateDistkeyMap,
				unavailableIndexItems, plainIndexWithDistkey, true);
	}

	/**
	 * フィード検索の条件指定を、各テーブルに合わせた形に変換する。
	 * <p>
	 * isAutoSelect が true の場合、条件の並び順ではなく条件の集合から使用するインデックスを選ぶ。
	 * (選んだインデックスの条件が先頭になるよう条件を並べ替えてから、従来の判定を行う)
	 * 通常の検索は自動選択を行う(他のオーバーロードは isAutoSelect=true)。
	 * </p>
	 * @param parentUri 親階層またはURI前方一致条件
	 * @param isUriForwardMatch URI前方一致検索の場合true
	 * @param conditions 検索条件
	 * @param metalist Metalist
	 * @param templateIndexMap インデックス情報 キー:項目、値:URLパターン
	 * @param templateFullTextIndexMap 全文検索インデックス情報 キー:項目、値:URLパターン
	 * @param templateDistkeyMap DISTKEY情報 キー:項目、値:URLパターン
	 * @param unavailableIndexItems 作成中のため使用できないインデックス ({親キー}#{項目名}) のセット
	 * @param plainIndexWithDistkey DISTKEY対象フォルダで通常インデックスを併用する場合true
	 * @param isAutoSelect インデックスに使う条件を自動で選ぶ場合true
	 * @return BDB用の検索条件
	 */
	public static EditedCondition editCondition(String parentUri,
			boolean isUriForwardMatch, List<Condition> conditions,
			List<Meta> metalist, Map<String, Pattern> templateIndexMap,
			Map<String, Pattern> templateFullTextIndexMap,
			Map<String, Pattern> templateDistkeyMap,
			Set<String> unavailableIndexItems, boolean plainIndexWithDistkey,
			boolean isAutoSelect) {

		int conditionSize = 0;
		if (conditions != null) {
			conditionSize = conditions.size();
		}
		parentUri = TaggingEntryUtil.removeLastSlash(parentUri);

		Condition indexCondition = null;
		Condition indexConditionRange = null;
		Meta indexMeta = null;
		Condition[] innerConditions = null;
		List<Condition> tmpFtConditions = new ArrayList<Condition>();
		Condition ftCondition = null;
		String distkeyItem = null;
		String distkeyValue = null;

		// 指定されたURIのDISTKEY項目定義
		List<String> distkeyItemsByUri = IndexUtil.getDistkeyItems(parentUri, templateDistkeyMap);

		// 最初に全文検索条件があるかどうかチェック
		if (conditions != null) {
			for (Condition condition : conditions) {
				if (Condition.FULL_TEXT_SEARCH.equals(condition.getEquations())) {
					tmpFtConditions.add(condition);
				}
			}
		}

		if (isUriForwardMatch) {
			// URI前方一致検索
			// 全文検索条件があればエラー
			if (!tmpFtConditions.isEmpty()) {
				throw new IllegalParameterException("Key forward match and full text search can not be specified at the same time.");
			}
			// ソート指定はエラー
			if (conditions != null) {
				for (Condition condition : conditions) {
					if (Condition.ASC.equals(condition.getEquations())) {
						throw new IllegalParameterException("You can not specify sorting in the case of URL forward search.");
					}
				}
			}

			// 検索条件は全てインメモリ検索条件となる。
			if (conditionSize > 0) {
				innerConditions = conditions.toArray(new Condition[0]);
			}
		} else if (!tmpFtConditions.isEmpty()) {
			// 全文検索
			// 全文検索指定されていない項目・URIであればエラー
			for (Condition tmpFtCondition : tmpFtConditions) {
				String prop = tmpFtCondition.getProp();
				Pattern pattern = templateFullTextIndexMap.get(prop);
				if (pattern == null) {
					throw new IllegalParameterException("The item is not specified for full text search. " + prop);
				}
				Matcher matcher = pattern.matcher(parentUri);
				if (!matcher.matches()) {
					throw new IllegalParameterException("The key is not specified for full text search. item=" + prop + ", key=" + parentUri);
				}
			}
			// ソート指定はエラー
			if (conditions != null) {
				for (Condition condition : conditions) {
					if (Condition.ASC.equals(condition.getEquations())) {
						throw new IllegalParameterException("You can not specify sorting in the case of full text search.");
					}
				}
			}

			// DISTKEYがあれば抽出する。
			// その他の検索条件は全てインメモリ検索条件となる。
			List<Condition> innerConditionList = new ArrayList<>();
			for (Condition condition : conditions) {
				if (!tmpFtConditions.contains(condition)) {
					// DISTKEYチェック
					if (StringUtils.isBlank(distkeyItem) &&
							//isDistkeyCondition(parentUri, condition, templateDistkeyMap)) {
							distkeyItemsByUri.contains(condition.getProp())) {
						distkeyItem = condition.getProp();
						//distkeyValue = condition.getValue();
						distkeyValue = editIndexValue(distkeyItem, condition.getValue(), metalist);
					} else {
						innerConditionList.add(condition);
					}
				} else {
					if (ftCondition == null) {
						// 先頭の全文検索条件は全文検索サーバで検索
						ftCondition = condition;
					} else {
						// 2番目以降の全文検索条件は正規表現検索に変換
						Condition rgFtCondition = convertFtCondition(condition);
						innerConditionList.add(rgFtCondition);
					}
				}
			}
			// URIがDISTKEY指定である場合、DISTKEYが条件に設定されていなければエラー
			if (distkeyItemsByUri != null && !distkeyItemsByUri.isEmpty() &&
					StringUtils.isBlank(distkeyItem)) {
				throw new IllegalParameterException("Distkey is required in the case of the key and full text search.");
			}

			if (!innerConditionList.isEmpty()) {
				innerConditions = innerConditionList.toArray(new Condition[0]);
			}

		} else if (conditionSize > 0) {
			// インデックスに使う条件の自動選択 : 選んだ条件が先頭になるよう並べ替える
			if (isAutoSelect) {
				conditions = selectIndexConditions(parentUri, conditions, metalist,
						templateIndexMap, templateDistkeyMap, unavailableIndexItems,
						plainIndexWithDistkey).getConditions();
			}
			// 先頭の検索条件がDISTKEY指定かどうかチェック
			int i = 0;
			Condition firstCondition = conditions.get(i);
			i++;
			//if (isDistkeyCondition(parentUri, firstCondition, templateDistkeyMap)) {
			if (distkeyItemsByUri != null && distkeyItemsByUri.contains(firstCondition.getProp())) {
				distkeyItem = firstCondition.getProp();
				//distkeyValue = firstCondition.getValue();
				distkeyValue = editIndexValue(distkeyItem, firstCondition.getValue(), metalist);

				if (conditionSize > 1) {
					firstCondition = conditions.get(i);
					i++;
				} else {
					firstCondition = null;
				}

				// DISTKEY + 複合インデックス
				// 複合インデックスの最後の項目まで条件が指定されている場合のみ使用する。
				if (conditionSize > 1) {
					EditedCondition compositeCondition = editCompositeCondition(
							parentUri, conditions.subList(1, conditionSize), metalist,
							templateIndexMap, unavailableIndexItems,
							distkeyItem, distkeyValue);
					if (compositeCondition != null) {
						return compositeCondition;
					}
				}
			} else if (distkeyItemsByUri == null || distkeyItemsByUri.isEmpty()) {
				// DISTKEYのないフォルダの複合インデックス
				// 先頭から複合インデックスの項目順に条件が指定され、最後の項目まで条件がある場合のみ使用する。
				EditedCondition compositeCondition = editCompositeCondition(
						parentUri, conditions, metalist,
						templateIndexMap, unavailableIndexItems, null, null);
				if (compositeCondition != null) {
					return compositeCondition;
				}
			}

			// 先頭の検索条件がインデックスに合致するか確認
			if (firstCondition != null) {
				String firstProp = firstCondition.getProp();
				String firstOperation = firstCondition.getEquations();
				boolean useIndex = false;
				if (templateIndexMap != null && templateIndexMap.containsKey(firstProp) &&
						!isCompositeIndexItem(firstProp) &&
						!isUnavailableIndexItem(parentUri, firstProp, unavailableIndexItems)) {
					// DISTKEY対象URIであり、DISTKEYの指定がない場合はインデックスが作成されていないのでインメモリ検索
					// (DISTKEY対象フォルダで通常インデックスを併用する設定の場合はインデックス検索)
					if (distkeyItemsByUri != null && !distkeyItemsByUri.isEmpty() &&
							StringUtils.isBlank(distkeyItem) && !plainIndexWithDistkey) {
						// インデックスではない。インメモリ検索。
					} else {
						// 以下の演算子のみインデックス対象
						if (firstOperation.equals(Condition.EQUAL) ||
								firstOperation.equals(Condition.GREATER_THAN) ||
								firstOperation.equals(Condition.GREATER_THAN_OR_EQUAL) ||
								firstOperation.equals(Condition.LESS_THAN) ||
								firstOperation.equals(Condition.LESS_THAN_OR_EQUAL) ||
								firstOperation.equals(Condition.FORWARD_MATCH) ||
								firstOperation.equals(Condition.ASC)) {
							// 親階層がインデックスパターンに合致するかチェック
							Matcher matcher = templateIndexMap.get(firstProp).matcher(parentUri);
							useIndex = matcher.matches();
						}
					}
				}
				if (useIndex) {
					List<Condition> subConditions = conditions.subList(i, conditionSize);
					// 2番目以降の条件にソートが指定されていればエラー
					for (Condition condition : subConditions) {
						if (Condition.ASC.equals(condition.getEquations())) {
							throw new IllegalParameterException("You can not specify sorting for the second and subsequent conditions.");
						}
					}

					if (firstOperation.equals(Condition.ASC)) {
						// ソート項目の追加条件があるかどうかチェックする
						List<Condition> tmpSubConditions = new ArrayList<Condition>();
						int j = 0;
						for (Condition subCondition : subConditions) {
							if (firstProp.equals(subCondition.getProp()) &&
									(subCondition.getEquations().equals(Condition.GREATER_THAN) ||
									 subCondition.getEquations().equals(Condition.GREATER_THAN_OR_EQUAL) ||
									 subCondition.getEquations().equals(Condition.LESS_THAN) ||
									 subCondition.getEquations().equals(Condition.LESS_THAN_OR_EQUAL) ||
									 subCondition.getEquations().equals(Condition.FORWARD_MATCH) ||
									 subCondition.getEquations().equals(Condition.EQUAL))) {
								// インデックス条件を書き換える
								firstCondition = subCondition;
								firstOperation = firstCondition.getEquations();

								// 条件リストを書き換える
								tmpSubConditions.addAll(subConditions.subList(j + 1,
										subConditions.size()));
								subConditions = tmpSubConditions;
								break;
							}
							tmpSubConditions.add(subCondition);
							j++;
						}
					}
					indexCondition = firstCondition;
					indexMeta = TaggingEntryUtil.getMeta(metalist, firstProp);
					List<Condition> innerConditionList = new ArrayList<Condition>();
					// インデックス検索の追加条件があるかどうかチェックする
					if (firstOperation.equals(Condition.GREATER_THAN) ||
							firstOperation.equals(Condition.GREATER_THAN_OR_EQUAL)) {
						for (Condition subCondition : subConditions) {
							if (firstProp.equals(subCondition.getProp()) &&
									(subCondition.getEquations().equals(Condition.LESS_THAN) ||
									 subCondition.getEquations().equals(Condition.LESS_THAN_OR_EQUAL))) {
								// インデックス検索の追加条件
								indexConditionRange = subCondition;
							} else {
								// インメモリ検索
								innerConditionList.add(subCondition);
							}
						}

					} else if (firstOperation.equals(Condition.LESS_THAN) ||
							firstOperation.equals(Condition.LESS_THAN_OR_EQUAL)) {
						for (Condition subCondition : subConditions) {
							if (firstProp.equals(subCondition.getProp()) &&
									(subCondition.getEquations().equals(Condition.GREATER_THAN) ||
									 subCondition.getEquations().equals(Condition.GREATER_THAN_OR_EQUAL))) {
								// インデックス検索の追加条件
								indexConditionRange = subCondition;
							} else {
								// インメモリ検索
								innerConditionList.add(subCondition);
							}
						}

					} else {
						// 残りの条件は全てインメモリ検索
						innerConditionList.addAll(subConditions);
					}

					// DISTKEYチェック
					List<Condition> tmpInnerConditionList = new ArrayList<>();
					for (Condition condition : innerConditionList) {
						if (StringUtils.isBlank(distkeyItem) &&
								isDistkeyCondition(parentUri, condition, templateDistkeyMap)) {
							distkeyItem = condition.getProp();
							//distkeyValue = condition.getValue();
							distkeyValue = editIndexValue(distkeyItem, condition.getValue(), metalist);
						} else {
							tmpInnerConditionList.add(condition);
						}
					}
					innerConditions = tmpInnerConditionList.toArray(new Condition[0]);

				} else {
					// ソートが指定されていればエラー
					for (Condition condition : conditions) {
						if (Condition.ASC.equals(condition.getEquations())) {
							throw new IllegalParameterException("You can not specify sorting for the item that is not indexed. " + condition.getProp());
						}
					}

					// 検索条件は全てインメモリ検索
					//innerConditions = conditions.toArray(new Condition[0]);
					// DISTKEYチェック
					List<Condition> tmpInnerConditionList = new ArrayList<>();
					for (Condition condition : conditions) {
						if (StringUtils.isBlank(distkeyItem) &&
								isDistkeyCondition(parentUri, condition, templateDistkeyMap)) {
							distkeyItem = condition.getProp();
							//distkeyValue = condition.getValue();
							distkeyValue = editIndexValue(distkeyItem, condition.getValue(), metalist);
						} else {
							tmpInnerConditionList.add(condition);
						}
					}
					innerConditions = tmpInnerConditionList.toArray(new Condition[0]);
				}
			}
		}

		return new EditedCondition(parentUri, isUriForwardMatch, indexCondition,
				indexConditionRange, indexMeta, innerConditions, ftCondition,
				distkeyItem, distkeyValue);
	}

	/**
	 * 2番目以降の全文検索条件を正規表現検索に変換
	 * @param ftCondition 全文検索条件
	 * @return 全文検索条件を正規表現検索に変換したもの
	 */
	private static Condition convertFtCondition(Condition ftCondition) {
		String prop = ftCondition.getProp();
		String val = escapeRegex(ftCondition.getValue());
		return new Condition(prop, Condition.REGEX, val);
	}

	/**
	 * 正規表現の予約文字をエスケープ
	 * @param str 変換元文字列
	 * @return 編集した文字列
	 */
	private static String escapeRegex(String str) {
		// 最初はエスケープ文字をエスケープ
		String tmpStr = escapeProc(str, "\\");
		// 以降は、正規表現の予約文字をエスケープ
		tmpStr = escapeProc(str, "*");
		tmpStr = escapeProc(str, "+");
		tmpStr = escapeProc(str, ".");
		tmpStr = escapeProc(str, "?");
		tmpStr = escapeProc(str, "{");
		tmpStr = escapeProc(str, "}");
		tmpStr = escapeProc(str, "(");
		tmpStr = escapeProc(str, ")");
		tmpStr = escapeProc(str, "[");
		tmpStr = escapeProc(str, "]");
		tmpStr = escapeProc(str, "^");
		tmpStr = escapeProc(str, "$");
		tmpStr = escapeProc(str, "-");
		tmpStr = escapeProc(str, "|");
		tmpStr = escapeProc(str, "/");

		return ".*" + tmpStr + ".*";
	}

	/**
	 * 指定された文字をエスケープ
	 * @param text 変換元文字列
	 * @param escapeStr エスケープ文字列
	 * @return 編集した文字列
	 */
	private static String escapeProc(String text, String escapeStr) {
		return text.replace(escapeStr, "\\" + escapeStr);
	}

	/**
	 * インデックス条件の自動選択の結果.
	 */
	public static class IndexSelection {
		/** 並べ替えた検索条件 */
		private final List<Condition> conditions;
		/** ソート条件をインデックスで処理できる場合true */
		private final boolean sortByIndex;

		/**
		 * コンストラクタ.
		 * @param conditions 並べ替えた検索条件
		 * @param sortByIndex ソート条件をインデックスで処理できる場合true
		 */
		IndexSelection(List<Condition> conditions, boolean sortByIndex) {
			this.conditions = conditions;
			this.sortByIndex = sortByIndex;
		}

		/**
		 * 並べ替えた検索条件を取得.
		 * DISTKEY、選んだインデックスの条件、その他の条件(元の順)の順。
		 * @return 並べ替えた検索条件
		 */
		public List<Condition> getConditions() {
			return conditions;
		}

		/**
		 * ソート条件をインデックスで処理できるかどうか.
		 * @return ソート条件をインデックスで処理できる場合true (ソート条件がない場合false)
		 */
		public boolean isSortByIndex() {
			return sortByIndex;
		}
	}

	/**
	 * インデックスに使う条件を自動で選ぶ.
	 * <p>
	 * 条件の並び順ではなく条件の集合から、以下の優先順で使用するインデックスを選ぶ。
	 * <ol>
	 *   <li>DISTKEYの完全一致条件は位置に関係なく抽出する。</li>
	 *   <li>複合インデックス : 構成項目の条件がそろっているもの(最後の項目より前は完全一致、
	 *       最後の項目は完全一致・前方一致(文字列)・範囲・ソート)。項目数の多いものを優先する。</li>
	 *   <li>単体インデックスの完全一致</li>
	 *   <li>単体インデックスの前方一致</li>
	 *   <li>単体インデックスの範囲</li>
	 * </ol>
	 * 同じ優先度の単体インデックスが複数ある場合は、条件の並びが先のものを選ぶ。
	 * ソート条件がある場合は、ソート項目を含むインデックスに限る。
	 * 複合インデックスは最後の項目のソートを優先し、なければ途中の項目(2番目以降)のソートでも使用する。
	 * (途中の項目のソートは、前の項目がすべて完全一致であること。後ろの項目に値がないエントリーは結果に含まれない)
	 * 作成中(building)のインデックスは選ばない。
	 * DISTKEY対象フォルダでDISTKEYの指定がない場合、通常インデックスを併用する設定でなければ選ばない。
	 * (複合インデックスはDISTKEYの指定が必要)
	 * </p>
	 * @param parentUri 親キー
	 * @param conditions 検索条件
	 * @param metalist Metalist
	 * @param templateIndexMap インデックス情報
	 * @param templateDistkeyMap DISTKEY情報
	 * @param unavailableIndexItems 作成中のインデックス
	 * @param plainIndexWithDistkey DISTKEY対象フォルダで通常インデックスを併用する場合true
	 * @return 選択結果 (並べ替えた検索条件と、ソートをインデックスで処理できるかどうか)
	 */
	public static IndexSelection selectIndexConditions(String parentUri,
			List<Condition> conditions, List<Meta> metalist,
			Map<String, Pattern> templateIndexMap, Map<String, Pattern> templateDistkeyMap,
			Set<String> unavailableIndexItems, boolean plainIndexWithDistkey) {
		if (conditions == null || conditions.isEmpty()) {
			return new IndexSelection(conditions, false);
		}
		String tmpParentUri = TaggingEntryUtil.removeLastSlash(parentUri);
		List<String> distkeyItems = templateDistkeyMap != null ?
				getDistkeyItems(tmpParentUri, templateDistkeyMap) : new ArrayList<>();
		boolean isDistkeyFolder = !distkeyItems.isEmpty();

		// DISTKEYの完全一致条件 (位置に関係なく先頭のもの)
		Condition distkeyCondition = null;
		List<Condition> restConditions = new ArrayList<>();
		for (Condition condition : conditions) {
			if (distkeyCondition == null && isDistkeyFolder &&
					Condition.EQUAL.equals(condition.getEquations()) &&
					distkeyItems.contains(condition.getProp())) {
				distkeyCondition = condition;
			} else {
				restConditions.add(condition);
			}
		}
		// ソート条件
		Condition sortCondition = null;
		for (Condition condition : restConditions) {
			if (Condition.ASC.equals(condition.getEquations())) {
				sortCondition = condition;
				break;
			}
		}

		List<Condition> selected = null;
		// 複合インデックス (DISTKEY対象フォルダはDISTKEYの指定が必要)
		// 最後の項目まで条件がそろうものを優先し、なければ途中の項目のソートで使えるもの
		if (!isDistkeyFolder || distkeyCondition != null) {
			List<String> compositeItems = getCompositeIndexItems(tmpParentUri,
					templateIndexMap, unavailableIndexItems);
			for (boolean allowMidSort : new boolean[]{false, true}) {
				for (String compositeItem : compositeItems) {
					selected = selectCompositeConditions(compositeItem, restConditions,
							sortCondition, metalist, allowMidSort);
					if (selected != null) {
						break;
					}
				}
				if (selected != null || sortCondition == null) {
					break;
				}
			}
		}
		// 単体インデックス
		if (selected == null &&
				(!isDistkeyFolder || distkeyCondition != null || plainIndexWithDistkey)) {
			if (sortCondition != null) {
				if (isUsableSingleIndex(tmpParentUri, sortCondition.getProp(),
						templateIndexMap, unavailableIndexItems)) {
					selected = new ArrayList<>();
					selected.add(sortCondition);
				}
			} else {
				String[][] priorities = {
					{Condition.EQUAL},
					{Condition.FORWARD_MATCH},
					{Condition.GREATER_THAN, Condition.GREATER_THAN_OR_EQUAL,
						Condition.LESS_THAN, Condition.LESS_THAN_OR_EQUAL},
				};
				for (String[] operations : priorities) {
					for (Condition condition : restConditions) {
						if (containsOperation(operations, condition.getEquations()) &&
								isUsableSingleIndex(tmpParentUri, condition.getProp(),
										templateIndexMap, unavailableIndexItems)) {
							selected = new ArrayList<>();
							selected.add(condition);
							break;
						}
					}
					if (selected != null) {
						break;
					}
				}
			}
		}

		// 並べ替え : DISTKEY、選んだ条件、その他の条件(元の順)
		List<Condition> retConditions = new ArrayList<>();
		if (distkeyCondition != null) {
			retConditions.add(distkeyCondition);
		}
		if (selected != null) {
			retConditions.addAll(selected);
		}
		for (Condition condition : restConditions) {
			if (selected == null || !containsInstance(selected, condition)) {
				retConditions.add(condition);
			}
		}
		boolean sortByIndex = sortCondition != null && selected != null &&
				containsInstance(selected, sortCondition);
		return new IndexSelection(retConditions, sortByIndex);
	}

	/**
	 * 複合インデックスに使う条件を選ぶ.
	 * @param compositeItem 複合インデックス項目名
	 * @param conditions DISTKEYを除いた検索条件
	 * @param sortCondition ソート条件 (なければnull)
	 * @param metalist Metalist
	 * @param allowMidSort 途中の項目のソートを許可する場合true (2番目以降の項目。前の項目は完全一致)
	 * @return 複合インデックスの項目順に並べた条件。条件がそろわない場合null。
	 */
	private static List<Condition> selectCompositeConditions(String compositeItem,
			List<Condition> conditions, Condition sortCondition, List<Meta> metalist,
			boolean allowMidSort) {
		String[] parts = getCompositeIndexParts(compositeItem);
		// 対象の項目 : 通常は最後の項目、途中の項目のソートの場合はソート項目
		int targetIdx = parts.length - 1;
		if (allowMidSort) {
			if (sortCondition == null) {
				return null;
			}
			targetIdx = -1;
			for (int i = 1; i < parts.length - 1; i++) {
				if (parts[i].equals(sortCondition.getProp())) {
					targetIdx = i;
					break;
				}
			}
			if (targetIdx < 0) {
				return null;
			}
		}
		List<Condition> selected = new ArrayList<>();
		// 対象の項目より前は完全一致
		for (int i = 0; i < targetIdx; i++) {
			Condition found = null;
			for (Condition condition : conditions) {
				if (parts[i].equals(condition.getProp()) &&
						Condition.EQUAL.equals(condition.getEquations()) &&
						!StringUtils.isBlank(condition.getValue()) &&
						!containsInstance(selected, condition)) {
					found = condition;
					break;
				}
			}
			if (found == null) {
				return null;
			}
			selected.add(found);
		}
		// 対象の項目
		String lastProp = parts[targetIdx];
		Condition lastCondition = null;
		if (sortCondition != null) {
			// ソート条件がある場合は最後の項目のソートであること
			if (!lastProp.equals(sortCondition.getProp())) {
				return null;
			}
			lastCondition = sortCondition;
		} else {
			Meta lastMeta = getMeta(metalist, lastProp);
			boolean isString = lastMeta != null &&
					META_TYPE_STRING.equals(lastMeta.type);
			String[][] priorities = {
				{Condition.EQUAL},
				{Condition.FORWARD_MATCH},
				{Condition.GREATER_THAN, Condition.GREATER_THAN_OR_EQUAL,
					Condition.LESS_THAN, Condition.LESS_THAN_OR_EQUAL},
			};
			for (String[] operations : priorities) {
				for (Condition condition : conditions) {
					if (lastProp.equals(condition.getProp()) &&
							containsOperation(operations, condition.getEquations()) &&
							!containsInstance(selected, condition)) {
						if (Condition.FORWARD_MATCH.equals(condition.getEquations()) &&
								!isString) {
							continue;
						}
						lastCondition = condition;
						break;
					}
				}
				if (lastCondition != null) {
					break;
				}
			}
		}
		if (lastCondition == null) {
			return null;
		}
		selected.add(lastCondition);
		return selected;
	}

	/**
	 * 単体インデックスとして使用できる項目かどうか.
	 * @param parentUri 親キー
	 * @param prop 項目名
	 * @param templateIndexMap インデックス情報
	 * @param unavailableIndexItems 作成中のインデックス
	 * @return 使用できる場合true
	 */
	private static boolean isUsableSingleIndex(String parentUri, String prop,
			Map<String, Pattern> templateIndexMap, Set<String> unavailableIndexItems) {
		if (templateIndexMap == null || prop == null || isCompositeIndexItem(prop)) {
			return false;
		}
		Pattern pattern = templateIndexMap.get(prop);
		if (pattern == null || isUnavailableIndexItem(parentUri, prop, unavailableIndexItems)) {
			return false;
		}
		return pattern.matcher(parentUri).matches();
	}

	/**
	 * 演算子が指定されたもののいずれかかどうか.
	 * @param operations 演算子リスト
	 * @param operation 演算子
	 * @return いずれかに一致する場合true
	 */
	private static boolean containsOperation(String[] operations, String operation) {
		for (String tmp : operations) {
			if (tmp.equals(operation)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * リストに同じインスタンスが含まれるかどうか.
	 * (同じ内容の条件が複数指定された場合を区別するため、equalsではなく参照で比較する)
	 * @param conditions 条件リスト
	 * @param condition 条件
	 * @return 含まれる場合true
	 */
	private static boolean containsInstance(List<Condition> conditions, Condition condition) {
		for (Condition tmp : conditions) {
			if (tmp == condition) {
				return true;
			}
		}
		return false;
	}

	/**
	 * 複合インデックスの検索条件を編集する.
	 * <p>
	 * DISTKEY対象フォルダではDISTKEYの次から、DISTKEYのないフォルダでは先頭から、
	 * 複合インデックスの項目順に条件が指定されている場合のみ複合インデックスを使用する。
	 * <ul>
	 *   <li>最後の項目より前の項目は完全一致(eq)であること</li>
	 *   <li>最後の項目は eq、範囲(gt/ge/lt/le)、前方一致(fm、文字列のみ)、ソート(s) のいずれか</li>
	 *   <li>途中の項目を飛ばした指定や、最後の項目の条件がない場合は使用しない(従来どおり単体インデックス)</li>
	 * </ul>
	 * 条件に合う複合インデックスが複数ある場合、項目数の多いものを優先する。
	 * </p>
	 * @param parentUri 親キー
	 * @param conditions DISTKEYを除いた検索条件
	 * @param metalist Metalist
	 * @param templateIndexMap インデックス情報
	 * @param unavailableIndexItems 作成中のインデックス
	 * @param distkeyItem DISTKEY項目 (DISTKEYのないフォルダの場合null)
	 * @param distkeyValue DISTKEYの値 (インデックス用に編集済み。DISTKEYのないフォルダの場合null)
	 * @return 複合インデックスを使用する検索条件。使用しない場合null。
	 */
	private static EditedCondition editCompositeCondition(String parentUri,
			List<Condition> conditions, List<Meta> metalist,
			Map<String, Pattern> templateIndexMap, Set<String> unavailableIndexItems,
			String distkeyItem, String distkeyValue) {
		List<String> compositeItems = getCompositeIndexItems(parentUri, templateIndexMap,
				unavailableIndexItems);
		// 最後の項目まで条件がある複合インデックスを優先し、なければ途中の項目のソートで使用する
		for (boolean allowMidSort : new boolean[]{false, true}) {
			for (String compositeItem : compositeItems) {
				EditedCondition editedCondition = editCompositeCondition(parentUri,
						compositeItem, conditions, metalist, distkeyItem, distkeyValue,
						allowMidSort);
				if (editedCondition != null) {
					return editedCondition;
				}
			}
		}
		return null;
	}

	/**
	 * 指定された複合インデックスで検索条件を編集する.
	 * <p>
	 * 先頭から複合インデックスの項目順に条件が並んでいること。
	 * <ul>
	 *   <li>最後の項目 : 前の項目がすべて完全一致で、最後の項目に完全一致・前方一致(文字列)・範囲・ソートの条件がある。</li>
	 *   <li>途中の項目のソート (allowMidSort=trueの場合) : 前の項目(1項目以上)がすべて完全一致で、
	 *       途中の項目のソートが指定されている。同じ項目の完全一致・前方一致・範囲の追加条件も使用する。
	 *       結果は途中の項目、後ろの項目の順に並ぶ。後ろの項目に値がないエントリーは複合インデックスがないため含まれない。</li>
	 * </ul>
	 * </p>
	 * @param parentUri 親キー
	 * @param compositeItem 複合インデックス項目名 (項目1+項目2[+項目3])
	 * @param conditions DISTKEYを除いた検索条件
	 * @param metalist Metalist
	 * @param distkeyItem DISTKEY項目
	 * @param distkeyValue DISTKEYの値
	 * @param allowMidSort 途中の項目のソートを許可する場合true
	 * @return 複合インデックスを使用する検索条件。条件が合わない場合null。
	 */
	private static EditedCondition editCompositeCondition(String parentUri,
			String compositeItem, List<Condition> conditions, List<Meta> metalist,
			String distkeyItem, String distkeyValue, boolean allowMidSort) {
		String[] parts = getCompositeIndexParts(compositeItem);
		int partSize = parts.length;
		if (conditions == null || conditions.isEmpty()) {
			return null;
		}
		// 先頭から完全一致の項目 (最後の項目より前まで)
		int targetIdx = 0;
		while (targetIdx < partSize - 1 && targetIdx < conditions.size()) {
			Condition condition = conditions.get(targetIdx);
			if (parts[targetIdx].equals(condition.getProp()) &&
					Condition.EQUAL.equals(condition.getEquations()) &&
					!StringUtils.isBlank(condition.getValue())) {
				targetIdx++;
			} else {
				break;
			}
		}
		if (targetIdx >= conditions.size()) {
			return null;
		}
		String lastProp = parts[targetIdx];
		Condition lastCondition = conditions.get(targetIdx);
		if (!lastProp.equals(lastCondition.getProp())) {
			return null;
		}
		// 途中の項目 : ソート指定のみ (前の項目が1項目以上完全一致)
		boolean isMidSort = targetIdx < partSize - 1;
		if (isMidSort && (!allowMidSort || targetIdx == 0 ||
				!Condition.ASC.equals(lastCondition.getEquations()))) {
			return null;
		}
		StringBuilder prefixSb = new StringBuilder();
		for (int j = 0; j < targetIdx; j++) {
			prefixSb.append(editIndexValue(parts[j], conditions.get(j).getValue(), metalist));
			prefixSb.append(COMPOSITE_VALUE_SEPARATOR);
		}
		String prefix = prefixSb.toString();
		List<Condition> restConditions = new ArrayList<>(
				conditions.subList(targetIdx + 1, conditions.size()));
		String lastOperation = lastCondition.getEquations();

		// ソート指定の場合、同じ項目の追加条件があればその条件をインデックス条件とする。
		if (Condition.ASC.equals(lastOperation)) {
			Iterator<Condition> it = restConditions.iterator();
			while (it.hasNext()) {
				Condition subCondition = it.next();
				String subOperation = subCondition.getEquations();
				if (lastProp.equals(subCondition.getProp()) &&
						(Condition.EQUAL.equals(subOperation) ||
						 Condition.GREATER_THAN.equals(subOperation) ||
						 Condition.GREATER_THAN_OR_EQUAL.equals(subOperation) ||
						 Condition.LESS_THAN.equals(subOperation) ||
						 Condition.LESS_THAN_OR_EQUAL.equals(subOperation) ||
						 Condition.FORWARD_MATCH.equals(subOperation))) {
					lastCondition = subCondition;
					lastOperation = subOperation;
					it.remove();
					break;
				}
			}
		}
		Meta lastMeta = getMeta(metalist, lastProp);

		Condition indexCondition = null;
		Condition indexConditionRange = null;
		if (Condition.ASC.equals(lastOperation)) {
			// ソートのみ : 前の項目の前方一致 (結果は対象項目の昇順)
			indexCondition = new Condition(compositeItem, Condition.FORWARD_MATCH, prefix);

		} else if (Condition.EQUAL.equals(lastOperation)) {
			String value = prefix + editIndexValue(lastProp, lastCondition.getValue(), metalist);
			if (isMidSort) {
				// 途中の項目の完全一致 : 後ろに項目が続くため前方一致
				indexCondition = new Condition(compositeItem, Condition.FORWARD_MATCH,
						value + COMPOSITE_VALUE_SEPARATOR);
			} else {
				indexCondition = new Condition(compositeItem, Condition.EQUAL, value);
			}

		} else if (Condition.FORWARD_MATCH.equals(lastOperation)) {
			// 前方一致は文字列項目のみ
			if (lastMeta == null || !META_TYPE_STRING.equals(lastMeta.type)) {
				return null;
			}
			indexCondition = new Condition(compositeItem, Condition.FORWARD_MATCH,
					prefix + StringUtils.null2blank(lastCondition.getValue()));

		} else if (Condition.GREATER_THAN.equals(lastOperation) ||
				Condition.GREATER_THAN_OR_EQUAL.equals(lastOperation)) {
			indexCondition = createCompositeRangeCondition(compositeItem, lastOperation,
					prefix, editIndexValue(lastProp, lastCondition.getValue(), metalist),
					isMidSort);
			Condition rangeCondition = removeRangeCondition(restConditions, lastProp,
					Condition.LESS_THAN, Condition.LESS_THAN_OR_EQUAL);
			if (rangeCondition != null) {
				indexConditionRange = createCompositeRangeCondition(compositeItem,
						rangeCondition.getEquations(), prefix,
						editIndexValue(lastProp, rangeCondition.getValue(), metalist),
						isMidSort);
			} else {
				// 上限なし : 前の項目の範囲内に限定する
				indexConditionRange = new Condition(compositeItem, Condition.LESS_THAN_OR_EQUAL,
						getCompositePrefixEnd(prefix));
			}

		} else if (Condition.LESS_THAN.equals(lastOperation) ||
				Condition.LESS_THAN_OR_EQUAL.equals(lastOperation)) {
			indexCondition = createCompositeRangeCondition(compositeItem, lastOperation,
					prefix, editIndexValue(lastProp, lastCondition.getValue(), metalist),
					isMidSort);
			Condition rangeCondition = removeRangeCondition(restConditions, lastProp,
					Condition.GREATER_THAN, Condition.GREATER_THAN_OR_EQUAL);
			if (rangeCondition != null) {
				indexConditionRange = createCompositeRangeCondition(compositeItem,
						rangeCondition.getEquations(), prefix,
						editIndexValue(lastProp, rangeCondition.getValue(), metalist),
						isMidSort);
			} else {
				// 下限なし : 前の項目の範囲内に限定する
				indexConditionRange = new Condition(compositeItem,
						Condition.GREATER_THAN_OR_EQUAL, prefix);
			}

		} else {
			// その他の演算子は複合インデックス対象外
			return null;
		}

		// 2番目以降の条件にソートが指定されていればエラー
		for (Condition condition : restConditions) {
			if (Condition.ASC.equals(condition.getEquations())) {
				throw new IllegalParameterException("You can not specify sorting for the second and subsequent conditions.");
			}
		}

		Meta compositeMeta = getMeta(metalist, compositeItem);
		if (compositeMeta == null) {
			compositeMeta = new Meta();
			compositeMeta.name = compositeItem;
			compositeMeta.level = -1;
			compositeMeta.type = META_TYPE_STRING;
		}
		return new EditedCondition(parentUri, false, indexCondition,
				indexConditionRange, compositeMeta,
				restConditions.toArray(new Condition[0]), null,
				distkeyItem, distkeyValue);
	}

	/**
	 * 複合インデックスの範囲条件を生成する.
	 * <p>
	 * 途中の項目の範囲は、後ろに区切り文字と項目が続くため以下のように変換する。
	 * <ul>
	 *   <li>gt v → ge v\u0003 (v\u0002…を含まない)</li>
	 *   <li>ge v → ge v</li>
	 *   <li>lt v → lt v (v\u0002…は終了条件の前方一致で除外される)</li>
	 *   <li>le v → le v\u0003 (v\u0002…を含む)</li>
	 * </ul>
	 * </p>
	 * @param compositeItem 複合インデックス項目名
	 * @param operation 演算子
	 * @param prefix 前の項目の値 (区切り文字付き)
	 * @param value 対象項目のインデックス値
	 * @param isMidSort 途中の項目の場合true
	 * @return 範囲条件
	 */
	private static Condition createCompositeRangeCondition(String compositeItem,
			String operation, String prefix, String value, boolean isMidSort) {
		if (isMidSort) {
			if (Condition.GREATER_THAN.equals(operation)) {
				return new Condition(compositeItem, Condition.GREATER_THAN_OR_EQUAL,
						prefix + value + COMPOSITE_VALUE_SEPARATOR_END);
			} else if (Condition.LESS_THAN_OR_EQUAL.equals(operation)) {
				return new Condition(compositeItem, Condition.LESS_THAN_OR_EQUAL,
						prefix + value + COMPOSITE_VALUE_SEPARATOR_END);
			}
		}
		return new Condition(compositeItem, operation, prefix + value);
	}

	/**
	 * 範囲指定の追加条件を抽出し、リストから除去する.
	 * @param conditions 条件リスト
	 * @param prop 項目名
	 * @param operation1 演算子1
	 * @param operation2 演算子2
	 * @return 範囲指定の追加条件。なければnull。
	 */
	private static Condition removeRangeCondition(List<Condition> conditions, String prop,
			String operation1, String operation2) {
		Iterator<Condition> it = conditions.iterator();
		while (it.hasNext()) {
			Condition condition = it.next();
			if (prop.equals(condition.getProp()) &&
					(operation1.equals(condition.getEquations()) ||
					 operation2.equals(condition.getEquations()))) {
				it.remove();
				return condition;
			}
		}
		return null;
	}

	/**
	 * 複合インデックスの前方一致範囲の終端値を取得.
	 * @param prefix 先頭項目の値 (末尾が区切り文字)
	 * @return 前方一致範囲の終端値
	 */
	private static String getCompositePrefixEnd(String prefix) {
		return prefix.substring(0, prefix.length() - COMPOSITE_VALUE_SEPARATOR.length()) +
				COMPOSITE_VALUE_SEPARATOR_END;
	}

	/**
	 * 複合インデックス項目かどうか.
	 * @param name 項目名
	 * @return 複合インデックス項目の場合true
	 */
	public static boolean isCompositeIndexItem(String name) {
		return name != null && name.indexOf(COMPOSITE_INDEX_DELIMITER) > 0;
	}

	/**
	 * 複合インデックス項目名を構成項目に分割する.
	 * @param name 複合インデックス項目名
	 * @return 構成項目
	 */
	public static String[] getCompositeIndexParts(String name) {
		return name.split(COMPOSITE_INDEX_DELIMITER_REGEX);
	}

	/**
	 * 指定された親キーで使用可能な複合インデックス項目を取得.
	 * 項目数の多い順に返す。
	 * @param parentUri 親キー
	 * @param templateIndexMap インデックス情報
	 * @param unavailableIndexItems 作成中のインデックス
	 * @return 複合インデックス項目リスト
	 */
	public static List<String> getCompositeIndexItems(String parentUri,
			Map<String, Pattern> templateIndexMap, Set<String> unavailableIndexItems) {
		List<String> items = new ArrayList<>();
		if (templateIndexMap == null) {
			return items;
		}
		for (Map.Entry<String, Pattern> mapEntry : templateIndexMap.entrySet()) {
			String item = mapEntry.getKey();
			if (!isCompositeIndexItem(item)) {
				continue;
			}
			if (isUnavailableIndexItem(parentUri, item, unavailableIndexItems)) {
				continue;
			}
			Matcher matcher = mapEntry.getValue().matcher(parentUri);
			if (matcher.matches()) {
				items.add(item);
			}
		}
		items.sort((a, b) -> {
			int cmp = getCompositeIndexParts(b).length - getCompositeIndexParts(a).length;
			return cmp != 0 ? cmp : a.compareTo(b);
		});
		return items;
	}

	/**
	 * 複合インデックスの値を生成する.
	 * 各項目の値をインデックス用文字列に変換し、区切り文字で連結する。
	 * @param values 各項目の値 (項目順)
	 * @return 複合インデックスの値。いずれかの値がnullの場合はnull。
	 */
	public static String createCompositeIndexValue(Object[] values) {
		if (values == null || values.length == 0) {
			return null;
		}
		StringBuilder sb = new StringBuilder();
		for (int j = 0; j < values.length; j++) {
			Object value = values[j];
			if (value == null) {
				return null;
			}
			if (j > 0) {
				sb.append(COMPOSITE_VALUE_SEPARATOR);
			}
			sb.append(editIndexValue(value));
		}
		return sb.toString();
	}

	/**
	 * 作成中(building)のため使用できないインデックスかどうか.
	 * @param parentUri 親キー
	 * @param item 項目名
	 * @param unavailableIndexItems 作成中のインデックス ({親キー}#{項目名}) のセット
	 * @return 使用できない場合true
	 */
	public static boolean isUnavailableIndexItem(String parentUri, String item,
			Set<String> unavailableIndexItems) {
		if (unavailableIndexItems == null || unavailableIndexItems.isEmpty()) {
			return false;
		}
		return unavailableIndexItems.contains(getIndexStatusKey(parentUri, item));
	}

	/**
	 * インデックス状態管理のキーを取得.
	 * @param parentUri 親キー
	 * @param item 項目名
	 * @return {親キー}#{項目名}
	 */
	public static String getIndexStatusKey(String parentUri, String item) {
		return TaggingEntryUtil.removeLastSlash(parentUri) + UNAVAILABLE_ITEM_DELIMITER + item;
	}

	/**
	 * 条件がDISTKEYに当たるかどうか
	 * @param parentUri 親キー
	 * @param condition 条件
	 * @param templateDistkeyMap テンプレートのDISTKEY指定パターン
	 * @return 条件がDISTKEYに当たる場合true
	 */
	public static boolean isDistkeyCondition(String parentUri, Condition condition,
			Map<String, Pattern> templateDistkeyMap) {
		// DISTKEYはequal指定のみ
		if (!Condition.EQUAL.equals(condition.getEquations())) {
			return false;
		}
		// テンプレートに条件項目がDISTKEY指定されていること
		String item = condition.getProp();
		if (templateDistkeyMap == null || !templateDistkeyMap.containsKey(item)) {
			return false;
		}
		// テンプレートのDISTKEY指定のキーパターンが一致すること
		Pattern pattern = templateDistkeyMap.get(item);
		Matcher matcher = pattern.matcher(parentUri);
		return matcher.matches();
	}

	/**
	 * 指定されたキーのDISTKEY項目を取得.
	 * @param parentUri 親キー
	 * @param templateDistkeyMap テンプレートのDISTKEY指定パターン
	 * @return キーがDISTKEYに当たる場合true
	 */
	public static List<String> getDistkeyItems(String parentUri, Map<String, Pattern> templateDistkeyMap) {
		List<String> items = new ArrayList<>();
		for (Map.Entry<String, Pattern> mapEntry : templateDistkeyMap.entrySet()) {
			Pattern pattern = mapEntry.getValue();
			Matcher matcher = pattern.matcher(parentUri);
			if (matcher.matches()) {
				items.add(mapEntry.getKey());
			}
		}
		return items;
	}

	/**
	 * インデックスの値編集
	 * @param name 項目名
	 * @param valStr 値
	 * @param metalist 型情報リスト
	 * @return 編集した文字列
	 */
	private static String editIndexValue(String name, String valStr, List<Meta> metalist) {
		Meta meta = getMeta(metalist, name);
		Object obj = convertIndexValueByType(valStr, meta);
		return editIndexValue(obj);
	}

	/**
	 * インデックスの値編集
	 * @param obj 値
	 * @return 編集した文字列
	 */
	public static String editIndexValue(Object obj) {
		if (obj == null) {
			return "";
		}
		if (obj instanceof Long ||
				obj instanceof Integer ||
				obj instanceof Short ||
				obj instanceof Float ||
				obj instanceof Double) {
			return EntryUtil.editNumberIndexValue((Number)obj);
		} else if (obj instanceof Date) {
			SimpleDateFormat format = new SimpleDateFormat(INDEX_DATE_FORMAT);
			return format.format((Date)obj);
		} else if (obj instanceof Boolean) {
			return convertIndexValueByBoolean(obj.toString());
		} else {
			return obj.toString();
		}
	}

	/**
	 * 文字列で指定された値を、テンプレートの型に変換する。
	 * @param condition 条件
	 * @param meta 条件項目の型情報
	 * @return 型を変換した値
	 */
	public static Object convertIndexValueByType(Condition condition, Meta meta) {
		if (condition != null && !StringUtils.isBlank(condition.getValue()) && meta != null) {
			String valStr = condition.getValue();
			return convertIndexValueByType(valStr, meta);
			/*
			try {
				String valStr = condition.getValue();
				if (FeedTemplateConst.META_TYPE_LONG.equals(meta.type)) {
					return Long.parseLong(valStr);
				} else if (FeedTemplateConst.META_TYPE_INTEGER.equals(meta.type)) {
					return Integer.parseInt(valStr);
				} else if (FeedTemplateConst.META_TYPE_DOUBLE.equals(meta.type)) {
					return Double.parseDouble(valStr);
				} else if (FeedTemplateConst.META_TYPE_FLOAT.equals(meta.type)) {
					return Float.parseFloat(valStr);
				} else if (FeedTemplateConst.META_TYPE_DATE.equals(meta.type)) {
					try {
						return DateUtil.getDate(valStr);
					} catch (ParseException e) {
						throw new IllegalParameterException(e.getMessage());
					}
				} else if (FeedTemplateConst.META_TYPE_BOOLEAN.equals(meta.type)) {
					return convertIndexValueByBoolean(valStr);
				} else {
					return valStr;
				}
			} catch (NumberFormatException e) {
				throw new IllegalParameterException("Number format is invalid. " + e.getMessage(), e);
			}
			*/
		}
		return null;
	}

	/**
	 * 文字列で指定された値を、テンプレートの型に変換する。
	 * @param valStr 条件値文字列
	 * @param meta 条件項目の型情報
	 * @return 型を変換した値
	 */
	public static Object convertIndexValueByType(String valStr, Meta meta) {
		//if (condition != null && !StringUtils.isBlank(condition.getValue()) && meta != null) {
		if (!StringUtils.isBlank(valStr)) {
			try {
				//String valStr = condition.getValue();
				if (FeedTemplateConst.META_TYPE_LONG.equals(meta.type)) {
					return Long.parseLong(valStr);
				} else if (FeedTemplateConst.META_TYPE_INTEGER.equals(meta.type)) {
					return Integer.parseInt(valStr);
				} else if (FeedTemplateConst.META_TYPE_DOUBLE.equals(meta.type)) {
					return Double.parseDouble(valStr);
				} else if (FeedTemplateConst.META_TYPE_FLOAT.equals(meta.type)) {
					return Float.parseFloat(valStr);
				} else if (FeedTemplateConst.META_TYPE_DATE.equals(meta.type)) {
					try {
						return DateUtil.getDate(valStr);
					} catch (ParseException e) {
						throw new IllegalParameterException(e.getMessage());
					}
				} else if (FeedTemplateConst.META_TYPE_BOOLEAN.equals(meta.type)) {
					return convertIndexValueByBoolean(valStr);
				} else {
					return valStr;
				}
			} catch (NumberFormatException e) {
				throw new IllegalParameterException("Number format is invalid. " + e.getMessage(), e);
			}
		}
		return null;
	}

	/**
	 * boolean値をインデックス値に変換する.
	 * @param bVal true or false
	 * @return trueの場合0、falseの場合1
	 */
	private static String convertIndexValueByBoolean(String bVal) {
		if ("true".equals(bVal)) {
			return "0";
		} else {
			return "1";
		}
	}

	/**
	 * インデックスの終了条件を取得
	 * @param str インデックスの開始条件
	 * @return インデックスの終了条件
	 */
	public static String getEndKeyStr(String str) {
		return StringUtils.null2blank(str) + Constants.END_STRING;
	}

	/**
	 * metalistから指定された項目のmeta情報を取得.
	 * @param metalist metalist
	 * @param name 項目名
	 * @return 項目のmeta情報
	 */
	private static Meta getMeta(List<Meta> metalist, String name) {
		for (Meta meta : metalist) {
			if (name.equals(meta.name)) {
				return meta;
			}
		}
		return null;
	}

}
