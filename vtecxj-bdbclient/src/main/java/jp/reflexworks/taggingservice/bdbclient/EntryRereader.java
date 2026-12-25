package jp.reflexworks.taggingservice.bdbclient;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jp.reflexworks.atom.entry.EntryBase;
import jp.reflexworks.taggingservice.exception.TaggingException;
import jp.reflexworks.taggingservice.util.RetryUtil;
import jp.sourceforge.reflex.util.StringUtils;

/**
 * Entry本体の読み直し.
 * <p>
 * ManifestからIDを取得した直後に他の更新が確定すると、古いIDの本体は削除され、取得できないことがある。
 * この場合に、ManifestからIDを取得し直して本体を読み直す。
 * </p>
 * <ul>
 *   <li>IDが変わった場合、新しいIDの本体を待たずに読む。</li>
 *   <li>IDが無くなった場合、データなしとする。</li>
 *   <li>IDが同じ場合、一定時間待って読み直す。2回続けて同じIDで本体が無ければ、本体が失われたとみなす。</li>
 * </ul>
 */
class EntryRereader {

	/** 同じIDで本体が無い場合に、本体が失われたとみなす回数 */
	static final int SAME_ID_LIMIT = 2;

	/**
	 * 読み直しのデータ取得元.
	 */
	interface Source {
		/**
		 * ManifestからIDを取得.
		 * @param uris キーリスト
		 * @return キーに対応するID。存在しないキーは値がnullか、キーを含まない。
		 */
		Map<String, String> getIds(List<String> uris) throws IOException, TaggingException;

		/**
		 * Entry本体を取得.
		 * @param ids IDリスト
		 * @return IDに対応するEntry。存在しないIDは値がnullか、キーを含まない。
		 */
		Map<String, EntryBase> getEntries(List<String> ids) throws IOException, TaggingException;
	}

	/**
	 * 読み直し結果.
	 * いずれにも含まれないキーは、読み直しの間に削除されたもの(データなし)。
	 */
	static class Result {
		/** 取得できたEntry (キー:キー) */
		final Map<String, EntryBase> entries = new HashMap<>();
		/** 本体が失われたとみなしたキーとID */
		final Map<String, String> losts = new LinkedHashMap<>();
		/** 上限回数まで読み直しても本体を取得できなかったキー (データは存在する) */
		final Set<String> exceededs = new LinkedHashSet<>();
	}

	/** データ取得元 */
	private final Source source;
	/** 読み直しの上限回数 */
	private final int retryCount;
	/** IDが同じ場合に待つ時間(ミリ秒) */
	private final int waitMillis;

	/**
	 * コンストラクタ.
	 * @param source データ取得元
	 * @param retryCount 読み直しの上限回数
	 * @param waitMillis IDが同じ場合に待つ時間(ミリ秒)
	 */
	EntryRereader(Source source, int retryCount, int waitMillis) {
		this.source = source;
		this.retryCount = retryCount;
		this.waitMillis = waitMillis;
	}

	/**
	 * 本体が取得できなかったEntryを読み直す.
	 * @param missingIds 本体が取得できなかったキーと、そのときのID
	 * @return 読み直し結果
	 */
	Result reread(Map<String, String> missingIds) throws IOException, TaggingException {
		Result result = new Result();
		// 読み直し対象のキーと、最後に取得したID
		Map<String, String> targets = new LinkedHashMap<>(missingIds);
		// 続けて同じIDだった回数
		Map<String, Integer> sameCounts = new HashMap<>();

		for (int r = 0; r < retryCount && !targets.isEmpty(); r++) {
			Map<String, String> currentIds = source.getIds(new ArrayList<>(targets.keySet()));
			Iterator<Map.Entry<String, String>> it = targets.entrySet().iterator();
			while (it.hasNext()) {
				Map.Entry<String, String> target = it.next();
				String uri = target.getKey();
				String currentId = currentIds.get(uri);
				if (StringUtils.isBlank(currentId)) {
					// 削除された
					it.remove();
				} else if (currentId.equals(target.getValue())) {
					sameCounts.merge(uri, 1, Integer::sum);
				} else {
					target.setValue(currentId);
					sameCounts.remove(uri);
				}
			}
			if (targets.isEmpty()) {
				break;
			}

			Map<String, EntryBase> currentEntries = source.getEntries(
					new ArrayList<>(new LinkedHashSet<>(targets.values())));
			boolean isWait = false;
			it = targets.entrySet().iterator();
			while (it.hasNext()) {
				Map.Entry<String, String> target = it.next();
				String uri = target.getKey();
				EntryBase entry = currentEntries.get(target.getValue());
				int sameCount = sameCounts.getOrDefault(uri, 0);
				if (entry != null) {
					result.entries.put(uri, entry);
					it.remove();
				} else if (sameCount >= SAME_ID_LIMIT) {
					result.losts.put(uri, target.getValue());
					it.remove();
				} else if (sameCount > 0) {
					isWait = true;
				}
			}
			if (isWait && waitMillis > 0 && r + 1 < retryCount) {
				RetryUtil.sleep(waitMillis);
			}
		}

		result.exceededs.addAll(targets.keySet());
		return result;
	}

}
