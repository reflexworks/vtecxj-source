package jp.reflexworks.taggingservice.util;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Locale;

import jp.reflexworks.atom.entry.Content;
import jp.reflexworks.atom.entry.Contributor;
import jp.reflexworks.atom.entry.EntryBase;
import jp.reflexworks.taggingservice.api.ReflexContext;
import jp.reflexworks.taggingservice.api.SettingConst;
import jp.reflexworks.taggingservice.env.TaggingEnvUtil;
import jp.reflexworks.taggingservice.exception.InvalidServiceSettingException;
import jp.reflexworks.taggingservice.exception.TaggingException;
import jp.reflexworks.taggingservice.plugin.def.UserManagerDefaultConst;
import jp.sourceforge.reflex.util.NumberingUtil;
import jp.sourceforge.reflex.util.StringUtils;

/**
 * 確認コードメール ユーティリティ.
 * メールアドレス登録更新、Passkey登録の確認コード送信で使用する。
 */
public final class VerifyMailUtil {

	/** メールアドレスのマスクで残す先頭文字数 */
	private static final int MASK_PREFIX_LEN = 2;
	/** マスク文字列 */
	private static final String MASK = "***";

	/**
	 * コンストラクタ.
	 */
	private VerifyMailUtil() {
	}

	/**
	 * ユーザトップエントリーからメールアドレス(contributor.email)を取得.
	 * UserManager#getEmail はメールアドレスがない場合にアカウントを返すため、
	 * メールアドレスの有無を判定する場合はこのメソッドを使用する。
	 * @param userTopEntry ユーザトップエントリー
	 * @return メールアドレス。登録がない場合null。
	 */
	public static String getEmail(EntryBase userTopEntry) {
		if (userTopEntry == null || userTopEntry.contributor == null) {
			return null;
		}
		for (Contributor contributor : userTopEntry.contributor) {
			if (contributor != null && !StringUtils.isBlank(contributor.email)) {
				return contributor.email;
			}
		}
		return null;
	}

	/**
	 * ユーザトップエントリーにメールアドレス(contributor.email)を設定.
	 * emailを持つ最初のcontributor要素の値を置き換える。
	 * emailを持つ要素がない場合はcontributorに追加する。
	 * email以外のcontributor要素は変更しない。
	 * @param userTopEntry ユーザトップエントリー
	 * @param email メールアドレス
	 */
	public static void setEmail(EntryBase userTopEntry, String email) {
		if (userTopEntry.contributor == null) {
			userTopEntry.contributor = new ArrayList<>();
		}
		for (Contributor contributor : userTopEntry.contributor) {
			if (contributor != null && !StringUtils.isBlank(contributor.email)) {
				contributor.email = email;
				return;
			}
		}
		Contributor contributor = new Contributor();
		contributor.email = email;
		userTopEntry.contributor.add(contributor);
	}

	/**
	 * 確認コードを発行.
	 * 桁数は`_verify.code.length`、英字を含めるかどうかは`_enable.alphabet.verify`の設定に従う。
	 * @param serviceName サービス名
	 * @return 確認コード
	 */
	public static String createVerifyCode(String serviceName)
	throws InvalidServiceSettingException {
		int verifyCodeLen = TaggingEnvUtil.getPropInt(serviceName,
				SettingConst.VERIFY_CODE_LENGTH, UserManagerDefaultConst.VERIFY_CODE_LENGTH_DEFAULT);
		boolean enableAlphabetVerify = TaggingEnvUtil.getPropBoolean(serviceName,
				SettingConst.ENABLE_ALPHABET_VERIFY, false);
		if (enableAlphabetVerify) {
			return NumberingUtil.randomString(verifyCodeLen).toUpperCase(Locale.ENGLISH);
		} else {
			return NumberingUtil.randomNumber(verifyCodeLen);
		}
	}

	/**
	 * 確認コード不一致回数の上限を取得.
	 * @param serviceName サービス名
	 * @return 確認コード不一致回数の上限 (`_verify.failed.count`)
	 */
	public static int getVerifyFailedCount(String serviceName)
	throws InvalidServiceSettingException {
		return TaggingEnvUtil.getPropInt(serviceName, SettingConst.VERIFY_FAILED_COUNT,
				UserManagerDefaultConst.VERIFY_FAILED_COUNT_DEFAULT);
	}

	/**
	 * 確認コード等の有効時間(秒)を取得.
	 * RXIDの有効時間と同じ。
	 * @param serviceName サービス名
	 * @return 有効時間(秒)
	 */
	public static int getVerifyExpireSec(String serviceName)
	throws InvalidServiceSettingException {
		return TaggingEnvUtil.getRxidMinute(serviceName) * 60;
	}

	/**
	 * 送信するメールの内容を取得.
	 * リクエストにタイトルと本文が指定されていればそれを使用し、指定がなければ設定エントリーの内容を使用する。
	 * 設定エントリーのキャッシュを書き換えないよう、コピーしたエントリーを返す。
	 * @param reqEntry リクエストのエントリー (null可)
	 * @param settingUri メール設定エントリーのキー
	 * @param reflexContext ReflexContext (システム権限)
	 * @return メールの内容(title、summary、content)。設定がない場合null。
	 */
	public static EntryBase getMailEntry(EntryBase reqEntry, String settingUri,
			ReflexContext reflexContext)
	throws IOException, TaggingException {
		EntryBase srcEntry = null;
		if (hasMailContent(reqEntry)) {
			srcEntry = reqEntry;
		} else {
			srcEntry = reflexContext.getEntry(settingUri, true);
		}
		if (!hasMailContent(srcEntry)) {
			return null;
		}
		EntryBase mailEntry = TaggingEntryUtil.createEntry(reflexContext.getServiceName());
		mailEntry.title = srcEntry.title;
		mailEntry.summary = srcEntry.summary;
		String contentText = srcEntry.getContentText();
		if (!StringUtils.isBlank(contentText)) {
			mailEntry.content = new Content();
			mailEntry.content._$$text = contentText;
		}
		return mailEntry;
	}

	/**
	 * メールのタイトルと本文が設定されているかどうか.
	 * @param entry エントリー
	 * @return タイトルと本文(テキストまたはHTML)が設定されている場合true
	 */
	private static boolean hasMailContent(EntryBase entry) {
		return entry != null && !StringUtils.isBlank(entry.title) &&
				(!StringUtils.isBlank(entry.summary) || !StringUtils.isBlank(entry.getContentText()));
	}

	/**
	 * メール本文(テキスト、HTML)の指定文字列を置換.
	 * @param mailEntry メールの内容
	 * @param regex 置換対象の正規表現 (例: `\\$\\{VERIFY\\}`)
	 * @param replacement 置換後の値
	 */
	public static void replaceMailBody(EntryBase mailEntry, String regex, String replacement) {
		String value = StringUtils.null2blank(replacement);
		mailEntry.summary = StringUtils.replaceAll(mailEntry.summary, regex, value);
		if (mailEntry.content != null && !StringUtils.isBlank(mailEntry.content._$$text)) {
			mailEntry.content._$$text = StringUtils.replaceAll(mailEntry.content._$$text,
					regex, value);
		}
	}

	/**
	 * メールアドレスの一部をマスクする.
	 * 例) abcdef@example.com → ab***@example.com
	 * @param email メールアドレス
	 * @return マスクしたメールアドレス
	 */
	public static String maskEmail(String email) {
		if (StringUtils.isBlank(email)) {
			return email;
		}
		int idx = email.lastIndexOf('@');
		if (idx < 0) {
			return MASK;
		}
		String local = email.substring(0, idx);
		String domain = email.substring(idx);
		int len = Math.min(MASK_PREFIX_LEN, Math.max(local.length() - 1, 1));
		if (local.length() <= 1) {
			return MASK + domain;
		}
		return local.substring(0, len) + MASK + domain;
	}

}
