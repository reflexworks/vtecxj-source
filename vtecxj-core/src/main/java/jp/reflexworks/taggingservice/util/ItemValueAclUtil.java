package jp.reflexworks.taggingservice.util;

import java.util.Collection;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jp.reflexworks.atom.entry.Contributor;
import jp.reflexworks.atom.entry.EntryBase;
import jp.reflexworks.taggingservice.blogic.AclConst;

/**
 * 項目値によるACL ユーティリティ.
 * <p>
 * contributor の ACL 対象に ${項目名} を指定すると、対象エントリーの項目値に置き換えて判定する。
 * <pre>
 *   urn:vte.cx:acl:/_group/store_${deal.store_code},CRUD
 * </pre>
 * 上記の場合、deal.store_code が S001 のエントリーは /_group/store_S001 のメンバーが認可される。
 * </p>
 */
public final class ItemValueAclUtil {

	/** 項目値指定の開始文字列 */
	public static final String ITEM_VALUE_START = "${";
	/** 項目値指定のパターン */
	private static final Pattern PATTERN_ITEM_VALUE = Pattern.compile("\\$\\{([^}]+)\\}");
	/** 置き換え可能な値のパターン (グループ名に使用できない文字・ワイルドカードを含まないこと) */
	private static final Pattern PATTERN_VALID_VALUE = Pattern.compile("[^/,*\\s${}]+");

	/**
	 * コンストラクタ.
	 */
	private ItemValueAclUtil() {
	}

	/**
	 * 項目値によるACL指定かどうか.
	 * @param aclUser ACL対象
	 * @return 項目値によるACL指定の場合true
	 */
	public static boolean isItemValueAcl(String aclUser) {
		return aclUser != null && aclUser.indexOf(ITEM_VALUE_START) > -1;
	}

	/**
	 * EntryのACLに項目値によるACL指定が含まれるかどうか.
	 * @param entry Entry
	 * @return 項目値によるACL指定が含まれる場合true
	 */
	public static boolean hasItemValueAcl(EntryBase entry) {
		List<Contributor> acls = TaggingEntryUtil.getAcls(entry);
		if (acls == null) {
			return false;
		}
		for (Contributor acl : acls) {
			if (isItemValueAcl(acl.getUri())) {
				return true;
			}
		}
		return false;
	}

	/**
	 * ${項目名}をワイルドカードに置き換える. (値が不明な場合の判定用)
	 * @param aclUser ACL対象
	 * @return ${項目名}をワイルドカードに置き換えた文字列
	 */
	public static String toWildcard(String aclUser) {
		if (aclUser == null) {
			return null;
		}
		return PATTERN_ITEM_VALUE.matcher(aclUser).replaceAll(
				Matcher.quoteReplacement(AclConst.GROUP_WILDCARD));
	}

	/**
	 * ${項目名}をEntryの値に置き換える.
	 * @param aclUser ACL対象
	 * @param entry Entry
	 * @param fallbackEntry entryに値がない場合に参照するEntry (更新時の現在のEntry)。null可。
	 * @return 置き換えた文字列。値がない、または値が不正な場合はnull (認可しない)。
	 */
	public static String resolve(String aclUser, EntryBase entry, EntryBase fallbackEntry) {
		if (aclUser == null || entry == null) {
			return null;
		}
		Matcher matcher = PATTERN_ITEM_VALUE.matcher(aclUser);
		StringBuilder sb = new StringBuilder();
		while (matcher.find()) {
			String item = matcher.group(1).trim();
			String value = getValue(entry, item);
			if (value == null && fallbackEntry != null) {
				value = getValue(fallbackEntry, item);
			}
			if (value == null || !PATTERN_VALID_VALUE.matcher(value).matches()) {
				return null;
			}
			matcher.appendReplacement(sb, Matcher.quoteReplacement(value));
		}
		matcher.appendTail(sb);
		return sb.toString();
	}

	/**
	 * Entryから項目値を文字列で取得.
	 * @param entry Entry
	 * @param item 項目名
	 * @return 項目値。値がない、または複数の値がある場合はnull。
	 */
	private static String getValue(EntryBase entry, String item) {
		Object obj = null;
		try {
			obj = entry.getValue(item);
		} catch (RuntimeException e) {
			return null;
		}
		if (obj instanceof Collection) {
			Collection<?> collection = (Collection<?>)obj;
			if (collection.size() != 1) {
				return null;
			}
			obj = collection.iterator().next();
		}
		if (obj == null) {
			return null;
		}
		String value = obj.toString();
		if (value.isEmpty()) {
			return null;
		}
		return value;
	}

}
