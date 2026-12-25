package jp.reflexworks.taggingservice.exception;

import java.io.IOException;

/**
 * 更新結果不明エラー.
 * <p>
 * 更新リクエストの応答を受け取れず、更新が確定したかどうかを確かめられない場合にスローします。
 * 更新は反映されていることがあるため、この例外をキャッチした場合に更新をやり直してはいけません。
 * </p>
 */
public class UpdateResultUnknownException extends IOException {

	/** serialVersionUID */
	private static final long serialVersionUID = 4127730969824150573L;

	/** メッセージ */
	public static final String MSG = "The update result is unknown. The update may have been applied. Please read the entry before retrying.";
	/** メッセージ */
	public static final String MSG_PREFIX = MSG + " Key = ";

	/**
	 * コンストラクタ.
	 * 原因例外を設定すると、エラー処理で原因例外に置き換えられるため設定しない。
	 * @param msg メッセージ
	 */
	public UpdateResultUnknownException(String msg) {
		super(msg);
	}

}
