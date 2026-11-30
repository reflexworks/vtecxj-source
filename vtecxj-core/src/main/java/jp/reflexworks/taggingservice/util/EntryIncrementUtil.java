package jp.reflexworks.taggingservice.util;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jp.reflexworks.atom.entry.EntryBase;
import jp.reflexworks.atom.mapper.FeedTemplateMapper;
import jp.reflexworks.atom.mapper.FeedTemplateMapper.Meta;
import jp.reflexworks.taggingservice.api.RequestType;
import jp.reflexworks.taggingservice.exception.IllegalParameterException;
import jp.sourceforge.reflex.util.FieldMapper;
import jp.sourceforge.reflex.util.StringUtils;

/**
 * idに「?_increment」を指定したEntryの加算処理.
 * <p>
 * 加算Entryでは、値が指定された数値項目(Integer/Long)を「差分」として扱い、
 * 排他中に取得した現在値に加算した値(確定値)に置き換える。
 * 確定値は通常の更新と同じくテンプレートの検証({min~max}など)を受ける。
 * </p>
 * <ul>
 *   <li>加算対象はInteger、Longの項目のみ。</li>
 *   <li>加算Entryには、数値項目以外の値を指定できない(id、link、および登録日時等のサーバ設定項目を除く)。</li>
 *   <li>配列(List)の中の項目は加算できない。</li>
 *   <li>現在のEntryが存在しない場合、または現在値がnullの場合は0として加算する。</li>
 * </ul>
 */
public final class EntryIncrementUtil {

	/** 加算Entryで値の有無を問わない項目(先頭の項目名) */
	private static final Set<String> IGNORED_ROOTS = new HashSet<>();
	static {
		IGNORED_ROOTS.add("id");
		IGNORED_ROOTS.add("link");
		IGNORED_ROOTS.add("author");
		IGNORED_ROOTS.add("published");
		IGNORED_ROOTS.add("updated");
	}

	/** 配列の中に値があることを表す値 */
	private static final Object IN_LIST = new Object();

	private EntryIncrementUtil() {
	}

	/**
	 * idに「?_increment」が指定されているかどうか.
	 * @param entry Entry
	 * @return 加算Entryの場合true
	 */
	public static boolean isIncrement(EntryBase entry) {
		if (entry == null) {
			return false;
		}
		return RequestType.PARAM_INCREMENT.equals(TaggingEntryUtil.getParamById(entry.id));
	}

	/**
	 * 加算Entryの入力チェック.
	 * 更新処理の前(排他取得前)に呼び出す。
	 * @param entry 加算Entry
	 * @param mapper FeedTemplateMapper
	 * @throws IllegalParameterException 入力エラー
	 */
	public static void checkIncrementEntry(EntryBase entry, FeedTemplateMapper mapper) {
		String myUri = entry.getMyUri();
		if (StringUtils.isBlank(myUri) || myUri.endsWith(Constants.URI_NUMBERING)) {
			throw new IllegalParameterException(
					"The key (link rel=\"self\") is required for " +
					RequestType.PARAM_INCREMENT + ".");
		}
		boolean hasTarget = false;
		for (Meta meta : getLeafMetas(mapper)) {
			Object value = getValue(entry, meta.name);
			if (value == null) {
				continue;
			}
			if (value == IN_LIST) {
				throw new IllegalParameterException(
						"Items in an array cannot be specified with " +
						RequestType.PARAM_INCREMENT + ". " + meta.name);
			}
			if (!isIncrementType(meta)) {
				throw new IllegalParameterException(
						"Only Integer or Long items can be specified with " +
						RequestType.PARAM_INCREMENT + ". " + meta.name);
			}
			hasTarget = true;
		}
		if (!hasTarget) {
			throw new IllegalParameterException(
					"No item to increment is specified. " + myUri);
		}
	}

	/**
	 * 加算Entryの差分を確定値に置き換える.
	 * 排他取得後、テンプレートの検証(validate)の前に呼び出す。
	 * <p>
	 * 更新時のマージ(TaggingEntryUtil.mergeUpdateEntry)は最上位の項目単位で置き換えるため、
	 * 差分を含む最上位の項目(例: stock)は現在のEntryの複製で置き換えてから確定値を書き込む。
	 * これにより、差分で指定していない項目(例: stock.item_code)は現在値のまま残る。
	 * </p>
	 * @param currentEntry 排他中に取得した現在のEntry。存在しない場合はnull。変更しない。
	 * @param entry 加算Entry (差分が指定されている)。確定値に書き換えられる。
	 * @param mapper FeedTemplateMapper
	 * @throws IllegalParameterException 桁あふれ等の入力エラー
	 */
	public static void apply(EntryBase currentEntry, EntryBase entry, FeedTemplateMapper mapper) {
		// 1. 差分を読み取る (最上位項目を置き換える前に行う)
		Map<String, Meta> targetMetas = new LinkedHashMap<>();
		Map<String, Number> deltas = new LinkedHashMap<>();
		for (Meta meta : getLeafMetas(mapper)) {
			if (!isIncrementType(meta)) {
				continue;
			}
			Object delta = getValue(entry, meta.name);
			if (delta == null) {
				continue;
			}
			if (delta == IN_LIST) {
				throw new IllegalParameterException(
						"Items in an array cannot be specified with " +
						RequestType.PARAM_INCREMENT + ". " + meta.name);
			}
			targetMetas.put(meta.name, meta);
			deltas.put(meta.name, (Number)delta);
		}

		// 2. 更新時: 差分を含む最上位の項目を、現在のEntryの複製で置き換える
		if (currentEntry != null) {
			Set<String> roots = new LinkedHashSet<>();
			for (String name : deltas.keySet()) {
				int idx = name.indexOf(".");
				if (idx > -1) {
					roots.add(name.substring(0, idx));
				}
			}
			FieldMapper fieldMapper = new FieldMapper(true);
			for (String root : roots) {
				Field field = getField(entry.getClass(), root);
				if (field == null) {
					continue;
				}
				try {
					Object currentRoot = field.get(currentEntry);
					if (currentRoot != null) {
						// 現在のEntryを変更しないよう複製する
						field.set(entry, fieldMapper.clone(currentRoot));
					}
				} catch (IllegalAccessException e) {
					throw new IllegalStateException(e);
				}
			}
		}

		// 3. 現在値に差分を加算した確定値を書き込む
		for (Map.Entry<String, Number> mapEntry : deltas.entrySet()) {
			String name = mapEntry.getKey();
			Meta meta = targetMetas.get(name);
			long current = 0;
			if (currentEntry != null) {
				Object currentValue = getValue(currentEntry, name);
				if (currentValue instanceof Number) {
					current = ((Number)currentValue).longValue();
				}
			}
			long next;
			try {
				next = Math.addExact(current, mapEntry.getValue().longValue());
			} catch (ArithmeticException e) {
				throw new IllegalParameterException("Overflow occurred in increment. " + name);
			}
			Object nextValue;
			if ("Integer".equals(meta.type)) {
				if (next > Integer.MAX_VALUE || next < Integer.MIN_VALUE) {
					throw new IllegalParameterException("Overflow occurred in increment. " + name);
				}
				nextValue = Integer.valueOf((int)next);
			} else {
				nextValue = Long.valueOf(next);
			}
			setValue(entry, name, nextValue);
		}
	}

	/**
	 * 加算対象の型かどうか.
	 * @param meta Meta
	 * @return Integer または Long の場合true
	 */
	private static boolean isIncrementType(Meta meta) {
		return "Integer".equals(meta.type) || "Long".equals(meta.type);
	}

	/**
	 * 値を保持する項目(子要素を持たない項目)のMetaを返す.
	 * id、link、author、published、updated 配下は除く。
	 * @param mapper FeedTemplateMapper
	 * @return Metaリスト
	 */
	private static List<Meta> getLeafMetas(FeedTemplateMapper mapper) {
		List<Meta> metas = new ArrayList<>();
		Set<String> names = new HashSet<>();
		for (Meta meta : mapper.getMetalist()) {
			if (StringUtils.isBlank(meta.name) || meta.type == null) {
				continue;
			}
			// 全文検索のOR指定などで追加された項目(level < 0)は対象外。
			// 同じ項目を二重に加算しないよう、項目名の重複も除く。
			if (meta.level < 0 || !names.add(meta.name)) {
				continue;
			}
			String root = meta.name;
			int idx = root.indexOf(".");
			if (idx > -1) {
				root = root.substring(0, idx);
			}
			if (IGNORED_ROOTS.contains(root)) {
				continue;
			}
			if (meta.isArray || meta.isMap || meta.hasChild()) {
				continue;
			}
			metas.add(meta);
		}
		return metas;
	}

	/**
	 * 階層付きの項目名で値を取得する.
	 * @param entry Entry
	 * @param name 項目名 (例: stock.allocation_number)
	 * @return 値。途中の項目がnullの場合null。途中に空でない配列がある場合IN_LIST。
	 */
	private static Object getValue(EntryBase entry, String name) {
		Object obj = entry;
		for (String part : name.split("\\.")) {
			if (obj == null) {
				return null;
			}
			if (obj instanceof Collection) {
				return ((Collection<?>)obj).isEmpty() ? null : IN_LIST;
			}
			Field field = getField(obj.getClass(), part);
			if (field == null) {
				return null;
			}
			try {
				obj = field.get(obj);
			} catch (IllegalAccessException e) {
				throw new IllegalStateException(e);
			}
		}
		if (obj instanceof Collection) {
			return ((Collection<?>)obj).isEmpty() ? null : IN_LIST;
		}
		return obj;
	}

	/**
	 * 階層付きの項目名で値を設定する.
	 * 途中の項目がnullの場合は生成する。
	 * @param entry Entry
	 * @param name 項目名 (例: stock.allocation_number)
	 * @param value 値
	 */
	private static void setValue(EntryBase entry, String name, Object value) {
		String[] parts = name.split("\\.");
		Object obj = entry;
		for (int i = 0; i < parts.length - 1; i++) {
			Field field = getField(obj.getClass(), parts[i]);
			if (field == null) {
				throw new IllegalStateException("Item is not found. " + name);
			}
			try {
				Object child = field.get(obj);
				if (child == null) {
					child = field.getType().getDeclaredConstructor().newInstance();
					field.set(obj, child);
				}
				obj = child;
			} catch (ReflectiveOperationException e) {
				throw new IllegalStateException(e);
			}
		}
		Field field = getField(obj.getClass(), parts[parts.length - 1]);
		if (field == null) {
			throw new IllegalStateException("Item is not found. " + name);
		}
		try {
			field.set(obj, value);
		} catch (IllegalAccessException e) {
			throw new IllegalStateException(e);
		}
	}

	/**
	 * publicフィールドを取得する.
	 * テンプレートの「$」で始まる属性は「_$」で始まるフィールド名になる。
	 * @param cls クラス
	 * @param part 項目名
	 * @return フィールド。存在しない場合null
	 */
	private static Field getField(Class<?> cls, String part) {
		String fieldName = part.startsWith("$") ? "_" + part : part;
		try {
			return cls.getField(fieldName);
		} catch (NoSuchFieldException e) {
			return null;
		}
	}

}
