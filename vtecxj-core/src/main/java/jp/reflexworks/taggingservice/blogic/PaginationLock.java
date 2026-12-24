package jp.reflexworks.taggingservice.blogic;

import java.io.IOException;
import java.util.Date;

import jp.reflexworks.taggingservice.exception.TaggingException;
import jp.reflexworks.taggingservice.util.RetryUtil;

/**
 * ページング処理ロック.
 * 値はロック取得時刻(ミリ秒)。ロック有効時間を過ぎたロックは無効とする。
 * (処理中にサーバが異常終了した場合に、ロックが残り続けないようにするため)
 */
class PaginationLock {

	/** ロック解除待ちの印の有効時間に加える余裕時間(ミリ秒) */
	static final long WAIT_MARGIN_MILLIS = 1000;

	/** データ格納先 */
	private final PaginationStore store;
	/** ロックキー */
	private final String lockKey;
	/** ロック解除待ちの印のキー */
	private final String waitKey;
	/** ロック有効時間(ミリ秒) */
	private final long expireMillis;

	/**
	 * コンストラクタ.
	 * @param store データ格納先
	 * @param lockKey ロックキー
	 * @param waitKey ロック解除待ちの印のキー
	 * @param expireMillis ロック有効時間(ミリ秒)
	 */
	PaginationLock(PaginationStore store, String lockKey, String waitKey, long expireMillis) {
		this.store = store;
		this.lockKey = lockKey;
		this.waitKey = waitKey;
		this.expireMillis = expireMillis;
	}

	/**
	 * ロックを取得. 他の処理がロック中の場合は待たない。
	 * @return ロックを取得できた場合true
	 */
	boolean tryLock()
	throws IOException, TaggingException {
		long now = new Date().getTime();
		Long lockTime = store.setLongIfAbsent(lockKey, now);
		if (lockTime != null) {
			if (isValid(lockTime, now)) {
				return false;
			}
			// ロック有効時間を過ぎているため、ロックを取得し直す。
			store.setLong(lockKey, now);
		}
		// setLongIfAbsentは、登録に失敗してから登録済みの値を読むまでの間にロックが解除されると、
		// 成功の場合と同じnullを返す。このため自分の値が登録されていることを確認する。
		Long current = store.getLong(lockKey);
		return current != null && current == now;
	}

	/**
	 * ロックを取得. 他の処理がロック中の場合は一定時間待つ。
	 * 待っている間は、ロック解除待ちの印を登録する。
	 * @param numRetries リトライ回数
	 * @param waitMillis リトライ時の待ち時間(ミリ秒)
	 * @return ロックを取得できた場合true
	 */
	boolean lockWithWait(int numRetries, int waitMillis)
	throws IOException, TaggingException {
		if (tryLock()) {
			return true;
		}
		try {
			for (int r = 0; r < numRetries; r++) {
				// 他の待機処理が印を削除する場合があるため、毎回登録する。
				store.setLong(waitKey, new Date().getTime());
				RetryUtil.sleep(waitMillis);
				if (tryLock()) {
					return true;
				}
			}
			return false;
		} finally {
			store.deleteLong(waitKey);
		}
	}

	/**
	 * 他の処理がロック中かどうか.
	 * @return 有効なロックが存在する場合true
	 */
	boolean isLocked()
	throws IOException, TaggingException {
		Long lockTime = store.getLong(lockKey);
		return lockTime != null && isValid(lockTime, new Date().getTime());
	}

	/**
	 * ロック解除を待っている処理があるかどうか.
	 * 待機処理が異常終了した場合に印が残り続けないよう、一定時間更新されていない印は無効とする。
	 * @param waitMillis リトライ時の待ち時間(ミリ秒)
	 * @return ロック解除を待っている処理がある場合true
	 */
	boolean isWaiting(int waitMillis)
	throws IOException, TaggingException {
		Long waitTime = store.getLong(waitKey);
		return waitTime != null &&
				new Date().getTime() - waitTime <= waitMillis * 2L + WAIT_MARGIN_MILLIS;
	}

	/**
	 * ロックが有効かどうか.
	 * @param lockTime ロック取得時刻(ミリ秒)
	 * @param now 現在時刻(ミリ秒)
	 * @return 有効な場合true
	 */
	private boolean isValid(long lockTime, long now) {
		return lockTime > 0 && now - lockTime <= expireMillis;
	}

}
