package jp.reflexworks.taggingservice.index;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jp.reflexworks.atom.entry.EntryBase;
import jp.reflexworks.taggingservice.exception.EntryDuplicatedException;
import jp.reflexworks.taggingservice.exception.OptimisticLockingException;
import jp.reflexworks.taggingservice.exception.TaggingException;
import jp.reflexworks.taggingservice.model.UpdatedInfo;
import jp.reflexworks.taggingservice.util.Constants.OperationType;
import jp.reflexworks.taggingservice.util.TaggingEntryUtil;
import jp.sourceforge.reflex.util.StringUtils;

/**
 * Entry本体の、上書きしない登録.
 * <p>
 * 同じIDの本体が既に存在する場合は、リビジョンを進めて登録し直す。
 * 同時に更新した他のリクエストの本体や、確定しなかった更新の本体が残っていることがあるため。
 * </p>
 */
class EntryAbsentPutter {

	/** 登録し直す上限回数 */
	static final int RETRY_LIMIT = 10;

	/**
	 * リクエスト先.
	 */
	interface Source {
		/**
		 * Entry本体を登録する.
		 * 既に存在するEntryは上書きしない。
		 * @param entries Entryリスト
		 * @return 既に存在したため登録しなかったEntryのID
		 */
		Set<String> putIfAbsent(List<EntryBase> entries) throws IOException, TaggingException;

		/**
		 * ManifestからIDを取得.
		 * @param uris キーリスト
		 * @return キーに対応するID。存在しないキーは値がnullか、キーを含まない。
		 */
		Map<String, String> getIds(List<String> uris) throws IOException, TaggingException;
	}

	/** ロガー. */
	private Logger logger = LoggerFactory.getLogger(this.getClass());

	/** リクエスト先 */
	private final Source source;

	/**
	 * コンストラクタ.
	 * @param source リクエスト先
	 */
	EntryAbsentPutter(Source source) {
		this.source = source;
	}

	/**
	 * Entry本体を登録する.
	 * リビジョンを進めた場合は、更新後EntryのIDを書き換える。
	 * @param updatedInfos 更新情報リスト。削除は対象外とする。
	 * @throws EntryDuplicatedException 登録で、他の登録が先に確定した場合
	 * @throws OptimisticLockingException 更新で、他の更新が先に確定した場合。または上限回数を超えた場合
	 */
	void put(List<UpdatedInfo> updatedInfos) throws IOException, TaggingException {
		List<UpdatedInfo> targets = new ArrayList<>();
		for (UpdatedInfo updatedInfo : updatedInfos) {
			if (updatedInfo.getFlg() != OperationType.DELETE) {
				targets.add(updatedInfo);
			}
		}

		List<String> putIds = new ArrayList<>();
		boolean isFinished = false;
		try {
			// リビジョンを進める幅。1ずつ進めると、使われない本体が続けて残っている場合に
			// 上限回数を超え、そのキーを更新できなくなるため、倍にしていく。
			int step = 1;
			for (int r = 0; !targets.isEmpty(); r++) {
				List<EntryBase> entries = new ArrayList<>();
				for (UpdatedInfo target : targets) {
					entries.add(target.getUpdEntry());
				}
				Set<String> existIds = source.putIfAbsent(entries);

				List<UpdatedInfo> existTargets = new ArrayList<>();
				for (UpdatedInfo target : targets) {
					String id = target.getUpdEntry().id;
					if (existIds.contains(id)) {
						existTargets.add(target);
					} else {
						putIds.add(id);
					}
				}
				targets = existTargets;
				if (targets.isEmpty()) {
					break;
				}
				if (r >= RETRY_LIMIT) {
					throw new OptimisticLockingException(OptimisticLockingException.MSG_PREFIX +
							TaggingEntryUtil.getUriById(targets.get(0).getUpdEntry().id));
				}

				// 他の更新が確定していれば、登録し直さない。
				checkCurrentIds(targets);

				for (UpdatedInfo target : targets) {
					EntryBase entry = target.getUpdEntry();
					String existId = entry.id;
					entry.id = TaggingEntryUtil.createId(TaggingEntryUtil.getUriById(existId),
							TaggingEntryUtil.getRevisionById(existId) + step);
					if (logger.isInfoEnabled()) {
						logger.info("[put] The entry already exists. id=" + existId +
								" new id=" + entry.id);
					}
				}
				step *= 2;
			}
			isFinished = true;

		} finally {
			if (!isFinished && !putIds.isEmpty()) {
				logger.info("[put] Unused entries remain. ids=" + putIds);
			}
		}
	}

	/**
	 * 他の更新が確定していないことを確認する.
	 * @param targets 確認対象
	 */
	private void checkCurrentIds(List<UpdatedInfo> targets)
	throws IOException, TaggingException {
		List<String> uris = new ArrayList<>();
		for (UpdatedInfo target : targets) {
			uris.add(TaggingEntryUtil.getUriById(target.getUpdEntry().id));
		}
		Map<String, String> currentIds = source.getIds(uris);
		for (int i = 0; i < targets.size(); i++) {
			UpdatedInfo target = targets.get(i);
			String uri = uris.get(i);
			String currentId = currentIds.get(uri);
			if (target.getFlg() == OperationType.INSERT) {
				if (!StringUtils.isBlank(currentId)) {
					throw new EntryDuplicatedException(
							EntryDuplicatedException.MESSAGE + " " + uri);
				}
			} else if (!target.getPrevEntry().id.equals(currentId)) {
				throw new OptimisticLockingException(
						OptimisticLockingException.MSG_PREFIX + uri);
			}
		}
	}

}
