package jp.reflexworks.taggingservice.blogic;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import jp.reflexworks.atom.entry.EntryBase;
import jp.reflexworks.atom.entry.FeedBase;
import jp.reflexworks.taggingservice.api.ConnectionInfo;
import jp.reflexworks.taggingservice.api.ReflexAuthentication;
import jp.reflexworks.taggingservice.api.ReflexContext;
import jp.reflexworks.taggingservice.api.ReflexRequest;
import jp.reflexworks.taggingservice.api.ReflexResponse;
import jp.reflexworks.taggingservice.api.RequestInfo;
import jp.reflexworks.taggingservice.api.RequestParam;
import jp.reflexworks.taggingservice.env.TaggingEnvUtil;
import jp.reflexworks.taggingservice.exception.IllegalParameterException;
import jp.reflexworks.taggingservice.exception.PermissionException;
import jp.reflexworks.taggingservice.exception.TaggingException;
import jp.reflexworks.taggingservice.plugin.AccessTokenManager;
import jp.reflexworks.taggingservice.plugin.OAuthManager;
import jp.reflexworks.taggingservice.plugin.PasskeyManager;
import jp.reflexworks.taggingservice.plugin.UserManager;
import jp.reflexworks.taggingservice.service.ServiceAuthenticationConst;
import jp.reflexworks.taggingservice.sys.SystemContext;
import jp.reflexworks.taggingservice.util.CheckUtil;
import jp.reflexworks.taggingservice.util.Constants;
import jp.reflexworks.taggingservice.util.GroupUtil;
import jp.reflexworks.taggingservice.util.TaggingEntryUtil;
import jp.reflexworks.taggingservice.util.UserUtil;
import jp.sourceforge.reflex.util.StringUtils;

/**
 * ユーザ関連ビジネスロジック.
 */
public class UserBlogic {

	/**
	 * ログインユーザのユーザ情報Entryを取得
	 * @param reflexContext ReflexContext
	 * @return ログインユーザのユーザ情報Entry
	 */
	public FeedBase whoami(ReflexContext reflexContext)
	throws IOException, TaggingException {
		String serviceName = reflexContext.getServiceName();
		// 認証情報のチェック
		ReflexAuthentication auth = reflexContext.getAuth();
		checkAuth(auth);
		UserManager userManager = TaggingEnvUtil.getUserManager();
		EntryBase userTopEntry = userManager.getUserTopEntryByUid(auth.getUid(), reflexContext);
		if (userTopEntry != null) {
			TaggingEntryUtil.editNometa(userTopEntry);
			return TaggingEntryUtil.createFeed(serviceName, userTopEntry);
		}
		return null;
	}

	/**
	 * アカウントからUIDを取得.
	 * @param account アカウント
	 * @param systemContext SystemContext
	 * @return UID
	 */
	public String getUidByAccount(String account, SystemContext systemContext)
	throws IOException, TaggingException {
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.getUidByAccount(account, systemContext);
	}

	/**
	 * アカウントからUIDを取得.
	 * @param account アカウント
	 * @param serviceName サービス名
	 * @param requestInfo リクエスト情報
	 * @param connectionInfo コネクション情報
	 * @return UID
	 */
	public String getUidByAccount(String account, String serviceName,
			RequestInfo requestInfo, ConnectionInfo connectionInfo)
	throws IOException, TaggingException {
		SystemContext systemContext = new SystemContext(serviceName,
				requestInfo, connectionInfo);
		return getUidByAccount(account, systemContext);
	}

	/**
	 * アカウントからユーザトップエントリーを取得します.
	 * <p>
	 * ユーザトップエントリーのURIはUIDのため、ユーザ名を検索条件にルートエントリー配下をフィード検索します.
	 * </p>
	 * @param account アカウント
	 * @param systemContext SystemContext
	 * @return ユーザトップエントリー
	 */
	public EntryBase getUserTopEntryByAccount(String account,
			SystemContext systemContext)
	throws IOException, TaggingException {
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.getUserTopEntryByAccount(account, systemContext);
	}

	/**
	 * UIDからユーザトップエントリーを取得します.
	 * @param uid UID
	 * @param systemContext SystemContext
	 * @return ユーザトップエントリー
	 */
	public EntryBase getUserTopEntryByUid(String uid,
			SystemContext systemContext)
	throws IOException, TaggingException {
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.getUserTopEntryByUid(uid, systemContext);
	}

	/**
	 * ログインユーザのRXIDを生成
	 * @param reflexContext ReflexContext
	 * @return RXID
	 */
	public String createRXID(ReflexContext reflexContext)
	throws IOException, TaggingException {
		// 認証情報のチェック
		checkAuth(reflexContext.getAuth());
		// RXID発行
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.createRXID(reflexContext);
	}

	/**
	 * ユーザ登録.
	 * @param feed ユーザ登録情報
	 * @param reflexContext ReflexContext
	 * @return ユーザのトップエントリー
	 */
	public EntryBase adduser(FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException {
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.adduser(feed, reflexContext);
	}

	/**
	 * 外部連携によるユーザ登録.
	 * @param account アカウント
	 * @param nickname ニックネーム
	 * @param feed 追加登録エントリー
	 * @param reflexContext ReflexContext
	 * @return ユーザのトップエントリー
	 */
	public EntryBase adduserByLink(String account, String nickname,
			FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException {
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.adduserByLink(account, nickname, feed, reflexContext);
	}

	/**
	 * 管理者によるユーザ登録.
	 * @param feed ユーザ登録情報
	 * @param reflexContext ReflexContext
	 * @return ユーザのトップエントリーリスト
	 */
	public FeedBase adduserByAdmin(FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// ACLチェック
		// $useradminグループメンバーでなければエラー
		ReflexAuthentication auth = reflexContext.getAuth();
		AclBlogic aclBlogic = new AclBlogic();
		aclBlogic.checkAuthedGroup(auth, Constants.URI_GROUP_USERADMIN);

		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.adduserByAdmin(feed, reflexContext);
	}

	/**
	 * グループ管理者によるユーザ登録.
	 * @param feed ユーザ登録情報
	 * @param groupName グループ名
	 * @param reflexContext ReflexContext
	 * @return ユーザのトップエントリーリスト
	 */
	public FeedBase adduserByGroupadmin(FeedBase feed, String groupName, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// ACLチェック
		// 指定されたグループの$groupadminグループメンバーでなければエラー
		String groupadminGroup = GroupUtil.getGroupadminGroup(groupName);
		ReflexAuthentication auth = reflexContext.getAuth();
		AclBlogic aclBlogic = new AclBlogic();
		aclBlogic.checkAuthedGroup(auth, groupadminGroup);

		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.adduserByGroupadmin(feed, groupName, reflexContext);
	}

	/**
	 * パスワードリセットのためのメール送信.
	 * @param feed パスワードリセット情報
	 * @param reflexContext ReflexContext
	 * @return ユーザのトップエントリー
	 */
	public EntryBase passreset(FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException {
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.passreset(feed, reflexContext);
	}

	/**
	 * パスワード更新.
	 * @param feed パスワード更新情報
	 * @param reflexContext ReflexContext
	 * @return ユーザのトップエントリー
	 */
	public EntryBase changepass(FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException {
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.changepass(feed, reflexContext);
	}

	/**
	 * 管理者によるパスワード更新.
	 * @param feed パスワード更新情報
	 * @param reflexContext ReflexContext
	 * @return 更新情報
	 */
	public FeedBase changepassByAdmin(FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// ユーザ管理者またはグループ管理者かどうかチェック
		GroupUtil.checkUseradminOrGroupadmin(reflexContext.getAuth());

		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.changepassByAdmin(feed, reflexContext);
	}

	/**
	 * アカウント更新のためのメール送信.
	 * @param feed アカウント更新情報
	 * @param reflexContext ReflexContext
	 */
	public void changeaccount(FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// ログインしているかどうかチェック
		ReflexAuthentication auth = reflexContext.getAuth();
		AclBlogic aclBlogic = new AclBlogic();
		if (!aclBlogic.isAuthUser(auth)) {
			PermissionException pe = new PermissionException();
			pe.setSubMessage("User login is required for change account.");
			throw new PermissionException();
		}

		UserManager userManager = TaggingEnvUtil.getUserManager();
		userManager.changeaccount(feed, reflexContext);
	}

	/**
	 * アカウント更新.
	 * @param verifyCode 認証コード
	 * @param reflexContext ReflexContext
	 */
	public EntryBase verifyChangeaccount(String verifyCode, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// ログインしているかどうかチェック
		ReflexAuthentication auth = reflexContext.getAuth();
		AclBlogic aclBlogic = new AclBlogic();
		if (!aclBlogic.isAuthUser(auth)) {
			PermissionException pe = new PermissionException();
			pe.setSubMessage("User login is required for change account.");
			throw new PermissionException();
		}

		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.verifyChangeaccount(verifyCode, reflexContext);
	}

	/**
	 * メールアドレス登録更新のための確認コードメール送信.
	 * @param feed メールアドレス登録更新情報
	 * @param reflexContext ReflexContext
	 */
	public void changeemail(FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// ログインしているかどうかチェック
		checkLoginForChangeemail(reflexContext);
		UserManager userManager = TaggingEnvUtil.getUserManager();
		userManager.changeemail(feed, reflexContext);
	}

	/**
	 * メールアドレス登録更新.
	 * @param verifyCode 確認コード
	 * @param reflexContext ReflexContext
	 * @return 更新後のユーザトップエントリー
	 */
	public EntryBase verifyChangeemail(String verifyCode, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// ログインしているかどうかチェック
		checkLoginForChangeemail(reflexContext);
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.verifyChangeemail(verifyCode, reflexContext);
	}

	/**
	 * Passkey登録の確認コードをメール送信.
	 * @param feed メールのタイトル・本文 (任意)
	 * @param reflexContext ReflexContext
	 */
	public void sendPasskeyVerifyCode(FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException {
		checkAuth(reflexContext.getAuth());
		getPasskeyManager().sendVerifyCode(feed, reflexContext);
	}

	/**
	 * Passkey登録オプションを取得.
	 * @param feed feed.titleに確認コード
	 * @param reflexContext ReflexContext
	 * @return 登録オプション
	 */
	public FeedBase getPasskeyRegisterOptions(FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException {
		checkAuth(reflexContext.getAuth());
		return getPasskeyManager().getRegisterOptions(feed, reflexContext);
	}

	/**
	 * Passkey登録.
	 * @param feed entry.titleに表示名(任意)、entry.summaryに登録レスポンス
	 * @param reflexContext ReflexContext
	 * @return 登録したPasskeyエントリー
	 */
	public FeedBase createPasskey(FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException {
		checkAuth(reflexContext.getAuth());
		return getPasskeyManager().createPasskey(feed, reflexContext);
	}

	/**
	 * Passkey一覧を取得.
	 * @param pAccount アカウント(ユーザ管理者、グループ管理者の場合のみ自分以外を指定可能)
	 * @param reflexContext ReflexContext
	 * @return Passkeyエントリー一覧
	 */
	public FeedBase getPasskeys(String pAccount, ReflexContext reflexContext)
	throws IOException, TaggingException {
		checkAuth(reflexContext.getAuth());
		PasskeyManager passkeyManager = getPasskeyManager();
		String account = editAccountParam(pAccount);
		String uid = getPasskeyTargetUid(account, reflexContext);
		return passkeyManager.getPasskeys(uid, reflexContext);
	}

	/**
	 * Passkey削除.
	 * @param credentialId credentialId。"*"は自分以外のアカウント指定の場合のみ指定可能。
	 * @param pAccount アカウント(ユーザ管理者、グループ管理者の場合のみ自分以外を指定可能)
	 * @param reflexContext ReflexContext
	 */
	public void deletePasskey(String credentialId, String pAccount,
			ReflexContext reflexContext)
	throws IOException, TaggingException {
		checkAuth(reflexContext.getAuth());
		CheckUtil.checkNotNull(credentialId, "credentialId");
		PasskeyManager passkeyManager = getPasskeyManager();
		String account = editAccountParam(pAccount);
		boolean isOtherUser = isOtherUserAccount(account, reflexContext.getAuth());
		if (!isOtherUser && PASSKEY_ALL.equals(credentialId)) {
			throw new IllegalParameterException("credentialId '*' can only be specified with an account.");
		}
		String uid = getPasskeyTargetUid(account, reflexContext);
		passkeyManager.deletePasskey(uid, credentialId, reflexContext);
	}

	/** Passkey削除 : 対象ユーザのPasskeyをすべて削除 */
	private static final String PASSKEY_ALL = "*";

	/**
	 * Passkey管理プラグインを取得.
	 * @return Passkey管理プラグイン
	 * @throws IllegalParameterException Passkey管理プラグインが設定されていない場合
	 */
	private PasskeyManager getPasskeyManager() {
		PasskeyManager passkeyManager = TaggingEnvUtil.getPasskeyManager();
		if (passkeyManager == null) {
			throw new IllegalParameterException("Passkey is not available.");
		}
		return passkeyManager;
	}

	/**
	 * パラメータで指定されたアカウントを、ユーザ登録時と同じ規則で編集する.
	 * <p>
	 * 大文字を小文字にし、アカウント使用可能文字以外(+など)と、@より前の"."を除去する。
	 * ({@link UserUtil#editAccount(String)})
	 * ログインと同様に、メールアドレスをそのまま指定できるようにするため。
	 * </p>
	 * @param pAccount 指定されたアカウント
	 * @return 編集したアカウント。指定がない場合はnull
	 * @throws IllegalParameterException 編集の結果、空文字になった場合
	 */
	private String editAccountParam(String pAccount) {
		if (StringUtils.isBlank(pAccount)) {
			return null;
		}
		String account = UserUtil.editAccount(pAccount);
		if (StringUtils.isBlank(account)) {
			// 自分の指定とみなされないよう、エラーとする。
			throw new IllegalParameterException("The account is invalid. " + pAccount);
		}
		return account;
	}

	/**
	 * 自分以外のアカウントが指定されているかどうか.
	 * @param pAccount 指定されたアカウント
	 * @param auth 認証情報
	 * @return 自分以外のアカウントが指定されている場合true
	 */
	private boolean isOtherUserAccount(String pAccount, ReflexAuthentication auth) {
		return !StringUtils.isBlank(pAccount) && !pAccount.equals(auth.getAccount());
	}

	/**
	 * Passkey一覧・削除の対象ユーザのUIDを取得.
	 * 自分以外のアカウント指定は、ユーザ管理者と、対象ユーザの更新権限を持つグループ管理者のみ可能。(TOTP削除と同様)
	 * @param pAccount 指定されたアカウント
	 * @param reflexContext ReflexContext
	 * @return UID
	 */
	private String getPasskeyTargetUid(String pAccount, ReflexContext reflexContext)
	throws IOException, TaggingException {
		ReflexAuthentication auth = reflexContext.getAuth();
		if (!isOtherUserAccount(pAccount, auth)) {
			return auth.getUid();
		}
		checkManageOtherUserAuth(pAccount, reflexContext);
		SystemContext systemContext = new SystemContext(auth,
				reflexContext.getRequestInfo(), reflexContext.getConnectionInfo());
		String uid = getUidByAccount(pAccount, systemContext);
		if (StringUtils.isBlank(uid)) {
			throw new IllegalParameterException("The user does not exist. " + pAccount);
		}
		return uid;
	}

	/**
	 * メールアドレス登録更新のログインチェック.
	 * @param reflexContext ReflexContext
	 */
	private void checkLoginForChangeemail(ReflexContext reflexContext)
	throws PermissionException {
		ReflexAuthentication auth = reflexContext.getAuth();
		AclBlogic aclBlogic = new AclBlogic();
		if (!aclBlogic.isAuthUser(auth)) {
			PermissionException pe = new PermissionException();
			pe.setSubMessage("User login is required for change email.");
			throw pe;
		}
	}

	/**
	 * アクセストークンを取得.
	 * @param reflexContext ReflexContext
	 * @return アクセストークン
	 */
	public String getAccessToken(ReflexContext reflexContext)
	throws IOException, TaggingException {
		// 認証済かどうかチェック
		checkAuth(reflexContext.getAuth());

		// アクセストークン取得処理
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.getAccessToken(reflexContext);
	}

	/**
	 * リンクトークンを取得.
	 * @param uri URI
	 * @param reflexContext ReflexContext
	 * @return リンクトークン
	 */
	public String getLinkToken(String uri, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// 認証情報のチェック
		checkAuth(reflexContext.getAuth());

		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.getLinkToken(uri, reflexContext);
	}

	/**
	 * アクセスキー更新.
	 * @param feed アクセスキー更新情報
	 * @param reflexContext ReflexContext
	 */
	public void changeAccessKey(ReflexContext reflexContext)
	throws IOException, TaggingException {
		// 認証情報のチェック
		checkAuth(reflexContext.getAuth());

		UserManager userManager = TaggingEnvUtil.getUserManager();
		userManager.changeAccessKey(reflexContext);
	}

	/**
	 * バッチジョブ実行者(疑似サービス管理者 UID=2 / {@code _serviceadmin_})のアクセスキー更新.
	 * <p>
	 * UID=2 のアクセストークンが漏洩した場合の対応として、サービス管理者が実行する。
	 * サービス管理者グループ({@code /_group/$admin})参加ユーザのみ実行可能。
	 * 対象サービスの名前空間の {@code /_user/2/accesskey} を新しいランダムキーで更新する。
	 * </p>
	 * @param reflexContext ReflexContext
	 */
	public void changeAccessKeyInternalAdmin(ReflexContext reflexContext)
	throws IOException, TaggingException {
		// 認証情報のチェック
		checkAuth(reflexContext.getAuth());
		// サービス管理者かどうか
		AclBlogic aclBlogic = new AclBlogic();
		aclBlogic.checkAuthedGroup(reflexContext.getAuth(), Constants.URI_GROUP_ADMIN);

		// SystemContextで対象サービスの /_user/2/accesskey を更新する。
		SystemContext systemContext = new SystemContext(reflexContext.getServiceName(),
				reflexContext.getRequestInfo(), reflexContext.getConnectionInfo());
		AccessTokenManager accessTokenManager = TaggingEnvUtil.getAccessTokenManager();
		String accessKey = accessTokenManager.createAccessKeyStr();
		accessTokenManager.putAccessKey(ServiceAuthenticationConst.UID_SERVICEADMIN, 
				accessKey, systemContext);
	}

	/**
	 * 認証済かどうかチェック
	 * @param auth 認証情報
	 * @throws PermissionException 認証されていない場合
	 */
	public void checkAuth(ReflexAuthentication auth)
	throws PermissionException {
		if (auth == null || StringUtils.isBlank(auth.getUid()) ||
				StringUtils.isBlank(auth.getAccount())) {
			PermissionException pe = new PermissionException();
			pe.setSubMessage("Authentication is required.");
			throw pe;
		}
	}

	/**
	 * メールアドレスからユーザステータスを取得.
	 * ユーザ管理者権限がある場合のみ実行可。
	 * <p>
	 * <ul>
	 * <li>登録なし : Nothing</li>
	 * <li>仮登録 : Interim</li>
	 * <li>本登録 : Activated</li>
	 * <li>無効 : Revoked</li>
	 * </ul>
	 * </p>
	 * @param email メールアドレス
	 * @param reflexContext ReflexContext
	 * @return ユーザステータス
	 */
	public EntryBase getUserstatusByEmail(String email, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// ユーザ管理者またはグループ管理者かどうかチェック
		GroupUtil.checkUseradminOrGroupadmin(reflexContext.getAuth());
		// 入力チェック
		CheckUtil.checkNotNull(email, "Account");
		// ユーザステータス取得
		String account = UserUtil.editAccount(email);
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.getUserstatusByAccount(account, reflexContext);
	}

	/**
	 * ユーザステータス一覧を取得.
	 * ユーザ管理者権限がある場合のみ実行可。
	 * <p>
	 * <ul>
	 * <li>登録なし : Nothing</li>
	 * <li>仮登録 : Interim</li>
	 * <li>本登録 : Activated</li>
	 * <li>無効 : Revoked</li>
	 * </ul>
	 * </p>
	 * @param limitStr 一覧件数。nullの場合はデフォルト値。*の場合は制限なし。
	 * @param cursorStr カーソル
	 * @param reflexContext ReflexContext
	 * @return ユーザステータス一覧
	 */
	public FeedBase getUserstatusList(String limitStr, String cursorStr,
			ReflexContext reflexContext)
	throws IOException, TaggingException {
		String serviceName = reflexContext.getServiceName();
		// ユーザ管理者かどうかチェック
		GroupUtil.checkUseradmin(reflexContext.getAuth());

		Integer limit = null;
		boolean isNoLimit = false;
		if (StringUtils.isInteger(limitStr)) {
			limit = Integer.parseInt(limitStr);
		} else if (RequestParam.WILDCARD.equals(limitStr)) {
			isNoLimit = true;
		}

		// ユーザステータス一覧取得
		UserManager userManager = TaggingEnvUtil.getUserManager();
		if (!isNoLimit) {
			return userManager.getUserstatusList(limit, cursorStr, reflexContext);
		} else {
			String tmpCursorStr = cursorStr;
			List<EntryBase> entries = new ArrayList<EntryBase>();
			do {
				FeedBase tmpFeed = userManager.getUserstatusList(limit, tmpCursorStr,
						reflexContext);
				if (tmpFeed != null && tmpFeed.entry != null) {
					entries.addAll(tmpFeed.entry);
				}
				tmpCursorStr = TaggingEntryUtil.getCursorFromFeed(tmpFeed);
			} while (!StringUtils.isBlank(tmpCursorStr));
			if (entries.isEmpty()) {
				return null;
			} else {
				FeedBase feed = TaggingEntryUtil.createFeed(serviceName);
				feed.entry = entries;
				return feed;
			}
		}
	}

	/**
	 * ユーザ権限剥奪.
	 * @param email ユーザ名
	 * @param isDeleteGroups RevokedまたはCancelledに変更時、同時にグループを削除する場合true
	 * @param reflexContext ReflexContext
	 * @return 処理対象ユーザのトップエントリー
	 */
	public EntryBase revokeUser(String email, boolean isDeleteGroups, ReflexContext reflexContext)
	throws IOException, TaggingException {
		String serviceName = reflexContext.getServiceName();
		FeedBase feed = null;
		if (!StringUtils.isBlank(email)) {
			feed = TaggingEntryUtil.createFeed(serviceName);
			EntryBase entry = TaggingEntryUtil.createEntry(serviceName);
			entry.title = email;
			feed.addEntry(entry);
		}
		FeedBase retFeed = revokeUser(feed, isDeleteGroups, reflexContext);
		if (TaggingEntryUtil.isExistData(retFeed)) {
			return retFeed.entry.get(0);
		}
		return null;
	}

	/**
	 * ユーザ権限剥奪.
	 * @param feed アカウント(title)、またはUID(link selfのhref)
	 * @param isDeleteGroups RevokedまたはCancelledに変更時、同時にグループを削除する場合true
	 * @param reflexContext ReflexContext
	 * @return 処理対象ユーザのトップエントリー
	 */
	public FeedBase revokeUser(FeedBase feed, boolean isDeleteGroups, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// ユーザ管理者またはグループ管理者かどうかチェック
		GroupUtil.checkUseradminOrGroupadmin(reflexContext.getAuth());
		// ユーザを無効にする
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.revokeUser(feed, isDeleteGroups, reflexContext);
	}

	/**
	 * ユーザを有効にする.
	 * @param email ユーザ名
	 * @param reflexContext ReflexContext
	 * @return 処理対象ユーザのトップエントリー
	 */
	public EntryBase activateUser(String email, ReflexContext reflexContext)
	throws IOException, TaggingException {
		String serviceName = reflexContext.getServiceName();
		FeedBase feed = null;
		if (!StringUtils.isBlank(email)) {
			feed = TaggingEntryUtil.createFeed(serviceName);
			EntryBase entry = TaggingEntryUtil.createEntry(serviceName);
			entry.title = email;
			feed.addEntry(entry);
		}
		FeedBase retFeed = activateUser(feed, reflexContext);
		if (TaggingEntryUtil.isExistData(retFeed)) {
			return retFeed.entry.get(0);
		}
		return null;
	}

	/**
	 * ユーザを有効にする.
	 * @param feed アカウント(title)、またはUID(link selfのhref)
	 * @param reflexContext ReflexContext
	 * @return 処理対象ユーザのトップエントリー
	 */
	public FeedBase activateUser(FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// ユーザ管理者またはグループ管理者かどうかチェック
		GroupUtil.checkUseradminOrGroupadmin(reflexContext.getAuth());
		// ユーザを有効にする
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.activateUser(feed, reflexContext);
	}

	/**
	 * ユーザ退会.
	 * @param isDeleteGroups RevokedまたはCancelledに変更時、同時にグループを削除する場合true
	 * @param reflexContext ReflexContext
	 * @param req リクエスト
	 * @param resp レスポンス
	 * @return 処理対象ユーザのトップエントリー
	 */
	public EntryBase cancelUser(boolean isDeleteGroups, ReflexContext reflexContext, 
			ReflexRequest req, ReflexResponse resp)
	throws IOException, TaggingException {
		String serviceName = reflexContext.getServiceName();
		ReflexAuthentication auth = reflexContext.getAuth();
		RequestInfo requestInfo = reflexContext.getRequestInfo();
		ConnectionInfo connectionInfo = reflexContext.getConnectionInfo();

		// ログインしているかどうかチェック
		AclBlogic aclBlogic = new AclBlogic();
		if (!aclBlogic.isAuthUser(auth)) {
			PermissionException pe = new PermissionException();
			pe.setSubMessage("User login is required for cancelling user.");
			throw new PermissionException();
		}

		FeedBase feed = TaggingEntryUtil.createFeed(serviceName);
		EntryBase entry = TaggingEntryUtil.createEntry(serviceName);
		entry.title = auth.getAccount();
		feed.addEntry(entry);

		// ユーザを退会する
		// 本人が実行する処理だが、ユーザステータスは一般ユーザが更新できないため、SystemContext生成を行う。
		SystemContext systemContext = new SystemContext(auth,
				requestInfo, connectionInfo);
		UserManager userManager = TaggingEnvUtil.getUserManager();
		FeedBase retFeed = userManager.cancelUser(feed, isDeleteGroups, systemContext);
		if (TaggingEntryUtil.isExistData(retFeed)) {
			// セッションがあればクリアする。
			LoginLogoutBlogic loginLogoutBlogic = new LoginLogoutBlogic();
			loginLogoutBlogic.logout(req, resp);

			return retFeed.entry.get(0);
		}
		return null;
	}

	/**
	 * ユーザを削除する.
	 * @param account アカウント
	 * @param async 削除を非同期に行う場合true
	 * @param reflexContext ReflexContext
	 * @return 処理対象ユーザのトップエントリー
	 */
	public EntryBase deleteUser(String account, boolean async, ReflexContext reflexContext)
	throws IOException, TaggingException {
		String serviceName = reflexContext.getServiceName();
		FeedBase feed = null;
		if (!StringUtils.isBlank(account)) {
			feed = TaggingEntryUtil.createFeed(serviceName);
			EntryBase entry = TaggingEntryUtil.createEntry(serviceName);
			entry.title = account;
			feed.addEntry(entry);
		}
		FeedBase retFeed = deleteUser(feed, async, reflexContext);
		if (TaggingEntryUtil.isExistData(retFeed)) {
			return retFeed.entry.get(0);
		}
		return null;
	}

	/**
	 * ユーザを削除する.
	 * @param feed アカウント(title)、またはUID(link selfのhref)
	 * @param async 削除を非同期に行う場合true
	 * @param reflexContext ReflexContext
	 * @return 処理対象ユーザのトップエントリー
	 */
	public FeedBase deleteUser(FeedBase feed, boolean async, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// ユーザ管理者またはグループ管理者かどうかチェック
		GroupUtil.checkUseradminOrGroupadmin(reflexContext.getAuth());
		// ユーザ削除
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.deleteUser(feed, async, reflexContext);
	}

	/**
	 * ユーザのトップエントリーURIを取得.
	 * @param uid UID
	 * @return ユーザのトップエントリーURI
	 */
	public String getUserTopUriByUid(String uid) {
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.getUserTopUriByUid(uid);
	}

	/**
	 * ユーザトップエントリーからユーザステータスを取得
	 * @param userTopEntry ユーザトップエントリー
	 * @return ユーザステータス
	 */
	public String getUserStatusByUserTopEntry(EntryBase userTopEntry) {
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.getUserstatus(userTopEntry);
	}

	/**
	 * URIからUIDを取得します.
	 * @param uri URI
	 * @return UID
	 */
	public String getUidByUri(String uri) {
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.getUidByUri(uri);
	}

	/**
	 * UIDまたはアカウントの存在チェックを行い、UIDを返却する.
	 * <p>
	 * UIDで見つからない場合、アカウントとして検索する。
	 * アカウントはユーザ登録時と同じ規則({@link UserUtil#editAccount(String)})で変換してから検索する。
	 * </p>
	 * @param user UIDまたはアカウント
	 * @param systemContext SystemContext
	 * @return UID
	 */
	public String getUidByUser(String user, SystemContext systemContext)
	throws IOException, TaggingException {
		// UID検索
		EntryBase userTopEntry = getUserTopEntryByUid(user, systemContext);
		if (userTopEntry != null) {
			checkUserStatus(userTopEntry, user);
		} else {
			// アカウント検索
			// ユーザ登録時と同じ規則で変換してから検索する。(メールアドレスをそのまま指定できるようにするため)
			String account = UserUtil.editAccount(user);
			if (!StringUtils.isBlank(account)) {
				userTopEntry = getUserTopEntryByAccount(account, systemContext);
				if (userTopEntry != null) {
					checkUserStatus(userTopEntry, user);
				}
			}
		}
		String uid = null;
		if (userTopEntry != null) {
			uid = getUidByUri(userTopEntry.getMyUri());
		}
		if (StringUtils.isBlank(uid)) {
			throw new IllegalParameterException("The specified user does not exist. " + user);
		}
		return uid;
	}

	/**
	 * ユーザステータスチェック.
	 * Activated以外はエラーとする。
	 * @param userTopEntry ユーザトップエントリー
	 * @param user ユーザ (UIDまたはアカウント。ログ用。)
	 */
	private void checkUserStatus(EntryBase userTopEntry, String user) {
		// ユーザステータスチェック
		UserBlogic userBlogic = new UserBlogic();
		String userStatus = userBlogic.getUserStatusByUserTopEntry(userTopEntry);
		if (!Constants.USERSTATUS_ACTIVATED.equals(userStatus)) {
			throw new IllegalParameterException("The specified user is invalid. " + user);
		}
	}

	/**
	 * ２段階認証(TOTP)登録.
	 * @param req リクエスト
	 * @param reflexContext ReflexContext
	 * @return ２段階認証のための情報
	 */
	public FeedBase createTotp(ReflexRequest req, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// ログインしていない場合は認証エラー
		ReflexAuthentication auth = reflexContext.getAuth();
		checkAuth(auth);
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.createTotp(req, reflexContext);
	}

	/**
	 * ２段階認証(TOTP)削除.
	 * 自分以外のアカウント指定は、ユーザ管理者と、対象ユーザの更新権限を持つグループ管理者のみ可能。
	 * @param pAccount アカウント。指定がない場合は自分。
	 * @param req リクエスト
	 * @param reflexContext ReflexContext
	 * @return ２段階認証削除情報
	 */
	public FeedBase deleteTotp(String pAccount, ReflexRequest req, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// ログインしていない場合は認証エラー
		ReflexAuthentication auth = reflexContext.getAuth();
		checkAuth(auth);
		String account = auth.getAccount();
		String editAccount = editAccountParam(pAccount);
		if (isOtherUserAccount(editAccount, auth)) {
			checkManageOtherUserAuth(editAccount, reflexContext);
			account = editAccount;
		}
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.deleteTotp(account, reflexContext);
	}

	/**
	 * 自分以外の認証手段(２段階認証(TOTP)、Passkey)を管理できるかどうかチェックする.
	 * ２段階認証削除、Passkey一覧・削除で使用する。
	 * <ul>
	 *   <li>ユーザ管理者は、すべてのユーザを指定可能。</li>
	 *   <li>グループ管理者は、ユーザトップエントリーの更新権限があるユーザのみ指定可能。(revokeuserと同じ)
	 *       ただし、対象がサービス管理者またはユーザ管理者の場合は不可。</li>
	 * </ul>
	 * @param account 対象アカウント(変換後)
	 * @param reflexContext ReflexContext
	 * @throws PermissionException 権限がない場合
	 */
	private void checkManageOtherUserAuth(String account, ReflexContext reflexContext)
	throws IOException, TaggingException {
		ReflexAuthentication auth = reflexContext.getAuth();
		RequestInfo requestInfo = reflexContext.getRequestInfo();
		ConnectionInfo connectionInfo = reflexContext.getConnectionInfo();
		GroupUtil.checkUseradminOrGroupadmin(auth);
		AclBlogic aclBlogic = new AclBlogic();
		if (aclBlogic.isInTheGroup(auth, Constants.URI_GROUP_USERADMIN)) {
			return;
		}
		// グループ管理者の場合
		SystemContext systemContext = new SystemContext(auth, requestInfo, connectionInfo);
		String uid = getUidByAccount(account, systemContext);
		if (StringUtils.isBlank(uid)) {
			throw new IllegalParameterException("The user does not exist. " + account);
		}
		String userTopUri = getUserTopUriByUid(uid);
		aclBlogic.checkAcl(userTopUri, AclConst.ACL_TYPE_UPDATE, auth, requestInfo, connectionInfo);
		UserManager userManager = TaggingEnvUtil.getUserManager();
		List<String> groups = userManager.getGroupsByUid(uid, systemContext);
		if (groups != null && (groups.contains(Constants.URI_GROUP_ADMIN) ||
				groups.contains(Constants.URI_GROUP_USERADMIN))) {
			throw new PermissionException(auth.getUid(), userTopUri);
		}
	}

	/**
	 * ２段階認証(TOTP)参照.
	 * @param req リクエスト
	 * @param reflexContext ReflexContext
	 * @return ２段階認証情報
	 */
	public FeedBase getTotp(ReflexRequest req, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// ログインしていない場合は認証エラー
		ReflexAuthentication auth = reflexContext.getAuth();
		checkAuth(auth);
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.getTotp(req, reflexContext);
	}

	/**
	 * 信頼できる端末にセットする値の更新.
	 * @param auth 認証情報
	 * @param reflexContext ReflexContext
	 * @return ２段階認証情報
	 */
	public FeedBase changeTdid(ReflexRequest req, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// ログインしていない場合は認証エラー
		ReflexAuthentication auth = reflexContext.getAuth();
		checkAuth(auth);
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.changeTdid(auth, reflexContext);
	}

	/**
	 * 指定したURI配下のキーのエントリーで自分が署名していないものを取得.
	 * ただしすでにグループ参加状態のものは除く。
	 * @param uri 親キー
	 * @param reflexContext ReflexContext
	 * @return 親キー配下のエントリーで署名していないEntryリスト
	 */
	public FeedBase getNoGroupMember(String uri, ReflexContext reflexContext) 
	throws IOException, TaggingException {
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.getNoGroupMember(uri, reflexContext);
	}
	
	/**
	 * グループに参加登録する.
	 * グループ参加エントリーの登録処理。署名はなし。
	 * @param group グループ名
	 * @param selfid 自身のグループエイリアスのselfid (/_user/{UID}/group/{selfid})
	 * @param reflexContext ReflexContext
	 * @return グループエントリー
	 */
	public EntryBase addGroup(String group, String selfid, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// 認証情報のチェック
		ReflexAuthentication auth = reflexContext.getAuth();
		checkAuth(auth);
		// 入力チェック
		GroupUtil.checkGroupUri(group);
		String tmpSelfid = GroupUtil.checkGroupSelfid(selfid, group);
		
		UserManager userManager = TaggingEnvUtil.getUserManager();
		FeedBase retFeed = userManager.addGroup(group, tmpSelfid, null, reflexContext);
		return retFeed.entry.get(0);
	}
	
	/**
	 * 管理者によるグループ参加登録を行う.
	 * グループ参加エントリーの登録処理。署名はなし。
	 * @param group グループ名
	 * @param selfid 自身のグループエイリアスのselfid (/_user/{UID}/group/{selfid})
	 * @param feed UIDリスト(ユーザ管理者のみ指定可)
	 * @param reflexContext ReflexContext
	 * @return グループエントリー
	 */
	public FeedBase addGroupByAdmin(String group, String selfid, FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// ユーザ管理者またはグループ管理者かどうかチェック
		GroupUtil.checkUseradminOrGroupadmin(reflexContext.getAuth());
		// 入力チェック
		GroupUtil.checkGroupUri(group);
		String tmpSelfid = GroupUtil.checkGroupSelfid(selfid, group);
		CheckUtil.checkFeed(feed, false);
		CheckUtil.checkParentUri(feed, Constants.URI_USER);

		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.addGroup(group, tmpSelfid, feed, reflexContext);
	}

	/**
	 * グループに参加署名する.
	 * グループ作成者がユーザへの参加承認をしている状態の時、ユーザがグループに参加する。
	 * 自身のグループエイリアス作成(登録がない場合→再加入を想定)と、自身のグループエイリアスへの署名を行う。
	 * @param group グループキー
	 * @param selfid 自身のグループエイリアスのselfid (/_user/{UID}/group/{selfid}) 
	 *               指定がない場合はグループキーの一番下の階層の値
	 * @param reflexContext ReflexContext
	 * @return グループエントリー
	 */
	public EntryBase joinGroup(String group, String selfid, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// 認証情報のチェック
		ReflexAuthentication auth = reflexContext.getAuth();
		checkAuth(auth);
		// 入力チェック
		GroupUtil.checkGroupUri(group);
		String tmpSelfid = GroupUtil.checkGroupSelfid(selfid, group);

		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.joinGroup(group, tmpSelfid, reflexContext);
	}
	
	/**
	 * グループから退会する.
	 * グループエントリーの、自身のグループエイリアスを削除する。
	 * @param group グループ名
	 * @param reflexContext ReflexContext
	 * @return 退会したグループエントリー
	 */
	public EntryBase leaveGroup(String group, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// 認証情報のチェック
		ReflexAuthentication auth = reflexContext.getAuth();
		checkAuth(auth);
		// 入力チェック
		CheckUtil.checkNotNull(group, "group");
		
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.leaveGroup(group, reflexContext);
	}
	
	/**
	 * 管理者によるグループ退会処理.
	 * @param group グループ名
	 * @param feed UIDリスト(ユーザ管理者のみ指定可)
	 * @param reflexContext ReflexContext
	 * @return グループエントリー
	 */
	public FeedBase leaveGroupByAdmin(String group, FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// ユーザ管理者またはグループ管理者かどうかチェック
		GroupUtil.checkUseradminOrGroupadmin(reflexContext.getAuth());
		// 入力チェック
		GroupUtil.checkGroupUri(group);
		CheckUtil.checkFeed(feed, false);
		CheckUtil.checkParentUri(feed, Constants.URI_USER);
		
		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.removeGroup(group, feed, reflexContext);
	}

	/**
	 * 既存ユーザとソーシャルログインユーザの紐付けリクエスト.
	 * WSSE認証を行い、対象アカウントのメールアドレス宛に確認コードを送信する。
	 * この時点ではユーザ情報・セッション情報の更新は行わない。
	 * @param feed subtitleにOAuthプロバイダ、rightsにWSSE
	 * @param reflexContext ReflexContext
	 */
	public void mergeOAuthUser(FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// 未ログインはエラー
		ReflexAuthentication auth = reflexContext.getAuth();
		checkAuth(auth);
		// 引数のnullチェック
		CheckUtil.checkNotNull(feed, "parameter");
		String provider = feed.subtitle;
		String wsse = feed.rights;
		// 既存ユーザとソーシャルログインユーザの紐付けリクエスト処理
		OAuthManager oauthManager = TaggingEnvUtil.getOAuthManager();
		oauthManager.mergeUser(provider, wsse, reflexContext);
	}

	/**
	 * 既存ユーザとソーシャルログインユーザの紐付け実行.
	 * 確認コードを照合し、一致すれば紐付けを実行する。
	 * @param req リクエスト
	 * @param resp レスポンス
	 * @param verifyCode 確認コード
	 * @param reflexContext ReflexContext
	 * @return 更新後のユーザトップエントリー
	 */
	public EntryBase verifyMergeOAuthUser(ReflexRequest req, ReflexResponse resp,
			String verifyCode, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// 未ログインはエラー
		ReflexAuthentication auth = reflexContext.getAuth();
		checkAuth(auth);
		CheckUtil.checkNotNull(verifyCode, "verifyCode");
		OAuthManager oauthManager = TaggingEnvUtil.getOAuthManager();
		return oauthManager.verifyMergeUser(req, resp, verifyCode, reflexContext);
	}

	/**
	 * グループ管理者登録.
	 * @param feed ユーザ登録情報
	 * @param reflexContext ReflexContext
	 * @return グループエントリーリスト
	 */
	public FeedBase createGroupadmin(FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// ユーザ管理者かどうかチェック
		AclBlogic aclBlogic = new AclBlogic();
		aclBlogic.checkAuthedGroup(reflexContext.getAuth(), Constants.URI_GROUP_USERADMIN);

		UserManager userManager = TaggingEnvUtil.getUserManager();
		return userManager.createGroupadmin(feed, reflexContext);
	}

	/**
	 * グループ管理用グループの削除.
	 * @param feed グループ管理用グループ情報(複数指定可)
	 * @param async 削除を非同期に行う場合true
	 * @param reflexContext ReflexContext
	 */
	public void deleteGroupadmin(FeedBase feed, boolean async, ReflexContext reflexContext)
	throws IOException, TaggingException {
		// ユーザ管理者かどうかチェック
		AclBlogic aclBlogic = new AclBlogic();
		aclBlogic.checkAuthedGroup(reflexContext.getAuth(), Constants.URI_GROUP_USERADMIN);

		// グループ管理用グループ削除
		UserManager userManager = TaggingEnvUtil.getUserManager();
		userManager.deleteGroupadmin(feed, async, reflexContext);
	}

}
