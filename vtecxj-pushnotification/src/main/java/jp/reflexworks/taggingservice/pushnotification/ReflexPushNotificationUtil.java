package jp.reflexworks.taggingservice.pushnotification;

import java.util.HashMap;
import java.util.Map;

import jp.reflexworks.atom.entry.Category;
import jp.reflexworks.atom.entry.EntryBase;
import jp.reflexworks.taggingservice.api.ReflexStatic;
import jp.reflexworks.taggingservice.env.TaggingEnvUtil;
import jp.reflexworks.taggingservice.exception.InvalidServiceSettingException;

/**
 * プッシュ通知ユーティリティ.
 */
public class ReflexPushNotificationUtil {

	/**
	 * categoryに設定された値をMap形式で取得する.
	 *    キー: _$scheme
	 *    値: _$label
	 * @param entry Push通知メッセージ情報
	 * @return Map
	 */
	public static Map<String, String> getDataMap(EntryBase entry) {
		if (entry == null || entry.category == null) {
			return null;
		}
		Map<String, String> map = new HashMap<>();
		for (Category category : entry.category) {
			if (!isBlankOrWhitespace(category._$scheme) && !isBlankOrWhitespace(category._$label)) {
				map.put(category._$scheme, category._$label);
			}
		}
		if (!map.isEmpty()) {
			return map;
		}
		return null;
	}

	/**
	 * 文字列がnull、空文字、または空白文字(Character.isWhitespace)のみかどうか.
	 * (旧 commons-lang3 StringUtils.isBlank と同じ判定)
	 * @param str 文字列
	 * @return null、空文字、または空白文字のみの場合true
	 */
	private static boolean isBlankOrWhitespace(String str) {
		return str == null || str.isBlank();
	}

	/**
	 * imageUrlを取得する.
	 * linkの_$title=imageUrlの_$hrefの値。
	 * @param entry Push通知メッセージ情報
	 * @return imageUrl
	 */
	public static String getImageUrl(EntryBase entry) {
		Map<String, String> dataMap = getDataMap(entry);
		if (dataMap != null && dataMap.containsKey(ReflexPushNotificationConst.IMAGEURL)) {
			return dataMap.get(ReflexPushNotificationConst.IMAGEURL);
		}
		return null;
	}

	/**
	 * Push通知デバッグログエントリー出力処理を行うかどうか.
	 * @return Push通知デバッグログエントリー出力処理を行う場合true
	 */
	public static boolean isDebugLog(String serviceName) {
		try {
			return TaggingEnvUtil.getPropBoolean(serviceName,
					ReflexPushNotificationSettingConst.DEBUGLOG_NOTIFICATION, false);
		} catch (InvalidServiceSettingException e) {
			return false;
		}
	}

	/**
	 * Push通知のアクセスログを出力するかどうか.
	 * @return Push通知のアクセスログを出力する場合true
	 */
	public static boolean isEnableAccessLog() {
		return TaggingEnvUtil.getSystemPropBoolean(
				ReflexPushNotificationConst.PUSHNOTIFICATION_ENABLE_ACCESSLOG, false);
	}

	/**
	 * Push Notification用static情報を取得.
	 * @return Push Notification用static情報
	 */
	public static ReflexPushNotificationEnv getPushNotificationEnv() {
		return (ReflexPushNotificationEnv)ReflexStatic.getStatic(
				ReflexPushNotificationConst.STATIC_NAME_PUSHNOTIFICATION_ENV);
	}

}
