package jp.reflexworks.taggingservice.requester;

import java.io.IOException;

import jp.reflexworks.taggingservice.util.RetryUtil;

/**
 * BDBサーバへのリクエストの再送方法と、失敗の状況.
 * <p>
 * このオプションを指定したリクエストは、HttpURLConnectionによる自動の再送を行わない。
 * 自動の再送はアプリケーションに通知されず、サーバで処理が2回実行されたことが分からないため。
 * </p>
 * リクエストごとに生成すること。
 */
public class BDBRequestOption {

	/** 再送方法 */
	public enum ResendType {
		/** 同じ内容を2回送っても問題ないリクエスト。SocketExceptionの場合も再送する。 */
		IDEMPOTENT,
		/** 2回実行してはいけないリクエスト。サーバに届いていない場合だけ再送する。 */
		ONCE
	}

	/** 再送方法 */
	private final ResendType resendType;
	/** サーバに届いたかもしれない失敗があった場合true */
	private boolean isMaybeDelivered;

	/**
	 * コンストラクタ.
	 * @param resendType 再送方法
	 */
	public BDBRequestOption(ResendType resendType) {
		this.resendType = resendType;
	}

	/**
	 * リクエストの失敗を記録する.
	 * @param e 例外
	 */
	void addFailure(IOException e) {
		if (!isUndelivered(e)) {
			isMaybeDelivered = true;
		}
	}

	/**
	 * サーバが処理を行ったことを記録する.
	 * この後の応答の読み込みに失敗しても、処理は行われている。
	 */
	void setDelivered() {
		isMaybeDelivered = true;
	}

	/**
	 * サーバに届いたかもしれない失敗があったかどうか.
	 * リクエストが例外で終了した場合に使用する。
	 * @return サーバに届いたかもしれない失敗があった場合true
	 */
	public boolean isMaybeDelivered() {
		return isMaybeDelivered;
	}

	/**
	 * 再送するかどうか.
	 * @param e 例外
	 * @return 再送する場合true
	 */
	boolean isRetry(IOException e) {
		if (resendType == ResendType.ONCE) {
			return isUndelivered(e);
		}
		return RetryUtil.isRetryError(e) || e instanceof java.net.SocketException;
	}

	/**
	 * サーバに届いていない失敗かどうか.
	 * @param e 例外
	 * @return サーバに届いていない場合true
	 */
	static boolean isUndelivered(IOException e) {
		return e instanceof java.net.ConnectException ||
				e instanceof java.net.UnknownHostException ||
				e instanceof java.net.NoRouteToHostException;
	}

}
