package jp.reflexworks.taggingservice.blogic;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

import jp.reflexworks.atom.entry.Category;
import jp.reflexworks.atom.entry.EntryBase;
import jp.reflexworks.atom.entry.Link;
import jp.reflexworks.taggingservice.env.TaggingEnvUtil;
import jp.reflexworks.taggingservice.exception.NoExistingEntryException;
import jp.reflexworks.taggingservice.exception.TaggingException;
import jp.reflexworks.taggingservice.sys.SystemContext;
import jp.reflexworks.taggingservice.util.Constants.OperationType;
import jp.reflexworks.taggingservice.util.TaggingEntryUtil;

/**
 * BDBQの配送待ち記録(アウトボックス).
 * <p>
 * BDBの更新と同じトランザクションで「まだBigQueryに送っていない」という記録を登録し、
 * BigQueryへの登録が成功したら記録を削除する。
 * 残った記録は定期チェック(BigQueryBlogic#checkRetryBdbq)が再送する。
 * </p>
 * 記録の形式
 * <ul>
 *   <li>キー: /_bdbq/{UUID}</li>
 *   <li>link : _$relにvia、_$hrefにキー、_$typeに登録/削除区分</li>
 *   <li>category : _$schemeにスキーマ第一階層名、_$labelにテーブル名</li>
 * </ul>
 * 一括更新では複数スレッドから使用されるため、スレッドセーフとする。
 */
public class BdbqOutbox {

	/** エンティティの第一階層と異なる名前をテーブル名にする場合に指定 */
	private final Map<String, String> tableNames;
	/** BDBに確定した記録のキー */
	private final ConcurrentLinkedQueue<String> committedUris = new ConcurrentLinkedQueue<>();
	/** BDBの削除日時。キー:削除したEntryのキー、値:削除日時 */
	private final Map<String, String> deletedTimes = new ConcurrentHashMap<>();

	/**
	 * コンストラクタ
	 * @param tableNames エンティティの第一階層と異なる名前をテーブル名にする場合に指定
	 */
	public BdbqOutbox(Map<String, String> tableNames) {
		this.tableNames = tableNames;
	}

	/**
	 * 更新するEntryから記録を生成.
	 * 呼び出すたびに異なるキーとなる。
	 * @param entries 更新Entryリスト。キーは採番済みであること。
	 * @param flgs 処理区分リスト。添字はEntryリストに紐づく。
	 * @param serviceName サービス名
	 * @return 記録
	 */
	public EntryBase createEntry(List<EntryBase> entries, List<OperationType> flgs,
			String serviceName) {
		List<String> insertUris = new ArrayList<>();
		List<String> deleteUris = new ArrayList<>();
		for (int i = 0; i < entries.size(); i++) {
			String uri = entries.get(i).getMyUri();
			if (flgs.get(i) == OperationType.DELETE) {
				deleteUris.add(uri);
			} else {
				insertUris.add(uri);
			}
		}
		return editEntry(TaggingEntryUtil.createEntry(serviceName), insertUris, deleteUris,
				tableNames);
	}

	/**
	 * 記録の内容を設定.
	 * @param entry 設定対象のEntry
	 * @param insertUris 登録・更新したキー
	 * @param deleteUris 削除したキー
	 * @param tableNames エンティティの第一階層と異なる名前をテーブル名にする場合に指定
	 * @return 引数のEntry
	 */
	static EntryBase editEntry(EntryBase entry, List<String> insertUris,
			List<String> deleteUris, Map<String, String> tableNames) {
		entry.link = new ArrayList<>();
		addLinks(entry.link, insertUris, BigQueryBdbqConst.TYPE_INSERT);
		addLinks(entry.link, deleteUris, BigQueryBdbqConst.TYPE_DELETE);
		if (tableNames != null && !tableNames.isEmpty()) {
			entry.category = new ArrayList<>();
			for (Map.Entry<String, String> mapEntry : tableNames.entrySet()) {
				Category category = new Category();
				category._$scheme = mapEntry.getKey();
				category._$label = mapEntry.getValue();
				entry.category.add(category);
			}
		}
		entry.setMyUri(BigQueryBdbqConst.URI_BDBQ + "/" + UUID.randomUUID());
		return entry;
	}

	/**
	 * キーをlinkに追加.
	 * @param links linkリスト
	 * @param uris キーリスト
	 * @param type 登録/削除区分
	 */
	private static void addLinks(List<Link> links, List<String> uris, String type) {
		if (uris == null) {
			return;
		}
		for (String uri : uris) {
			Link link = new Link();
			link._$rel = Link.REL_VIA;
			link._$href = uri;
			link._$type = type;
			links.add(link);
		}
	}

	/**
	 * BDBに確定した記録を追加.
	 * @param entry 確定した記録
	 */
	public void addCommitted(EntryBase entry) {
		committedUris.add(entry.getMyUri());
		deletedTimes.putAll(getDeletedTimes(entry));
	}

	/**
	 * BDBに確定した記録のキーを取得.
	 * @return 記録のキーリスト
	 */
	public List<String> getCommittedUris() {
		return new ArrayList<>(committedUris);
	}

	/**
	 * BDBの削除日時を取得.
	 * @return BDBの削除日時。キー:削除したEntryのキー、値:削除日時
	 */
	public Map<String, String> getDeletedTimes() {
		return new HashMap<>(deletedTimes);
	}

	/**
	 * 記録からBDBの削除日時を取得.
	 * 削除後のEntryからは削除日時を取得できないため、同じトランザクションで登録した記録の更新日時を使用する。
	 * @param entry 記録
	 * @return BDBの削除日時。キー:削除したEntryのキー、値:削除日時
	 */
	static Map<String, String> getDeletedTimes(EntryBase entry) {
		Map<String, String> times = new HashMap<>();
		if (entry.updated != null && entry.link != null) {
			for (Link link : entry.link) {
				if (Link.REL_VIA.equals(link._$rel) &&
						BigQueryBdbqConst.TYPE_DELETE.equals(link._$type)) {
					times.put(link._$href, entry.updated);
				}
			}
		}
		return times;
	}

	/**
	 * 記録を削除.
	 * 他の処理で削除済みの記録は無視する。
	 * @param uris 記録のキーリスト
	 * @param systemContext SystemContext
	 */
	static void deleteEntries(List<String> uris, SystemContext systemContext)
	throws IOException, TaggingException {
		int limit = Math.max(TaggingEnvUtil.getUpdateEntryNumberLimit(), 1);
		for (int i = 0; i < uris.size(); i += limit) {
			List<String> chunkUris = new ArrayList<>(
					uris.subList(i, Math.min(i + limit, uris.size())));
			try {
				systemContext.delete(chunkUris);
			} catch (NoExistingEntryException e) {
				// 一括処理では1件の削除済みで他のキーも削除されないため、1件ずつ削除する。
				if (chunkUris.size() > 1) {
					for (String uri : chunkUris) {
						try {
							systemContext.delete(uri);
						} catch (NoExistingEntryException ue) {
							// 削除済みのため何もしない。
						}
					}
				}
			}
		}
	}

}
