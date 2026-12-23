package jp.reflexworks.taggingservice.exception;

/**
 * リクエスト回数の上限超過例外.
 */
public class RateLimitException extends TaggingException implements SubMessage {

	/** serialVersionUID */
	private static final long serialVersionUID = 4127730981265540913L;

	/** デフォルトメッセージ */
	public static final String MESSAGE = "Too many requests.";

	/** 再リクエスト可能になるまでの時間(秒) */
	private final int retryAfterSec;
	/** サブメッセージ */
	private final String subMessage;

	/**
	 * コンストラクタ
	 * @param retryAfterSec 再リクエスト可能になるまでの時間(秒)
	 * @param subMessage サブメッセージ (ログにのみ出力し、レスポンスしない)
	 */
	public RateLimitException(int retryAfterSec, String subMessage) {
		super(MESSAGE);
		this.retryAfterSec = retryAfterSec;
		this.subMessage = subMessage;
	}

	/**
	 * 再リクエスト可能になるまでの時間(秒)を取得.
	 * @return 再リクエスト可能になるまでの時間(秒)
	 */
	public int getRetryAfterSec() {
		return retryAfterSec;
	}

	/**
	 * サブメッセージを取得.
	 * @return サブメッセージ
	 */
	@Override
	public String getSubMessage() {
		return subMessage;
	}

}
