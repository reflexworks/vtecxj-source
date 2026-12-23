package jp.reflexworks.taggingservice.blogic;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jp.reflexworks.atom.entry.EntryBase;
import jp.reflexworks.atom.entry.FeedBase;
import jp.reflexworks.taggingservice.api.ConnectionInfo;
import jp.reflexworks.taggingservice.api.ReflexAuthentication;
import jp.reflexworks.taggingservice.api.ReflexRequest;
import jp.reflexworks.taggingservice.api.RequestInfo;
import jp.reflexworks.taggingservice.api.RequestParam;
import jp.reflexworks.taggingservice.api.SettingConst;
import jp.reflexworks.taggingservice.env.TaggingEnvUtil;
import jp.reflexworks.taggingservice.exception.AuthenticationException;
import jp.reflexworks.taggingservice.exception.IllegalParameterException;
import jp.reflexworks.taggingservice.exception.InvalidServiceSettingException;
import jp.reflexworks.taggingservice.exception.RateLimitException;
import jp.reflexworks.taggingservice.exception.TaggingException;
import jp.reflexworks.taggingservice.provider.ProviderConst;
import jp.reflexworks.taggingservice.provider.ProviderUtil;
import jp.reflexworks.taggingservice.sys.SystemContext;
import jp.reflexworks.taggingservice.sys.SystemUtil;
import jp.reflexworks.taggingservice.util.Constants;
import jp.reflexworks.taggingservice.util.LogUtil;
import jp.reflexworks.taggingservice.util.TaggingEntryUtil;
import jp.sourceforge.reflex.util.SHA256;
import jp.sourceforge.reflex.util.StringUtils;

/**
 * 匿名(ACLの`*`)による登録・更新の制限.
 * <p>
 * サービスの設定により、以下のチェックを行う。設定がない場合は何もしない。
 * <ol>
 *   <li>IPアドレスごとのリクエスト回数</li>
 *   <li>reCAPTCHA</li>
 *   <li>フォルダ全体のリクエスト回数</li>
 * </ol>
 * 拒否したリクエストでフォルダ全体の枠を消費しないよう、フォルダ全体の回数は最後に加算する。
 * </p>
 */
public class AnonymousWriteBlogic {

	/** キャプチャチェックアクション デフォルト */
	static final String CAPTCHA_ACTION_DEFAULT = "anonymous_write";

	/** カウンタのキー接頭辞 */
	private static final String URI_RATELIMIT = Constants.URI_SECURITY + "/_ratelimit";
	/** カウンタのキー : フォルダ全体 */
	private static final String KEY_TOTAL = "total";
	/** カウンタのキー : IPアドレスを判定できない場合 */
	private static final String KEY_UNKNOWN = "unknown";
	/** カウンタの有効期限に追加する時間(秒) */
	private static final int EXPIRE_MARGIN_SEC = 10;

	/** リクエスト属性 : 加算済みフォルダ */
	private static final String ATTR_COUNTED = AnonymousWriteBlogic.class.getName() + ".counted";
	/** リクエスト属性 : キャプチャチェック済み */
	private static final String ATTR_CAPTCHA = AnonymousWriteBlogic.class.getName() + ".captcha";

	/** 上限設定の書式 {回数}/{秒} */
	private static final Pattern PATTERN_LIMIT = Pattern.compile("^([1-9][0-9]{0,8})/([1-9][0-9]{0,5})$");
	/** IPv4 */
	private static final Pattern PATTERN_IPV4 = Pattern.compile(
			"^(25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])(\\.(25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])){3}$");
	/** IPv6で使用可能な文字 */
	private static final Pattern PATTERN_IPV6_CHAR = Pattern.compile("^[0-9a-fA-F:.]{2,45}$");

	/** ロガー. */
	private Logger logger = LoggerFactory.getLogger(this.getClass());

	/**
	 * 回数の上限設定.
	 * @param count 回数
	 * @param sec 時間枠(秒)
	 */
	record Limit(long count, int sec) {

		/**
		 * 時間枠の番号を取得.
		 * @param nowSec 現在時刻(秒)
		 * @return 時間枠の番号
		 */
		long window(long nowSec) {
			return nowSec / sec;
		}

		/**
		 * 時間枠が終わるまでの時間を取得.
		 * @param nowSec 現在時刻(秒)
		 * @return 時間枠が終わるまでの時間(秒)。1以上。
		 */
		int retryAfter(long nowSec) {
			return (int)(sec - nowSec % sec);
		}
	}

	/**
	 * Feedの登録・更新チェック.
	 * @param feed 登録・更新するFeed
	 * @param parentUri 自動採番の場合の親キー
	 * @param req リクエスト。内部処理の場合null。
	 * @param auth 認証情報
	 * @param requestInfo リクエスト情報
	 * @param connectionInfo コネクション情報
	 */
	public void checkFeed(FeedBase feed, String parentUri, ReflexRequest req,
			ReflexAuthentication auth, RequestInfo requestInfo, ConnectionInfo connectionInfo)
	throws IOException, TaggingException {
		if (feed == null || feed.entry == null || !isTarget(req, auth)) {
			return;
		}
		check(getWriteUris(feed, parentUri), req, auth, requestInfo, connectionInfo);
	}

	/**
	 * キー指定の登録・更新チェック.
	 * @param uri キー。自動採番の場合、selfidはダミー。
	 * @param req リクエスト。内部処理の場合null。
	 * @param auth 認証情報
	 * @param requestInfo リクエスト情報
	 * @param connectionInfo コネクション情報
	 */
	public void checkUri(String uri, ReflexRequest req,
			ReflexAuthentication auth, RequestInfo requestInfo, ConnectionInfo connectionInfo)
	throws IOException, TaggingException {
		if (StringUtils.isBlank(uri) || !isTarget(req, auth)) {
			return;
		}
		check(Collections.singleton(uri), req, auth, requestInfo, connectionInfo);
	}

	/**
	 * チェック対象のリクエストかどうか.
	 * ログインしていない場合のみ対象とする。システム権限は対象外。
	 */
	private boolean isTarget(ReflexRequest req, ReflexAuthentication auth) {
		return req != null && auth != null && !SystemUtil.isSystem(auth) &&
				StringUtils.isBlank(auth.getUid());
	}

	/**
	 * 登録・更新するキーを取得.
	 * 登録・更新と同様にACLチェック対象となるエイリアスも含める。削除のEntryは除く。
	 * @param feed 登録・更新するFeed
	 * @param parentUri 自動採番の場合の親キー
	 * @return キー
	 */
	static Set<String> getWriteUris(FeedBase feed, String parentUri) {
		AclBlogic aclBlogic = new AclBlogic();
		Set<String> uris = new LinkedHashSet<>();
		for (EntryBase entry : feed.entry) {
			if (entry == null ||
					RequestParam.PARAM_DELETE.equals(TaggingEntryUtil.getParamById(entry.id))) {
				continue;
			}
			String myUri = entry.getMyUri();
			if (!StringUtils.isBlank(myUri)) {
				uris.add(myUri);
			} else if (!StringUtils.isBlank(parentUri)) {
				uris.add(aclBlogic.getDummySelfidUri(parentUri));
			}
			List<String> aliases = entry.getAlternate();
			if (aliases != null) {
				uris.addAll(aliases);
			}
		}
		return uris;
	}

	/**
	 * チェック処理.
	 */
	private void check(Collection<String> uris, ReflexRequest req,
			ReflexAuthentication auth, RequestInfo requestInfo, ConnectionInfo connectionInfo)
	throws IOException, TaggingException {
		String serviceName = auth.getServiceName();
		Limit ipLimit = parseLimit(SettingConst.RATELIMIT_ANONYMOUS_WRITE,
				TaggingEnvUtil.getProp(serviceName, SettingConst.RATELIMIT_ANONYMOUS_WRITE, null));
		Limit totalLimit = parseLimit(SettingConst.RATELIMIT_ANONYMOUS_WRITE_TOTAL,
				TaggingEnvUtil.getProp(serviceName, SettingConst.RATELIMIT_ANONYMOUS_WRITE_TOTAL, null));
		Pattern captchaPattern = parsePattern(SettingConst.CAPTCHA_REQUIRED_ANONYMOUS,
				TaggingEnvUtil.getProp(serviceName, SettingConst.CAPTCHA_REQUIRED_ANONYMOUS, null));
		if (ipLimit == null && totalLimit == null && captchaPattern == null) {
			return;
		}

		// 匿名で登録・更新が許可されているフォルダを抽出
		// 許可されていないキーは、後続のACLチェックで認可エラーとなる。
		AclBlogic aclBlogic = new AclBlogic();
		Set<String> folders = new LinkedHashSet<>();
		boolean isCaptcha = false;
		for (String uri : uris) {
			String folder = aclBlogic.getAnonymousWriteAclUri(uri, auth, requestInfo, connectionInfo);
			if (folder == null) {
				continue;
			}
			folders.add(folder);
			if (!isCaptcha && matchesSelfOrParent(captchaPattern, uri)) {
				isCaptcha = true;
			}
		}
		if (folders.isEmpty()) {
			return;
		}

		// サイトキーの設定がない場合、reCAPTCHAが検証されず通過してしまうため設定エラーとする。
		if (isCaptcha) {
			checkSitekey(TaggingEnvUtil.getProp(serviceName, SettingConst.RECAPTCHA_SITEKEY, null));
		}

		// 同じリクエストですでに加算したフォルダは除く。(リクエスト単位で数えるため)
		Set<String> counted = getCounted(req);
		folders.removeAll(counted);

		SystemContext systemContext = new SystemContext(auth, requestInfo, connectionInfo);
		// 1. IPアドレスごとの回数
		if (ipLimit != null && !folders.isEmpty()) {
			String ipKey = getClientIpKey(req);
			if (ipKey != null) {
				for (String folder : folders) {
					increment(folder, ipKey, ipLimit, systemContext, requestInfo);
				}
			}
		}
		// 2. reCAPTCHA
		if (isCaptcha) {
			checkCaptcha(req, serviceName);
		}
		// 3. フォルダ全体の回数
		if (totalLimit != null) {
			for (String folder : folders) {
				increment(folder, KEY_TOTAL, totalLimit, systemContext, requestInfo);
			}
		}
		counted.addAll(folders);
	}

	/**
	 * 加算済みフォルダを取得.
	 */
	@SuppressWarnings("unchecked")
	private Set<String> getCounted(ReflexRequest req) {
		Set<String> counted = (Set<String>)req.getAttribute(ATTR_COUNTED);
		if (counted == null) {
			counted = Collections.synchronizedSet(new HashSet<>());
			req.setAttribute(ATTR_COUNTED, counted);
		}
		return counted;
	}

	/**
	 * 回数を加算し、上限を超えた場合はエラーをスローする.
	 */
	private void increment(String folder, String key, Limit limit,
			SystemContext systemContext, RequestInfo requestInfo)
	throws IOException, TaggingException {
		long nowSec = System.currentTimeMillis() / 1000;
		String counterUri = getCounterUri(folder, key, limit.window(nowSec));
		long count = systemContext.incrementCache(counterUri, 1);
		systemContext.setExpireCacheLong(counterUri, limit.sec() + EXPIRE_MARGIN_SEC);
		if (count > limit.count()) {
			StringBuilder sb = new StringBuilder();
			sb.append("Anonymous write limit exceeded. folder=");
			sb.append(folder);
			sb.append(", key=");
			sb.append(key);
			sb.append(", limit=");
			sb.append(limit.count());
			sb.append("/");
			sb.append(limit.sec());
			String msg = sb.toString();
			if (logger.isDebugEnabled()) {
				logger.debug(LogUtil.getRequestInfoStr(requestInfo) + "[increment] " + msg);
			}
			throw new RateLimitException(limit.retryAfter(nowSec), msg);
		}
	}

	/**
	 * カウンタのキーを取得.
	 * キーは階層数に上限があるため、フォルダはハッシュ値にする。
	 * 有効期限は加算のたびに延長されるため、時間枠の番号をキーに含める。
	 * @param folder フォルダ
	 * @param key IPアドレス、または全体を表す文字列
	 * @param window 時間枠の番号
	 * @return カウンタのキー
	 */
	static String getCounterUri(String folder, String key, long window) {
		StringBuilder sb = new StringBuilder();
		sb.append(URI_RATELIMIT);
		sb.append("/");
		sb.append(HexFormat.of().formatHex(SHA256.hash(folder)));
		sb.append("/");
		sb.append(key);
		sb.append("/");
		sb.append(window);
		return sb.toString();
	}

	/**
	 * reCAPTCHAサイトキーの設定チェック.
	 * @param sitekey サイトキー
	 */
	static void checkSitekey(String sitekey) throws InvalidServiceSettingException {
		if (StringUtils.isBlank(sitekey)) {
			throw new InvalidServiceSettingException("The setting is required to use " +
					SettingConst.CAPTCHA_REQUIRED_ANONYMOUS + ". " + SettingConst.RECAPTCHA_SITEKEY);
		}
	}

	/**
	 * reCAPTCHAチェック.
	 * トークンは1回しか検証できないため、1リクエストにつき1回だけ検証する。
	 */
	private void checkCaptcha(ReflexRequest req, String serviceName)
	throws IOException, TaggingException {
		if (req.getAttribute(ATTR_CAPTCHA) != null) {
			return;
		}
		String action = TaggingEnvUtil.getProp(serviceName,
				SettingConst.CAPTCHA_REQUIRED_ANONYMOUS_ACTION, null);
		if (StringUtils.isBlank(action)) {
			action = CAPTCHA_ACTION_DEFAULT;
		}
		try {
			SecurityBlogic securityBlogic = new SecurityBlogic();
			securityBlogic.checkCaptcha(req, action);
		} catch (AuthenticationException e) {
			// ログイン認証のエラーではないため、入力エラーとする。
			String msg = e.getSubMessage();
			if (StringUtils.isBlank(msg)) {
				msg = "Captcha verify failed.";
			}
			throw new IllegalParameterException(msg, e);
		}
		req.setAttribute(ATTR_CAPTCHA, Boolean.TRUE);
	}

	/**
	 * 利用者のIPアドレスから、カウンタのキーを取得.
	 * <ul>
	 *   <li>APIKeyが正しい場合、利用者のIPアドレスのヘッダを使用する。
	 *       ヘッダがない(または不正な)場合はnull。接続元はアプリのサーバであり、
	 *       そのIPアドレスで数えると全利用者が同じカウンタに入ってしまうため。</li>
	 *   <li>APIKeyの指定がない(または不正な)場合、ヘッダは信用せず接続元のIPアドレスを使用する。</li>
	 * </ul>
	 * @param req リクエスト
	 * @return カウンタのキー。IPアドレスごとの判定を行わない場合null。
	 */
	private String getClientIpKey(ReflexRequest req)
	throws IOException, TaggingException {
		if (ProviderUtil.hasValidAPIKey(req)) {
			return toIpKey(req.getHeader(ProviderConst.HEADER_CLIENT_IP));
		}
		String ipKey = toIpKey(req.getLastForwardedAddr());
		return ipKey != null ? ipKey : KEY_UNKNOWN;
	}

	/**
	 * IPアドレスをカウンタのキーに変換.
	 * IPv6は、1契約者に多数のアドレスが割り当てられるため、先頭64ビットにまとめる。
	 * @param ip IPアドレス
	 * @return カウンタのキー。IPアドレスの形式でない場合null。
	 */
	static String toIpKey(String ip) {
		if (StringUtils.isBlank(ip)) {
			return null;
		}
		String tmpIp = ip.trim();
		if (tmpIp.startsWith("[") && tmpIp.endsWith("]")) {
			tmpIp = tmpIp.substring(1, tmpIp.length() - 1);
		}
		if (PATTERN_IPV4.matcher(tmpIp).matches()) {
			return tmpIp;
		}
		if (tmpIp.indexOf(":") == -1 || !PATTERN_IPV6_CHAR.matcher(tmpIp).matches()) {
			return null;
		}
		InetAddress addr = null;
		try {
			// コロンを含む場合はIPv6アドレスとして解析され、名前解決は行われない。
			addr = InetAddress.getByName(tmpIp);
		} catch (UnknownHostException e) {
			return null;
		}
		if (addr instanceof Inet4Address) {
			// IPv4射影アドレス
			return addr.getHostAddress();
		}
		byte[] bytes = addr.getAddress();
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < 8; i += 2) {
			if (i > 0) {
				sb.append("_");
			}
			sb.append(Integer.toHexString((bytes[i] & 0xff) << 8 | (bytes[i + 1] & 0xff)));
		}
		return sb.toString();
	}

	/**
	 * 上限設定を解析.
	 * @param name 設定名
	 * @param value 設定値 ({回数}/{秒})
	 * @return 上限設定。設定がない場合null。
	 */
	static Limit parseLimit(String name, String value) throws InvalidServiceSettingException {
		if (StringUtils.isBlank(value)) {
			return null;
		}
		Matcher matcher = PATTERN_LIMIT.matcher(value.trim());
		if (!matcher.matches()) {
			throw new InvalidServiceSettingException(
					"The setting must be in the format {count}/{seconds}. " + name + "=" + value);
		}
		return new Limit(Long.parseLong(matcher.group(1)), Integer.parseInt(matcher.group(2)));
	}

	/**
	 * 正規表現の設定を解析.
	 * @param name 設定名
	 * @param value 設定値
	 * @return Pattern。設定がない場合null。
	 */
	static Pattern parsePattern(String name, String value) throws InvalidServiceSettingException {
		if (StringUtils.isBlank(value)) {
			return null;
		}
		try {
			return Pattern.compile(value.trim());
		} catch (PatternSyntaxException e) {
			throw new InvalidServiceSettingException(e,
					"The setting is not a valid regular expression. " + name + "=" + value);
		}
	}

	/**
	 * キーまたはその上位階層が正規表現に合致するかどうか.
	 * @param pattern 正規表現
	 * @param uri キー
	 * @return 合致する場合true
	 */
	static boolean matchesSelfOrParent(Pattern pattern, String uri) {
		if (pattern == null || uri == null) {
			return false;
		}
		List<String> targets = new ArrayList<>();
		String tmpUri = uri;
		while (tmpUri.length() > 1) {
			targets.add(tmpUri);
			int idx = tmpUri.lastIndexOf("/");
			if (idx <= 0) {
				break;
			}
			tmpUri = tmpUri.substring(0, idx);
		}
		targets.add(TaggingEntryUtil.URI_ROOT);
		for (String target : targets) {
			if (pattern.matcher(target).matches()) {
				return true;
			}
		}
		return false;
	}

}
