package jp.reflexworks.taggingservice.plugin;

import java.io.IOException;

import jp.reflexworks.atom.entry.FeedBase;
import jp.reflexworks.taggingservice.api.ReflexContext;
import jp.reflexworks.taggingservice.exception.TaggingException;

/**
 * Passkey管理プラグインクラス.
 * ログイン済みユーザ向けのPasskey API (/d/?_passkey...) の処理と、ユーザ削除時の処理を行う。
 * 未ログインで呼び出すログインAPI (/k/*) はPasskeyプラグインのServletで処理する。
 */
public interface PasskeyManager extends ReflexPlugin {

	/** 認証種別 : Passkey (ログイン履歴のtitleは login:Passkey) */
	public static final String AUTH_TYPE_PASSKEY = "Passkey";
	/** URI : credentialIdの逆引きエントリーの親フォルダ */
	public static final String URI_PASSKEY = "/_passkey";
	/** URI : Passkeyエントリーの階層 (/_user/{UID}/passkey) */
	public static final String URI_LAYER_PASSKEY = "/passkey";

	/**
	 * Passkey登録の確認コードをメール送信.
	 * @param feed メールのタイトル・本文 (任意)
	 * @param reflexContext ReflexContext
	 */
	public void sendVerifyCode(FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException;

	/**
	 * Passkey登録オプションを取得.
	 * 確認コードによる再認証を行い、challengeを発行する。
	 * @param feed feed.titleに確認コード
	 * @param reflexContext ReflexContext
	 * @return 登録オプション (entry.summaryにJSON文字列)
	 */
	public FeedBase getRegisterOptions(FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException;

	/**
	 * Passkey登録.
	 * @param feed entry.titleに表示名(任意)、entry.summaryに登録レスポンス(JSON文字列)
	 * @param reflexContext ReflexContext
	 * @return 登録したPasskeyエントリー (公開鍵を除く)
	 */
	public FeedBase createPasskey(FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException;

	/**
	 * Passkey一覧を取得.
	 * @param uid 対象ユーザのUID
	 * @param reflexContext ReflexContext
	 * @return Passkeyエントリー一覧 (公開鍵を除く)
	 */
	public FeedBase getPasskeys(String uid, ReflexContext reflexContext)
	throws IOException, TaggingException;

	/**
	 * Passkey削除.
	 * @param uid 対象ユーザのUID
	 * @param credentialId credentialId。"*"の場合は対象ユーザのPasskeyをすべて削除する。
	 * @param reflexContext ReflexContext
	 */
	public void deletePasskey(String uid, String credentialId, ReflexContext reflexContext)
	throws IOException, TaggingException;

	/**
	 * ユーザ削除.
	 * 対象ユーザのPasskeyエントリーとcredentialIdの逆引きエントリーを削除する。
	 * @param uid UID
	 * @param reflexContext ReflexContext
	 */
	public void deleteUser(String uid, ReflexContext reflexContext)
	throws IOException, TaggingException;

}
