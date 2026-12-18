package jp.reflexworks.taggingservice.pushnotification;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jp.reflexworks.atom.entry.EntryBase;
import jp.reflexworks.taggingservice.api.ReflexAuthentication;
import jp.reflexworks.taggingservice.api.ReflexContext;
import jp.reflexworks.taggingservice.api.RequestInfo;
import jp.reflexworks.taggingservice.env.TaggingEnvUtil;
import jp.reflexworks.taggingservice.exception.TaggingException;
import jp.reflexworks.taggingservice.util.LogUtil;
import jp.sourceforge.reflex.util.FileUtil;
import jp.sourceforge.reflex.util.Requester;
import jp.sourceforge.reflex.util.StringUtils;

/**
 * Expo server へプッシュ通知を実現する。
 * Expo Push API (https://exp.host/--/api/v2/push/send) を直接呼び出す。
 */
public class ReflexExpoManager {

	/** ロガー. */
	private Logger logger = LoggerFactory.getLogger(this.getClass());

	/**
	 * Expoサーバへのプッシュ通知
	 * @param entry 通知メッセージ
	 *          title: Push通知タイトル
	 *          subtitle: Push通知サブタイトル
	 *          content: Push通知メッセージ本文(body)
	 *          summary: dataに設定するメッセージ
	 *          category _$scheme={dataのキー} _$label={dataの値}
	 * @param expoPushInfos 送信先Expoトークン等情報リスト
	 * @param reflexContext ReflexContext
	 */
	void pushExpo(EntryBase entry,
			List<ReflexPushNotificationInfo> expoPushInfos, ReflexContext reflexContext)
	throws IOException, TaggingException {
		String serviceName = reflexContext.getServiceName();
		ReflexAuthentication auth = reflexContext.getAuth();
		RequestInfo requestInfo = reflexContext.getRequestInfo();
		String title = entry.title;
		String subtitle = entry.subtitle;
		String body = entry.getContentText();
		String dataMessage = entry.summary;
		Map<String, String> dataMap = ReflexPushNotificationUtil.getDataMap(entry);

		int totalOkSize = 0;
		int totalErrorSize = 0;
		int totalCnt = 0;
		StringBuilder errorTicketMessagesBuffer = new StringBuilder();
		List<Exception> exceptionList = new ArrayList<>();

		boolean isAccessLog = ReflexPushNotificationUtil.isEnableAccessLog();
		boolean isDebugLog = ReflexPushNotificationUtil.isDebugLog(serviceName);
		String fromInfo = getFromInfo(entry, expoPushInfos, auth);
		int timeoutMillis = getExpoPushTimeoutMillis();

		Map<String, Object> data = new HashMap<>();
		if (!StringUtils.isBlank(dataMessage)) {
			data.put(ReflexPushNotificationConst.MESSAGE, dataMessage);
		}
		if (dataMap != null) {
			data.putAll(dataMap);
		}

		for (ReflexPushNotificationInfo expoPushInfo : expoPushInfos) {
			// 送信先が多い場合、送信先数の上限ごとにリクエストを分ける。
			for (List<String> chunk : chunkPushTokens(expoPushInfo.pushTokens)) {
				String requestBody = createRequestJson(chunk, title, subtitle, body,
						expoPushInfo.badge, data);
				List<JSONObject> tickets = null;
				try {
					tickets = sendPushNotifications(requestBody, timeoutMillis);
				} catch (IOException | JSONException e) {
					// 1リクエストの失敗で処理全体を止めず、ログ出力して次の送信を行う。
					if (logger.isDebugEnabled()) {
						logger.debug(LogUtil.getRequestInfoStr(requestInfo) +
								"[pushExpo] " + e.getClass().getSimpleName() + ": " +
								e.getMessage(), e);
					}
					exceptionList.add(e);
					continue;
				}

				totalCnt += tickets.size();

				StringBuilder err = new StringBuilder();
				boolean isFirst = true;
				for (JSONObject ticket : tickets) {
					String status = ticket.optString("status", null);
					if (ReflexPushNotificationConst.EXPO_TICKET_STATUS_OK.equals(status)) {
						// Push通知成功
						totalOkSize++;
					} else if (ReflexPushNotificationConst.EXPO_TICKET_STATUS_ERROR.equals(status)) {
						// Push通知失敗
						totalErrorSize++;
						if (isFirst) {
							isFirst = false;
							err.append("[ErrorTicket] ");
						} else {
							err.append(", ");
						}
						String ticketErrorMessage = getTicketErrorMessage(ticket);
						if (logger.isDebugEnabled()) {
							logger.debug(LogUtil.getRequestInfoStr(requestInfo) +
									"[pushExpo] ticket Error. " + ticketErrorMessage);
						}
						err.append(ticketErrorMessage);
						err.append(" ");
					}
				}
				errorTicketMessagesBuffer.append(err.toString());
			}
		}

		StringBuilder sb = new StringBuilder();
		sb.append("[Send] Number of successes: ");
		sb.append(totalOkSize);

		sb.append(", failures: ");
		sb.append(totalErrorSize);
		sb.append(" / ");
		sb.append(totalCnt);
		sb.append(", ");
		sb.append(fromInfo);

		String errorTicketMessagesString = errorTicketMessagesBuffer.toString();
		if (!StringUtils.isBlank(errorTicketMessagesString)) {
			sb.append(". ");
			sb.append(errorTicketMessagesString);
		}
		if (isAccessLog) {
			logger.debug(LogUtil.getRequestInfoStr(requestInfo) + "[pushExpo] " +
					sb.toString());
		}
		if (isDebugLog) {
			reflexContext.log(ReflexPushNotificationConst.DEBUGLOG_TITLE_EXPO,
					ReflexPushNotificationConst.DEBUGLOG_SUBTITLE, sb.toString());
			if (!exceptionList.isEmpty()) {
				for (Throwable e : exceptionList) {
					StringBuilder errLog = new StringBuilder();
					errLog.append("[Error] ");
					errLog.append(e.getMessage());
					errLog.append(", ");
					errLog.append(fromInfo);
					reflexContext.log(ReflexPushNotificationConst.DEBUGLOG_TITLE_EXPO,
							ReflexPushNotificationConst.DEBUGLOG_SUBTITLE_WARN, errLog.toString());
				}
			}
		}
	}

	/**
	 * Push通知トークンを、1リクエストあたりの最大送信先数ごとに分割する.
	 * nullまたは空文字のトークンは除外する。
	 * @param pushTokens Push通知トークンリスト
	 * @return 分割したPush通知トークンリスト
	 */
	static List<List<String>> chunkPushTokens(List<String> pushTokens) {
		List<List<String>> chunks = new ArrayList<>();
		if (pushTokens == null) {
			return chunks;
		}
		List<String> chunk = new ArrayList<>();
		for (String pushToken : pushTokens) {
			if (StringUtils.isBlank(pushToken)) {
				continue;
			}
			chunk.add(pushToken);
			if (chunk.size() >= ReflexPushNotificationConst.EXPO_PUSH_CHUNK_LIMIT) {
				chunks.add(chunk);
				chunk = new ArrayList<>();
			}
		}
		if (!chunk.isEmpty()) {
			chunks.add(chunk);
		}
		return chunks;
	}

	/**
	 * Expo Push API のリクエストJSONを生成する.
	 * 値が設定されていない項目は出力しない。
	 * @param pushTokens 送信先Push通知トークンリスト
	 * @param title Push通知タイトル
	 * @param subtitle Push通知サブタイトル
	 * @param body Push通知メッセージ本文
	 * @param badge バッジ数
	 * @param data dataに設定する値
	 * @return リクエストJSON (メッセージの配列)
	 */
	static String createRequestJson(List<String> pushTokens, String title, String subtitle,
			String body, Long badge, Map<String, Object> data) {
		JSONObject message = new JSONObject();
		message.put("to", new JSONArray(pushTokens));
		if (!StringUtils.isBlank(title)) {
			message.put("title", title);
		}
		if (!StringUtils.isBlank(subtitle)) {
			message.put("subtitle", subtitle);
		}
		if (!StringUtils.isBlank(body)) {
			message.put("body", body);
		}
		if (badge != null) {
			message.put("badge", badge);
		}
		if (data != null && !data.isEmpty()) {
			message.put("data", new JSONObject(data));
		}
		JSONArray messages = new JSONArray();
		messages.put(message);
		return messages.toString();
	}

	/**
	 * Expo Push API へリクエストを送信し、チケットのリストを取得する.
	 * @param requestBody リクエストJSON
	 * @param timeoutMillis タイムアウト時間(ミリ秒)
	 * @return チケットのリスト
	 * @throws IOException 通信エラー、またはExpo Push APIがエラーを返した場合
	 * @throws JSONException レスポンスがJSONでない場合
	 */
	private List<JSONObject> sendPushNotifications(String requestBody, int timeoutMillis)
	throws IOException {
		Map<String, String> headers = new HashMap<>();
		headers.put("Content-Type", "application/json");
		headers.put("Accept", "application/json");

		Requester requester = new Requester();
		HttpURLConnection http = requester.prepare(
				ReflexPushNotificationConst.EXPO_PUSH_SEND_URL, "POST",
				requestBody.getBytes(StandardCharsets.UTF_8), headers, timeoutMillis);
		int status = http.getResponseCode();
		String response = null;
		try (InputStream in = status < 400 ? http.getInputStream() : http.getErrorStream()) {
			if (in != null) {
				response = FileUtil.readString(in, StandardCharsets.UTF_8.name());
			}
		}
		return parseTickets(status, response);
	}

	/**
	 * Expo Push API のレスポンスからチケットのリストを取得する.
	 * @param status HTTPステータス
	 * @param response レスポンスJSON
	 * @return チケットのリスト
	 * @throws IOException Expo Push APIがエラーを返した場合
	 * @throws JSONException レスポンスがJSONでない場合
	 */
	static List<JSONObject> parseTickets(int status, String response)
	throws IOException {
		if (StringUtils.isBlank(response)) {
			throw new IOException("Expo push response is empty. status=" + status);
		}
		JSONObject json = new JSONObject(response);
		// リクエスト全体のエラー
		JSONArray errors = json.optJSONArray("errors");
		if (errors != null) {
			throw new IOException("Expo push request failed. status=" + status +
					", errors=" + errors.toString());
		}
		JSONArray dataArray = json.optJSONArray("data");
		if (dataArray == null) {
			if (status >= 400) {
				throw new IOException("Expo push request failed. status=" + status +
						", response=" + response);
			}
			return new ArrayList<>();
		}
		List<JSONObject> tickets = new ArrayList<>();
		for (int i = 0; i < dataArray.length(); i++) {
			JSONObject ticket = dataArray.optJSONObject(i);
			if (ticket != null) {
				tickets.add(ticket);
			}
		}
		return tickets;
	}

	/**
	 * エラーチケットのメッセージを取得する. (ログ用)
	 * 形式は「{details.error}:{message}」
	 * @param ticket チケット
	 * @return エラーメッセージ
	 */
	static String getTicketErrorMessage(JSONObject ticket) {
		String error = null;
		JSONObject details = ticket.optJSONObject("details");
		if (details != null) {
			error = details.optString("error", null);
		}
		StringBuilder sb = new StringBuilder();
		sb.append(error);
		sb.append(":");
		sb.append(ticket.optString("message", null));
		return sb.toString();
	}

	/**
	 * Expo Push通知リクエストのタイムアウト時間(ミリ秒)を取得.
	 * @return Expo Push通知リクエストのタイムアウト時間(ミリ秒)
	 */
	private int getExpoPushTimeoutMillis() {
		return TaggingEnvUtil.getSystemPropInt(
				ReflexPushNotificationConst.EXPO_PUSH_TIMEOUT_MILLIS,
				ReflexPushNotificationConst.EXPO_PUSH_TIMEOUT_MILLIS_DEFAULT);
	}

	/**
	 * 送信情報を文字列化する。(ログ用)
	 * myUid、expoUids、通知メッセージを文字列にする。
	 * @param entry 通知メッセージ
	 * @param expoUids 送信先UIDリスト(Expoサーバ送信分)
	 * @param auth 認証情報
	 * @return 送信情報
	 */
	private String getFromInfo(EntryBase entry, List<ReflexPushNotificationInfo> expoUids, ReflexAuthentication auth) {
		String serviceName = auth.getServiceName();
		StringBuilder sb = new StringBuilder();
		sb.append("myUid=");
		sb.append(auth.getUid());
		sb.append(", expoUids=");
		boolean isFirst = true;
		for (ReflexPushNotificationInfo expoPushInfo : expoUids) {
			if (isFirst) {
				isFirst = false;
			} else {
				sb.append(",");
			}
			sb.append(expoPushInfo.uid);
		}
		sb.append(", message entry=");
		sb.append(TaggingEnvUtil.getResourceMapper(serviceName).toJSON(entry));
		return sb.toString();
	}

}
