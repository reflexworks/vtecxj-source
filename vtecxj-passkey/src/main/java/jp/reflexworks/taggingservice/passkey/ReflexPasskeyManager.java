package jp.reflexworks.taggingservice.passkey;

import java.io.IOException;

import jp.reflexworks.atom.entry.FeedBase;
import jp.reflexworks.taggingservice.api.ReflexContext;
import jp.reflexworks.taggingservice.exception.TaggingException;
import jp.reflexworks.taggingservice.plugin.PasskeyManager;

/**
 * Passkey管理プラグイン.
 * ログイン済みユーザ向けのPasskey API (/d/?_passkey...) の処理と、ユーザ削除時の処理を行う。
 */
public class ReflexPasskeyManager implements PasskeyManager {

	/** Passkey削除 : 対象ユーザのPasskeyをすべて削除 */
	public static final String CREDENTIAL_ID_ALL = "*";

	/**
	 * 初期処理.
	 * サーバ起動時に一度だけ呼び出されます。
	 */
	@Override
	public void init() {
		// Do nothing.
	}

	/**
	 * シャットダウン処理.
	 */
	@Override
	public void close() {
		// Do nothing.
	}

	/**
	 * Passkey登録の確認コードをメール送信.
	 * @param feed メールのタイトル・本文 (任意)
	 * @param reflexContext ReflexContext
	 */
	@Override
	public void sendVerifyCode(FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException {
		new PasskeyBlogic().sendVerifyCode(feed, reflexContext);
	}

	/**
	 * Passkey登録オプションを取得.
	 * @param feed feed.titleに確認コード
	 * @param reflexContext ReflexContext
	 * @return 登録オプション (entry.summaryにJSON文字列)
	 */
	@Override
	public FeedBase getRegisterOptions(FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException {
		return new PasskeyBlogic().getRegisterOptions(feed, reflexContext);
	}

	/**
	 * Passkey登録.
	 * @param feed entry.titleに表示名(任意)、entry.summaryに登録レスポンス(JSON文字列)
	 * @param reflexContext ReflexContext
	 * @return 登録したPasskeyエントリー (公開鍵を除く)
	 */
	@Override
	public FeedBase createPasskey(FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException {
		return new PasskeyBlogic().createPasskey(feed, reflexContext);
	}

	/**
	 * Passkey一覧を取得.
	 * @param uid 対象ユーザのUID
	 * @param reflexContext ReflexContext
	 * @return Passkeyエントリー一覧 (公開鍵を除く)
	 */
	@Override
	public FeedBase getPasskeys(String uid, ReflexContext reflexContext)
	throws IOException, TaggingException {
		return new PasskeyBlogic().getPasskeys(uid, reflexContext);
	}

	/**
	 * Passkey削除.
	 * @param uid 対象ユーザのUID
	 * @param credentialId credentialId。"*"の場合は対象ユーザのPasskeyをすべて削除する。
	 * @param reflexContext ReflexContext
	 */
	@Override
	public void deletePasskey(String uid, String credentialId, ReflexContext reflexContext)
	throws IOException, TaggingException {
		new PasskeyBlogic().deletePasskey(uid, credentialId, reflexContext);
	}

	/**
	 * ユーザ削除.
	 * @param uid UID
	 * @param reflexContext ReflexContext
	 */
	@Override
	public void deleteUser(String uid, ReflexContext reflexContext)
	throws IOException, TaggingException {
		new PasskeyBlogic().deleteUser(uid, reflexContext);
	}

}
