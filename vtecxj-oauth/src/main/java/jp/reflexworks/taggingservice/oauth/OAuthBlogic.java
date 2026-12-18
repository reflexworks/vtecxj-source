package jp.reflexworks.taggingservice.oauth;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jp.reflexworks.atom.entry.EntryBase;
import jp.reflexworks.atom.entry.FeedBase;
import jp.reflexworks.atom.entry.Link;
import jp.reflexworks.servlet.HttpStatus;
import jp.reflexworks.taggingservice.api.ConnectionInfo;
import jp.reflexworks.taggingservice.api.ReflexAuthentication;
import jp.reflexworks.taggingservice.api.ReflexRequest;
import jp.reflexworks.taggingservice.api.ReflexResponse;
import jp.reflexworks.taggingservice.api.RequestInfo;
import jp.reflexworks.taggingservice.blogic.LoginLogoutBlogic;
import jp.reflexworks.taggingservice.blogic.SecurityBlogic;
import jp.reflexworks.taggingservice.blogic.SessionBlogic;
import jp.reflexworks.taggingservice.blogic.UserBlogic;
import jp.reflexworks.taggingservice.env.TaggingEnvUtil;
import jp.reflexworks.taggingservice.exception.AuthenticationException;
import jp.reflexworks.taggingservice.exception.IllegalParameterException;
import jp.reflexworks.taggingservice.exception.InvalidServiceSettingException;
import jp.reflexworks.taggingservice.exception.NoExistingEntryException;
import jp.reflexworks.taggingservice.exception.TaggingException;
import jp.reflexworks.taggingservice.plugin.AuthenticationManager;
import jp.reflexworks.taggingservice.plugin.DatastoreManager;
import jp.reflexworks.taggingservice.plugin.RequestResponseManager;
import jp.reflexworks.taggingservice.plugin.UserManager;
import jp.reflexworks.taggingservice.provider.ProviderUtil;
import jp.reflexworks.taggingservice.servlet.TaggingServletUtil;
import jp.reflexworks.taggingservice.sys.SystemContext;
import jp.reflexworks.taggingservice.util.CheckUtil;
import jp.reflexworks.taggingservice.util.Constants;
import jp.reflexworks.taggingservice.util.LogUtil;
import jp.reflexworks.taggingservice.util.MessageUtil;
import jp.reflexworks.taggingservice.util.TaggingEntryUtil;
import jp.sourceforge.reflex.util.StringUtils;

/**
 * OAuth ビジネスロジック.
 */
public class OAuthBlogic {

	/** ロガー. */
	private Logger logger = LoggerFactory.getLogger(this.getClass());

	/**
	 * TaggingServiceユーザとの紐付けを行う.
	 * 未登録の場合はユーザ登録。
	 * 紐付け済みユーザが本登録(Activated)・無効(Revoked)以外の状態(仮登録、退会等)の場合は、
	 * 紐付け済みユーザのアカウントで再登録(本登録)する。
	 * @param req リクエスト
	 * @param resp レスポンス
	 * @param provider OAuthプロバイダ名
	 * @param oauthInfo ユーザ識別情報
	 * @param systemContext SystemContext
	 * @return UID
	 */
	private String link(ReflexRequest req, ReflexResponse resp,
			String provider, OAuthInfo oauthInfo, SystemContext systemContext)
	throws IOException, TaggingException {
		String serviceName = req.getServiceName();
		RequestInfo requestInfo = req.getRequestInfo();

		UserBlogic userBlogic = new UserBlogic();

		// ソーシャルアカウントの文字種チェック
		String oauthUserId = oauthInfo.getOAuthId();
		OAuthUtil.checkSocialAccount(provider, oauthUserId);

		// ソーシャルアカウントエントリーを取得
		// /_oauth/{provider}/{ソーシャルアカウント}
		String socialAccountUri = OAuthUtil.getSocialAccountUri(provider, oauthUserId);
		EntryBase socialAccountEntry = systemContext.getEntry(socialAccountUri);
		String uid = OAuthUtil.getUidBySocialAccountEntry(provider, socialAccountEntry);
		boolean isActivated = false;
		// 紐付け済みユーザのユーザトップエントリー
		EntryBase linkedUserTopEntry = null;
		if (!StringUtils.isBlank(uid)) {
			// ユーザステータスのチェック
			linkedUserTopEntry = userBlogic.getUserTopEntryByUid(uid, systemContext);
			String userStatus = userBlogic.getUserStatusByUserTopEntry(linkedUserTopEntry);
			if (logger.isDebugEnabled()) {
				StringBuilder sb = new StringBuilder();
				sb.append(LogUtil.getRequestInfoStr(requestInfo));
				sb.append("[link] UID=");
				sb.append(uid);
				sb.append(", uri=");
				sb.append(socialAccountEntry.getMyUri());
				sb.append(", userstatus=");
				sb.append(userStatus);
				logger.debug(sb.toString());
			}
			if (Constants.USERSTATUS_ACTIVATED.equals(userStatus)) {
				isActivated = true;
			} else if (Constants.USERSTATUS_REVOKED.equals(userStatus)) {
				throw OAuthUtil.newAuthenticationException(provider, "User status is revoked.");
			} else if (linkedUserTopEntry == null || StringUtils.isBlank(linkedUserTopEntry.title)) {
				// ソーシャルアカウントエントリーの紐付け先ユーザが存在しない
				throw OAuthUtil.newAuthenticationException(provider,
						"The user linked to the social account does not exist. uid=" + uid);
			}
		}
		if (!isActivated) {
			String account = null;
			String nickname = oauthInfo.getNickname();
			FeedBase additionalFeed = null;
			if (linkedUserTopEntry != null) {
				// 紐付け済みユーザの再登録 (仮登録、退会等)
				// 既存ユーザと紐付けた場合、アカウントは{ソーシャルアカウント}@@{provider}でないため、
				// 紐付け済みユーザのアカウントで登録する。ソーシャルアカウントエントリーは登録済み。
				account = linkedUserTopEntry.title;
			} else {
				// 新規登録
				account = OAuthUtil.getTaggingAccount(provider, oauthUserId);
				additionalFeed = getSocialAccountFeed(provider, oauthUserId, serviceName);
			}
			if (logger.isDebugEnabled()) {
				StringBuilder sb = new StringBuilder();
				sb.append(LogUtil.getRequestInfoStr(requestInfo));
				sb.append("[link] adduser by oauth start. account=");
				sb.append(account);
				sb.append(", nickname=");
				sb.append(nickname);
				logger.debug(sb.toString());
			}
			EntryBase userTopEntry = userBlogic.adduserByLink(account, nickname,
					additionalFeed, systemContext);
			if (userTopEntry != null) {
				uid = userBlogic.getUidByUri(userTopEntry.getMyUri());
			}
			if (logger.isDebugEnabled()) {
				StringBuilder sb = new StringBuilder();
				sb.append(LogUtil.getRequestInfoStr(requestInfo));
				sb.append("[link] adduser by oauth end. account=");
				sb.append(account);
				sb.append(", uid=");
				sb.append(uid);
				logger.debug(sb.toString());
			}
		}
		return uid;
	}

	/**
	 * ログイン処理.
	 * ２段階認証が必要なユーザの場合、セッションを仮認証状態にし、仮認証メッセージ(ステータス203)をレスポンスする。
	 * @param req リクエスト
	 * @param resp レスポンス
	 * @param provider プロバイダ
	 * @param uid UID
	 * @param systemContext SystemContext
	 */
	private void login(ReflexRequest req, ReflexResponse resp, String provider,
			String uid, SystemContext systemContext)
	throws IOException, TaggingException {
		String serviceName = req.getServiceName();
		RequestInfo requestInfo = systemContext.getRequestInfo();
		ConnectionInfo connectionInfo = systemContext.getConnectionInfo();

		// IPアドレスのチェック(UIDをキーとする)(ブラックリストチェック)
		SecurityBlogic securityBlogic = new SecurityBlogic();
		securityBlogic.checkAuthFailureCount(
				uid, req, systemContext);

		// アカウントを取得
		UserManager userManager = TaggingEnvUtil.getUserManager();
		String account = userManager.getAccountByUid(uid, systemContext);

		// セッション生成
		String authType = OAuthUtil.getAuthType(provider);
		SessionBlogic sessionBlogic = new SessionBlogic();
		ReflexAuthentication auth = sessionBlogic.createSession(account, uid, authType,
				serviceName, requestInfo, connectionInfo);

		// 認証情報をリクエストオブジェクトに紐付ける
		RequestResponseManager reqRespManager = TaggingEnvUtil.getRequestResponseManager();
		reqRespManager.afterAuthenticate(req, resp, auth);

		// ２段階認証
		AuthenticationManager authManager = TaggingEnvUtil.getAuthenticationManager();
		boolean isTemporary = authManager.processTwoFactorAuthAfterCreateSession(req, auth);
		if (isTemporary) {
			// 仮認証の場合、Cookieにセッションをセットし、仮認証メッセージ(ステータス203)をレスポンスする。
			// ログイン履歴は２段階認証完了時に出力される。
			if (logger.isDebugEnabled()) {
				logger.debug(LogUtil.getRequestInfoStr(requestInfo) +
						"[login] Two-factor authentication is required. uid=" + uid);
			}
			authManager.afterAutheticate(req, resp, auth);
			return;
		}

		// ログイン処理
		// loginメソッド内でログイン履歴が出力される。
		LoginLogoutBlogic loginLogoutBlogic = new LoginLogoutBlogic();
		FeedBase retFeed = loginLogoutBlogic.login(req, resp);
		if (retFeed != null) {
			TaggingServletUtil.doResponse(req, resp, retFeed, HttpStatus.SC_OK);
		}
	}

	/**
	 * セッションの認証情報を取得.
	 * @param req リクエスト
	 * @return セッションの認証情報
	 */
	private ReflexAuthentication getAuthFromSession(ReflexRequest req)
	throws IOException, TaggingException {
		SessionBlogic sessionBlogic = new SessionBlogic();
		// セッションIDを取得
		String sessionId = sessionBlogic.getSessionIdFromRequest(req);
		if (StringUtils.isBlank(sessionId)) {
			return null;
		}

		String serviceName = req.getServiceName();
		RequestInfo requestInfo = req.getRequestInfo();
		ConnectionInfo connectionInfo = req.getConnectionInfo();
		SystemContext systemContext = new SystemContext(serviceName, requestInfo,
				connectionInfo);
		String uid = sessionBlogic.getUidFromSession(systemContext, sessionId);
		if (StringUtils.isBlank(uid)) {
			return null;
		}
		// 認証に使用するユーザ情報のキャッシュ読み込み
		DatastoreManager datastoreManager = TaggingEnvUtil.getDatastoreManager();
		datastoreManager.initMainThreadUser(uid, serviceName, requestInfo, connectionInfo);
		// 認証情報を取得
		return sessionBlogic.getAuthFromSession(uid, systemContext, sessionId);
	}

	/**
	 * 紐付け削除処理.
	 * @param req リクエスト
	 * @param resp レスポンス
	 * @param provider プロバイダ名
	 */
	void deleteOAuthid(ReflexRequest req, ReflexResponse resp, String provider)
	throws IOException, TaggingException {
		// ログイン中かどうかのチェック
		ReflexAuthentication sessionAuth = getAuthFromSession(req);
		if (sessionAuth == null) {
			throw OAuthUtil.newAuthenticationException(provider, "[deleteOAuthid] session auth is not exist.");
		}
		String uid = sessionAuth.getUid();
		if (StringUtils.isBlank(uid)) {
			throw OAuthUtil.newAuthenticationException(provider, "[deleteOAuthid] The uid of session auth is not exist.");
		}

		String serviceName = req.getServiceName();
		RequestInfo requestInfo = req.getRequestInfo();
		ConnectionInfo connectionInfo = req.getConnectionInfo();
		SystemContext systemContext = new SystemContext(serviceName,
				requestInfo, connectionInfo);

		// ソーシャルアカウント登録チェック
		EntryBase socialAccountEntry = OAuthUtil.getSocialAccountEntryByUid(provider,
				sessionAuth.getUid(), systemContext);
		if (socialAccountEntry == null) {
			throw new NoExistingEntryException();
		}

		// 削除
		systemContext.delete(socialAccountEntry.getMyUri());

		// レスポンス
		FeedBase retFeed = MessageUtil.createMessageFeed(OAuthConst.MSG_DELETE_OAUTHID, serviceName);
		TaggingServletUtil.doResponse(req, resp, retFeed, HttpStatus.SC_OK);
	}

	/**
	 * ユーザ登録時の追加登録エントリーリストを取得
	 * @param provider OAuthプロバイダ名
	 * @param oauthUserId ソーシャルアカウント
	 * @param serviceName サービス名
	 * @return ユーザ登録時の追加登録エントリーリスト
	 */
	private FeedBase getSocialAccountFeed(String provider, String oauthUserId,
			String serviceName) {
		List<EntryBase> entries = new ArrayList<>();
		String socialAccountAliasParent = OAuthUtil.getSocialAccountAliasParent(OAuthConst.MARK_UID);
		EntryBase parentEntry = TaggingEntryUtil.createEntry(serviceName);
		parentEntry.setMyUri(socialAccountAliasParent);
		entries.add(parentEntry);
		String socialAccountUri = OAuthUtil.getSocialAccountUri(provider, oauthUserId);
		String socialAccountAlias = OAuthUtil.getSocialAccountAlias(provider,
				OAuthConst.MARK_UID);
		EntryBase socialAccountEntry = TaggingEntryUtil.createEntry(serviceName);
		socialAccountEntry.setMyUri(socialAccountUri);
		socialAccountEntry.addAlternate(socialAccountAlias);
		entries.add(socialAccountEntry);

		FeedBase retFeed = TaggingEntryUtil.createFeed(serviceName);
		retFeed.entry = entries;
		return retFeed;
	}

	/**
	 * OAuth設定が行われているかどうかチェック.
	 * @param provider OAuthプロバイダ名
	 * @param serviceName サービス名
	 * @throws InvalidServiceSettingException 設定がない場合
	 */
	private void checkSettings(String provider, String serviceName)
	throws InvalidServiceSettingException {
		String clientId = OAuthUtil.getClientId(provider, serviceName);
		String clientSecret = OAuthUtil.getClientSecret(provider, serviceName);
		String clientRedirectUri = OAuthUtil.getRedirectUri(provider, serviceName);
		try {
			CheckUtil.checkNotNull(clientId, "client_id setting");
			CheckUtil.checkNotNull(clientSecret, "client_secret setting");
			CheckUtil.checkNotNull(clientRedirectUri, "redirect_uri setting");
		} catch (IllegalParameterException e) {
			// サービス設定の問題なので例外を変更する。
			throw new InvalidServiceSettingException(e.getMessage());
		}
	}

	/**
	 * ソーシャルアカウントとTaggingServiceアカウントの連携、ログイン.
	 * vte.cxでOAuthプロバイダとトークン交換を行い、ユーザ識別情報を取得する。
	 * stateは一度しか使用できない。
	 * @param req リクエスト
	 * @param resp レスポンス
	 * @param oauthProvider OAuthプロバイダ
	 * @param feed entryのsummaryに認可コード
	 * @param state state
	 */
	void linkLogin(ReflexRequest req, ReflexResponse resp,
			OAuthProvider oauthProvider, FeedBase feed, String state)
	throws IOException, TaggingException {
		String serviceName = req.getServiceName();
		RequestInfo requestInfo = req.getRequestInfo();
		String provider = oauthProvider.getProviderName();
		// APIKeyチェック
		ProviderUtil.checkAPIKey(req);
		// OAuth設定チェック
		checkSettings(provider, serviceName);
		// 入力チェック
		CheckUtil.checkFeed(feed, false);
		EntryBase entry = feed.entry.get(0);
		String code = entry.summary;
		CheckUtil.checkNotNull(code, "OAuth code");
		// stateチェック。使用済みとして削除する。
		SystemContext systemContext = new SystemContext(serviceName,
				requestInfo, req.getConnectionInfo());
		String codeVerifier = OAuthUtil.consumeSecret(systemContext, provider, state);

		// 認可コードをアクセストークンに交換し、ユーザ識別情報を取得
		OAuthInfo oauthInfo = oauthProvider.getOAuthInfo(code, codeVerifier, serviceName,
				requestInfo);

		// TaggingServiceユーザとの紐付け
		String uid = link(req, resp, provider, oauthInfo, systemContext);
		// ログイン
		login(req, resp, provider, uid, systemContext);
	}

	/**
	 * stateを生成し、キャッシュに登録する.
	 * PKCEのcode_verifierも生成し、キャッシュに登録する。
	 * @param req リクエスト
	 * @param resp レスポンス
	 * @param oauthProvider OAuthプロバイダ
	 * @return state.
	 *         Feedのtitleにstate、subtitleにcliend_id、link rel="self"のhrefにredirect_uri、
	 *         link rel="alternate"のhrefに認可リクエストURLをセット
	 */
	FeedBase createState(ReflexRequest req, ReflexResponse resp, OAuthProvider oauthProvider)
	throws IOException, TaggingException {
		String serviceName = req.getServiceName();
		RequestInfo requestInfo = req.getRequestInfo();
		String provider = oauthProvider.getProviderName();
		// APIKeyチェック
		ProviderUtil.checkAPIKey(req);
		// OAuth設定チェック
		checkSettings(provider, serviceName);
		// stateを生成しキャッシュに登録
		SystemContext systemContext = new SystemContext(serviceName,
				requestInfo, req.getConnectionInfo());
		String state = OAuthUtil.createSecret(provider, systemContext);
		// PKCE code_verifierを生成しキャッシュに登録
		String codeVerifier = OAuthUtil.createCodeVerifier(provider, state, systemContext);
		String codeChallenge = OAuthUtil.getCodeChallenge(codeVerifier);
		// 認可リクエストURL
		String authorizationUrl = oauthProvider.getAuthorizationUrl(state, codeChallenge,
				serviceName);

		FeedBase retFeed = createReturnState(provider, state, serviceName, requestInfo);
		Link authorizationLink = new Link();
		authorizationLink._$rel = Link.REL_ALTERNATE;
		authorizationLink._$href = authorizationUrl;
		retFeed.link.add(authorizationLink);
		return retFeed;
	}

	/**
	 * createStateの戻り値を生成.
	 * @param provider OAuthプロバイダ名
	 * @param state state
	 * @param serviceName サービス名
	 * @param requestInfo リクエスト情報
	 * @return createStateの戻り値
	 */
	private FeedBase createReturnState(String provider, String state,
			String serviceName, RequestInfo requestInfo) {
		FeedBase retFeed = TaggingEntryUtil.createFeed(serviceName);
		retFeed.title = state;
		retFeed.subtitle = OAuthUtil.getClientId(provider, serviceName);
		Link link = new Link();
		link._$rel = Link.REL_SELF;
		link._$href = OAuthUtil.getRedirectUri(provider, serviceName);
		retFeed.link = new ArrayList<>();
		retFeed.link.add(link);
		if (logger.isDebugEnabled()) {
			StringBuilder sb = new StringBuilder();
			sb.append(LogUtil.getRequestInfoStr(requestInfo));
			sb.append("[createReturnState] client_id=");
			sb.append(retFeed.subtitle);
			sb.append(", redirect_uri=");
			sb.append(link._$href);
			logger.debug(sb.toString());
		}
		return retFeed;
	}

}
