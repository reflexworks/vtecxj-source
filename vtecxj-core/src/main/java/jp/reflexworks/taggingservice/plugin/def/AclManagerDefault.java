package jp.reflexworks.taggingservice.plugin.def;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jp.reflexworks.atom.entry.Contributor;
import jp.reflexworks.atom.entry.EntryBase;
import jp.reflexworks.atom.entry.FeedBase;
import jp.reflexworks.taggingservice.api.ConnectionInfo;
import jp.reflexworks.taggingservice.api.ReflexAuthentication;
import jp.reflexworks.taggingservice.api.RequestInfo;
import jp.reflexworks.taggingservice.blogic.AclBlogic;
import jp.reflexworks.taggingservice.blogic.AclConst;
import jp.reflexworks.taggingservice.blogic.DatastoreBlogic;
import jp.reflexworks.taggingservice.env.TaggingEnvUtil;
import jp.reflexworks.taggingservice.exception.PermissionException;
import jp.reflexworks.taggingservice.exception.TaggingException;
import jp.reflexworks.taggingservice.plugin.AclManager;
import jp.reflexworks.taggingservice.plugin.PasskeyManager;
import jp.reflexworks.taggingservice.plugin.UserManager;
import jp.reflexworks.taggingservice.sys.SystemContext;
import jp.reflexworks.taggingservice.sys.SystemUtil;
import jp.reflexworks.taggingservice.util.Constants;
import jp.reflexworks.taggingservice.util.ItemValueAclUtil;
import jp.reflexworks.taggingservice.util.LogUtil;
import jp.reflexworks.taggingservice.util.TaggingEntryUtil;
import jp.reflexworks.taggingservice.util.UserUtil;
import jp.sourceforge.reflex.util.StringUtils;

/**
 * ACL管理クラス.
 */
public class AclManagerDefault implements AclManager, AclConst {

	/**
	 * グループのエスケープ文字
	 */
	private static final Set<String> GROUP_ESCAPE_CHAR = new HashSet<String>();
	static {
		GROUP_ESCAPE_CHAR.add(".");
		GROUP_ESCAPE_CHAR.add("$");
		GROUP_ESCAPE_CHAR.add("/");
	}

	/**
	 * 認証手段のエントリー(２段階認証、Passkey、メールアドレス変更日時)とその配下のキー。
	 * Passkeyエントリーのエイリアス(/_passkey/{credentialId})を含む。
	 */
	private static final Pattern PATTERN_USER_AUTH_URI = Pattern.compile(
			"^(?:" + Constants.URI_USER + "/[^/]+(?:" +
			UserManagerDefaultConst.URI_LAYER_TOTP + "|" +
			UserManagerDefaultConst.URI_LAYER_TOTP_TEMP + "|" +
			UserManagerDefaultConst.URI_LAYER_TRUSTED_DEVICE + "|" +
			PasskeyManager.URI_LAYER_PASSKEY + "|" +
			UserManagerDefaultConst.URI_LAYER_EMAIL_CHANGED + ")(?:/.*)?|" +
			PasskeyManager.URI_PASSKEY + "/.+)$");

	/** ロガー. */
	private Logger logger = LoggerFactory.getLogger(this.getClass());

	/**
	 * 初期処理.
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
	 * 認可チェック
	 * @param uri キー (フィード検索や自動採番登録の場合、selfidはダミー(#)をセットする。)
	 * @param action C, R, U or D
	 * @param auth 認証情報
	 * @param requestInfo リクエスト情報
	 * @param connectionInfo コネクション情報
	 * @throws PermissionException 認可エラー
	 */
	public void checkAcl(String uri, String action,
			ReflexAuthentication auth,
			RequestInfo requestInfo, ConnectionInfo connectionInfo)
	throws IOException, TaggingException {
		SystemContext systemContext = new SystemContext(auth,
				requestInfo, connectionInfo);

		// システムユーザのチェック
		if (auth != null && SystemUtil.isSystem(auth)) {
			return;
		}
		// 削除処理でサービス管理者の場合OK
		boolean isServiceAdmin = isAuthedGroup(auth, Constants.URI_GROUP_ADMIN);
		if (ACL_TYPE_DELETE.equals(action) && isServiceAdmin) {
			return;
		}

		// ２段階認証・Passkey等の認証手段のエントリーは、直接の登録・更新・削除を認可しない。
		// (サービス管理者による削除は上の判定でOKとなる。)
		if (isUserAuthUpdate(uri, action)) {
			throw new PermissionException(auth.getUid(), uri);
		}

		AclBlogic aclBlogic = new AclBlogic();
		String parentPathUri = aclBlogic.cutDummySelfidUri(uri);
		boolean isMyLayer = uri.equals(parentPathUri);
		DatastoreBlogic datastoreBlogic = new DatastoreBlogic();
		FeedBase feed = datastoreBlogic.getParentPathEntries(parentPathUri, true,
				systemContext.getAuth(), requestInfo, connectionInfo);

		List<EntryBase> parentPathEntries = null;
		if (feed != null) {
			parentPathEntries = feed.entry;
		}

		// サービス管理者がルートURIを指定した場合
		if (TaggingEntryUtil.URI_ROOT.equals(uri) && isServiceAdmin) {
			if (ACL_TYPE_CREATE.equals(action)) {
				// 登録処理の場合OK
				return;
			} else if (ACL_TYPE_RETRIEVE.equals(action) &&
					(parentPathEntries == null || parentPathEntries.isEmpty())) {
				// 検索処理の場合、エントリーが存在しなければOK
				return;
			}
		}

		// ACLチェック
		if (!hasAuthority(uri, parentPathEntries, action, isMyLayer, auth)) {
			String uid = null;
			if (auth != null) {
				uid = auth.getUid();
			}

			if (logger.isTraceEnabled()) {
				StringBuilder sb = new StringBuilder();
				sb.append(LogUtil.getRequestInfoStr(requestInfo));
				sb.append("checkAcl.!hasAuthority [PermissionException] uid = ");
				sb.append(uid);
				String account = null;
				if (auth != null) {
					account = auth.getAccount();
				}
				sb.append(", account = ");
				sb.append(account);
				sb.append(", action = ");
				sb.append(action);
				sb.append(", uri = ");
				sb.append(uri);
				sb.append(", isExternal = ");
				boolean isExternal = false;
				if (auth != null) {
					isExternal = auth.isExternal();
				}
				sb.append(isExternal);
				logger.trace(sb.toString());
				if (parentPathEntries != null && parentPathEntries.size() > 0) {
					for (EntryBase parentPathEntry : parentPathEntries) {
						if (parentPathEntry != null) {
							StringBuilder sb2 = new StringBuilder();
							sb2.append(LogUtil.getRequestInfoStr(requestInfo));
							sb2.append("checkAcl.!hasAuthority [PermissionException] parentUri : ");
							sb2.append(parentPathEntry.getMyUri());
							sb2.append(", contributor : ");
							sb2.append(parentPathEntry.contributor);
							logger.trace(sb2.toString());
						} else {
							logger.trace(LogUtil.getRequestInfoStr(requestInfo) +
									"checkAcl.!hasAuthority [PermissionException] parentUri : null");
						}
					}
				} else {
					logger.trace(LogUtil.getRequestInfoStr(requestInfo) +
							"checkAcl.!hasAuthority [PermissionException] parentPathEntries is null.");
				}
				PermissionException e = new PermissionException(uid, uri);
				logger.trace(LogUtil.getRequestInfoStr(requestInfo) +
						"checkAcl.!hasAuthority [PermissionException]", e);
			}

			throw new PermissionException(uid, uri);
		}
	}

	/**
	 * 指定されたグループに参加しているかチェック.
	 * @param auth 認証情報
	 * @param groupUri グループ
	 * @throws PermissionException グループに参加していない場合
	 */
	public void checkAuthedGroup(ReflexAuthentication auth, String groupUri)
	throws PermissionException {
		if (!isAuthedGroup(auth, groupUri)) {
			PermissionException pe = new PermissionException();
			pe.setSubMessage("It has not joined the group : " + groupUri);
			throw new PermissionException();
		}
	}

	/**
	 * 指定されたグループに参加しているかどうか.
	 * @param auth 認証情報
	 * @param groupUri グループ
	 * @return 指定されたグループに参加している場合true
	 */
	public boolean isInTheGroup(ReflexAuthentication auth, String groupUri)
	throws IOException, TaggingException {
		return isAuthedGroup(auth, groupUri);
	}

	/**
	 * 自分自身の権限チェック
	 * <p>
	 * フィード検索を対象に、上位階層のACL権限があることを前提にチェックする。<br>
	 * <ul>
	 * <li>ACLの設定がない場合はtrueを返却する。</li>
	 * <li>ACLの設定があり、認証情報のACL設定がある場合はtrueを返却する。</li>
	 * <li>ACLの設定があり、認証情報のACL設定がない場合はfalseを返却する。</li>
	 * </ul>
	 * </p>
	 * @param entry Entry
	 * @param auth 認証情報
	 * @return 権限あり:true, 権限なし:false
	 */
	public boolean hasAuthoritySelf(EntryBase entry, ReflexAuthentication auth)
	throws IOException {
		// システムユーザのチェック
		if (auth != null && SystemUtil.isSystem(auth)) {
			return true;
		}
		// ACL設定がない場合はtrue
		if (entry == null || entry.contributor == null ||
				entry.contributor.size() == 0) {
			return true;
		}
		// ACL指定判定
		boolean hasAcl = false;
		for (Contributor contributor : entry.getContributor()) {
			if (contributor != null) {
				String urn = contributor.getUri();
				if (urn != null && urn.startsWith(Constants.URN_PREFIX_ACL)) {
					boolean ret = hasAuthority(contributor, ACL_TYPE_RETRIEVE, auth,
							true, entry, entry);
					if (ret) {
						return ret;
					}
					hasAcl = true;
				}
			}
		}
		// ACL指定があり、認証情報が認可されなければfalseを返却
		if (hasAcl) {
			return false;
		}
		return true;
	}

	/**
	 * contributorリストの中に、指定されたACL対象と権限(CRUD等のいずれか)の設定があるかどうかチェック.
	 * @param contributors contributorリスト
	 * @param aclUser ACL対象
	 * @param action C, R, U or D
	 * @return 指定されたACL対象と権限がある場合true
	 */
	public boolean hasAclUserAndType(List<Contributor> contributors,
			String aclUser, String action) {
		if (contributors == null || contributors.size() == 0 ||
				StringUtils.isBlank(aclUser) || StringUtils.isBlank(action)) {
			return false;
		}

		for (Contributor contributor : contributors) {
			String tmpUrn = contributor.uri;
			if (tmpUrn == null || !tmpUrn.startsWith(Constants.URN_PREFIX_ACL)) {
				continue;
			}
			String[] tmpUrnParts = tmpUrn.split("\\,");
			String tmpAclUser = getAclUserByUrn(tmpUrnParts);
			String tmpAclType = tmpUrnParts[IDX_ACLTYPE];
			if (aclUser.equals(tmpAclUser) && tmpAclType != null &&
					tmpAclType.indexOf(action) > -1) {
				return true;
			}
		}
		return false;
	}

	/**
	 * 権限チェック
	 * @param uri チェックする階層
	 * @param parentPathEntries 上位階層のEntryリスト
	 * @param action C, R, U or D
	 * @param pIsMyLayer 自Entryの場合true
	 * @param auth 認証情報
	 * @return 権限あり:true, 権限なし:false
	 * @throws IOException
	 */
	private boolean hasAuthority(String uri, List<EntryBase> parentPathEntries,
			String action, boolean pIsMyLayer, ReflexAuthentication auth)
	throws IOException {
		if (parentPathEntries != null && parentPathEntries.size() > 0) {
			boolean isMyLayer = pIsMyLayer;
			// 項目値によるACL(${項目名})の判定対象Entry
			// 自階層のEntryが存在する場合はその値で判定する。存在しない場合(登録・フィード検索)は値不明。
			EntryBase targetEntry = null;
			if (pIsMyLayer && isEntryOfUri(parentPathEntries.get(0), uri)) {
				targetEntry = parentPathEntries.get(0);
			}
			for (EntryBase entry : parentPathEntries) {
				// contributorをチェック
				boolean hasContributor = false;
				if (entry != null && entry.getContributor() != null &&
						entry.getContributor().size() > 0) {
					for (Contributor contributor : entry.getContributor()) {
						if (contributor == null) {
							continue;
						}
						// acl指定判定
						String urn = contributor.getUri();
						if (urn != null && urn.startsWith(Constants.URN_PREFIX_ACL)) {
							hasContributor = true;
							boolean ret = hasAuthority(contributor, action, auth,
									isMyLayer, entry, targetEntry);
							if (ret) {
								return ret;
							}
						}
					}
				}
				if (hasContributor) {
					return false;
				}
				if (isMyLayer) {
					isMyLayer = false;
				}
			}
		}

		return false;
	}

	/**
	 * 権限チェック
	 * @param contributor 権限情報
	 * @param action C, R, U or D
	 * @param auth 認証情報
	 * @param isMyLayer contributorが自エントリーのものである場合true。親階層のものである場合false。
	 * @param entry contributorのエントリー
	 * @param targetEntry 項目値によるACL(${項目名})の判定に使用するエントリー。値不明の場合null。
	 * @return 権限あり:true, 権限なし:false
	 */
	private boolean hasAuthority(Contributor contributor, String action,
			ReflexAuthentication auth, boolean isMyLayer, EntryBase entry,
			EntryBase targetEntry)
	throws IOException {
		if (contributor == null) {
			return false;
		}
		if (!ACL_TYPE_CREATE.equals(action) &&
				!ACL_TYPE_RETRIEVE.equals(action) &&
				!ACL_TYPE_UPDATE.equals(action) &&
				!ACL_TYPE_DELETE.equals(action)) {
			return false;
		}
		String tmpUrn = contributor.getUri();
		String[] urn = tmpUrn.split("\\,");
		int urnLen = urn.length;

		if (urnLen == IDX_ACLTYPE + 1) {
			// ログイン認証
			boolean isHit = hasAclUserAndType(auth, tmpUrn, action, isMyLayer, entry,
					targetEntry);
			if (isHit) {
				return true;
			}
		}

		return false;
	}

	/**
	 * 認可チェック
	 * 指定されたactionのACL Typeが設定されているかどうかチェックする
	 * @param auth 認証情報
	 * @param tmpUrn ContributorのURN
	 * @param action C, R, U or D
	 * @param isMyLayer contributorが自エントリーのものである場合true。親階層のものである場合false。
	 * @param entry tmpUrnのエントリー
	 * @param targetEntry 項目値によるACL(${項目名})の判定に使用するエントリー。値不明の場合null。
	 * @return 認可対象の場合true
	 */
	private boolean hasAclUserAndType(ReflexAuthentication auth, String tmpUrn,
			String action, boolean isMyLayer, EntryBase entry, EntryBase targetEntry)
	throws IOException {
		// システムユーザでUID設定なしの場合は認可OK
		if (auth != null && SystemUtil.isSystem(auth) && auth.getUid() == null) {
			return true;
		}

		String[] urn = tmpUrn.split("\\,");
		String aclUser = getAclUserByUrn(urn);
		String aclType = urn[IDX_ACLTYPE];

		if (isMyLayer) {
			// 自エントリーのACL設定かつ、Lオプションが指定されている場合は認可しない。
			if (aclType.indexOf(ACL_TYPE_LOW) > -1 &&
					aclType.indexOf(ACL_TYPE_OWN) == -1) {
				return false;
			}
		} else {
			// 上位エントリーのACL設定かつ、Oオプションが指定されている場合は認可しない。
			if (aclType.indexOf(ACL_TYPE_OWN) > -1 &&
					aclType.indexOf(ACL_TYPE_LOW) == -1) {
				return false;
			}
		}

		boolean isExternal = false;
		if (auth != null) {
			isExternal = auth.isExternal();
		}
		if (!StringUtils.isBlank(aclUser) && isItemValueAcl(aclUser)) {
			// 項目値によるACL (例: /_group/store_${deal.store_code})
			return hasItemValueAclType(auth, aclUser, urn, action, isExternal, targetEntry);
		}
		if (!StringUtils.isBlank(aclUser)) {
			if (isGroup(aclUser)) {
				// グループ指定
				if (isMatchAclGroup(auth, aclUser)) {
					return hasAclType(urn, action, isExternal);
				}

			} else {
				// ユーザ指定
				if (isMatchAclUser(auth, aclUser, entry)) {
					return hasAclType(urn, action, isExternal);
				}
			}
		}
		return false;
	}

	/**
	 * 項目値によるACL(${項目名})の認可チェック.
	 * <ul>
	 *   <li>グループ指定のみ有効。</li>
	 *   <li>判定対象Entryがある場合、${項目名}をEntryの値に置き換えたグループで判定する。
	 *       値がない(または不正な)場合は認可しない。</li>
	 *   <li>判定対象Entryがない(値不明)場合、参照(R)と登録(C)は${項目名}を任意の値とみなし、
	 *       いずれかの該当グループに参加していれば認可する。
	 *       参照は後続のEntryごとの判定で、登録は登録Entryの値による判定で絞り込む。
	 *       更新(U)・削除(D)は認可しない。</li>
	 * </ul>
	 * @param auth 認証情報
	 * @param aclUser ACL対象 (${項目名}を含む)
	 * @param urn ContributorのURNをカンマで分割したもの
	 * @param action C, R, U or D
	 * @param isExternal 外部からのアクセスの場合true
	 * @param targetEntry 判定対象Entry
	 * @return 認可対象の場合true
	 */
	private boolean hasItemValueAclType(ReflexAuthentication auth, String aclUser,
			String[] urn, String action, boolean isExternal, EntryBase targetEntry)
	throws IOException {
		if (!isGroup(aclUser)) {
			return false;
		}
		String groupUri = null;
		if (targetEntry == null) {
			if (!ACL_TYPE_RETRIEVE.equals(action) && !ACL_TYPE_CREATE.equals(action)) {
				return false;
			}
			groupUri = ItemValueAclUtil.toWildcard(aclUser);
		} else {
			groupUri = ItemValueAclUtil.resolve(aclUser, targetEntry, null);
		}
		if (groupUri == null) {
			return false;
		}
		if (isMatchAclGroup(auth, groupUri)) {
			return hasAclType(urn, action, isExternal);
		}
		return false;
	}

	/**
	 * 項目値によるACL(${項目名})指定かどうか.
	 * @param aclUser ACL対象
	 * @return 項目値によるACL指定の場合true
	 */
	private boolean isItemValueAcl(String aclUser) {
		return ItemValueAclUtil.isItemValueAcl(aclUser);
	}

	/**
	 * Entryが指定されたキーのものかどうか (キーまたはエイリアスが一致).
	 * @param entry Entry
	 * @param uri キー
	 * @return Entryが指定されたキーのものである場合true
	 */
	private boolean isEntryOfUri(EntryBase entry, String uri) {
		if (entry == null || uri == null) {
			return false;
		}
		if (uri.equals(entry.getMyUri())) {
			return true;
		}
		List<String> aliases = entry.getAlternate();
		return aliases != null && aliases.contains(uri);
	}

	/**
	 * 自分自身の権限チェック (項目値によるACLを考慮).
	 * <p>
	 * フィード検索を対象に、上位階層のACL権限があることを前提にチェックする。
	 * Entry自身にACLがある場合は {@link #hasAuthoritySelf(EntryBase, ReflexAuthentication)} と同じ。
	 * Entry自身にACLがなく、最も近い上位階層のACLに項目値によるACL(${項目名})が含まれる場合、
	 * そのACLをEntryの値で判定する。
	 * </p>
	 * @param entry Entry
	 * @param auth 認証情報
	 * @param requestInfo リクエスト情報
	 * @param connectionInfo コネクション情報
	 * @return 権限あり:true, 権限なし:false
	 */
	public boolean hasAuthoritySelf(EntryBase entry, ReflexAuthentication auth,
			RequestInfo requestInfo, ConnectionInfo connectionInfo)
	throws IOException, TaggingException {
		if (!hasAuthoritySelf(entry, auth)) {
			return false;
		}
		if (entry == null || (auth != null && SystemUtil.isSystem(auth))) {
			return true;
		}
		if (TaggingEntryUtil.getAcls(entry) != null &&
				!TaggingEntryUtil.getAcls(entry).isEmpty()) {
			// 自身のACLで判定済み
			return true;
		}
		String uri = entry.getMyUri();
		if (StringUtils.isBlank(uri)) {
			return true;
		}
		String parentUri = TaggingEntryUtil.removeLastSlash(TaggingEntryUtil.getParentUri(uri));
		EntryBase aclEntry = getNearestAclEntry(parentUri, auth, requestInfo, connectionInfo);
		if (aclEntry == null || !ItemValueAclUtil.hasItemValueAcl(aclEntry)) {
			return true;
		}
		for (Contributor contributor : aclEntry.getContributor()) {
			if (contributor != null && contributor.getUri() != null &&
					contributor.getUri().startsWith(Constants.URN_PREFIX_ACL)) {
				if (hasAuthority(contributor, ACL_TYPE_RETRIEVE, auth, false, aclEntry,
						entry)) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * 項目値によるACL(${項目名})の登録・更新チェック.
	 * <p>
	 * 登録・更新するEntryについて、最も近いACL(登録の場合は上位階層、更新の場合は自身を含む)に
	 * 項目値によるACLが含まれる場合、登録・更新後の値で認可チェックを行う。
	 * 更新前の値による認可チェックは {@link #checkAcl} で行う。
	 * </p>
	 * @param entry 登録・更新するEntry
	 * @param currentEntry 現在のEntry (登録の場合null)
	 * @param uri キー (自動採番登録の場合、selfidはダミー)
	 * @param action C or U
	 * @param auth 認証情報
	 * @param requestInfo リクエスト情報
	 * @param connectionInfo コネクション情報
	 * @throws PermissionException 認可エラー
	 */
	public void checkItemValueAcl(EntryBase entry, EntryBase currentEntry, String uri,
			String action,
			ReflexAuthentication auth, RequestInfo requestInfo, ConnectionInfo connectionInfo)
	throws IOException, TaggingException {
		if (entry == null || (auth != null && SystemUtil.isSystem(auth))) {
			return;
		}
		List<String> uris = new ArrayList<>();
		if (!StringUtils.isBlank(uri)) {
			uris.add(uri);
		} else if (!StringUtils.isBlank(entry.getMyUri())) {
			uris.add(entry.getMyUri());
		}
		List<String> aliases = entry.getAlternate();
		if (aliases != null) {
			for (String alias : aliases) {
				if (!uris.contains(alias)) {
					uris.add(alias);
				}
			}
		}
		for (String targetUri : uris) {
			// 登録の場合は上位階層、更新の場合は自身を含めて最も近いACLを取得
			EntryBase aclEntry = null;
			boolean isMyLayer = false;
			if (currentEntry != null && isEntryOfUri(currentEntry, targetUri) &&
					TaggingEntryUtil.getAcls(currentEntry) != null &&
					!TaggingEntryUtil.getAcls(currentEntry).isEmpty()) {
				aclEntry = currentEntry;
				isMyLayer = true;
			} else {
				String parentUri = TaggingEntryUtil.removeLastSlash(
						TaggingEntryUtil.getParentUri(targetUri));
				aclEntry = getNearestAclEntry(parentUri, auth, requestInfo, connectionInfo);
			}
			if (aclEntry == null || !ItemValueAclUtil.hasItemValueAcl(aclEntry)) {
				continue;
			}
			boolean isPermitted = false;
			for (Contributor contributor : aclEntry.getContributor()) {
				if (contributor == null || contributor.getUri() == null ||
						!contributor.getUri().startsWith(Constants.URN_PREFIX_ACL)) {
					continue;
				}
				String[] urn = contributor.getUri().split("\\,");
				if (urn.length != IDX_ACLTYPE + 1) {
					continue;
				}
				String aclUser = getAclUserByUrn(urn);
				boolean isHit = false;
				if (isItemValueAcl(aclUser)) {
					// 登録・更新後の値 (指定がない項目は現在の値)
					String groupUri = ItemValueAclUtil.resolve(aclUser, entry, currentEntry);
					boolean isExternal = auth != null && auth.isExternal();
					isHit = groupUri != null && isMatchAclGroup(auth, groupUri) &&
							hasAclType(urn, action, isExternal);
				} else {
					isHit = hasAuthority(contributor, action, auth, isMyLayer, aclEntry,
							null);
				}
				if (isHit) {
					isPermitted = true;
					break;
				}
			}
			if (!isPermitted) {
				String uid = auth != null ? auth.getUid() : null;
				PermissionException pe = new PermissionException(uid, targetUri);
				pe.setSubMessage("The item value is not permitted by ACL.");
				throw pe;
			}
		}
	}

	/**
	 * 匿名(`*`)での登録または更新を許可しているACLのキーを取得.
	 * @param uri 登録・更新するキー (自動採番の場合、selfidはダミー)
	 * @param auth 認証情報
	 * @param requestInfo リクエスト情報
	 * @param connectionInfo コネクション情報
	 * @return ACLが設定されているキー。匿名での登録・更新が許可されていない場合null。
	 */
	@Override
	public String getAnonymousWriteAclUri(String uri, ReflexAuthentication auth,
			RequestInfo requestInfo, ConnectionInfo connectionInfo)
	throws IOException, TaggingException {
		AclBlogic aclBlogic = new AclBlogic();
		String targetUri = aclBlogic.cutDummySelfidUri(uri);
		EntryBase aclEntry = getNearestAclEntry(targetUri, auth, requestInfo, connectionInfo);
		if (aclEntry == null) {
			return null;
		}
		boolean isMyLayer = targetUri.equals(uri) && isEntryOfUri(aclEntry, uri);
		boolean isExternal = auth != null && auth.isExternal();
		for (Contributor contributor : TaggingEntryUtil.getAcls(aclEntry)) {
			String urn = contributor.getUri();
			String[] urnParts = urn.split("\\,");
			if (urnParts.length != IDX_ACLTYPE + 1 ||
					!ACL_USER_ANY.equals(getAclUserByUrn(urnParts))) {
				continue;
			}
			if (hasAclType(urn, ACL_TYPE_CREATE, isMyLayer, isExternal) ||
					hasAclType(urn, ACL_TYPE_UPDATE, isMyLayer, isExternal)) {
				return aclEntry.getMyUri();
			}
		}
		return null;
	}

	/**
	 * 指定された階層とその上位階層のうち、最も近いACL設定のあるEntryを取得.
	 * @param uri 階層
	 * @param auth 認証情報
	 * @param requestInfo リクエスト情報
	 * @param connectionInfo コネクション情報
	 * @return 最も近いACL設定のあるEntry。ない場合null。
	 */
	private EntryBase getNearestAclEntry(String uri, ReflexAuthentication auth,
			RequestInfo requestInfo, ConnectionInfo connectionInfo)
	throws IOException, TaggingException {
		if (StringUtils.isBlank(uri)) {
			return null;
		}
		SystemContext systemContext = new SystemContext(auth, requestInfo, connectionInfo);
		DatastoreBlogic datastoreBlogic = new DatastoreBlogic();
		FeedBase feed = datastoreBlogic.getParentPathEntries(uri, true,
				systemContext.getAuth(), requestInfo, connectionInfo);
		if (feed == null || feed.entry == null) {
			return null;
		}
		for (EntryBase parentEntry : feed.entry) {
			if (parentEntry == null) {
				continue;
			}
			List<Contributor> acls = TaggingEntryUtil.getAcls(parentEntry);
			if (acls != null && !acls.isEmpty()) {
				return parentEntry;
			}
		}
		return null;
	}

	/**
	 * ACL対象がグループでない場合の、ACLチェック
	 * @param auth 認証情報
	 * @param aclUser ACL対象
	 * @param entry contributorのEntry
	 * @return 認可対象の場合true
	 */
	private boolean isMatchAclUser(ReflexAuthentication auth, String aclUser,
			EntryBase entry) {
		if (aclUser == null || aclUser.length() == 0) {
			return false;
		}
		if (aclUser.equals(ACL_USER_ANY)) {
			return true;	// anonymous
		}

		if (auth == null) {
			return false;
		}

		if (aclUser.equals(ACL_USER_LOGGEDIN) &&
				!StringUtils.isBlank(auth.getAccount()) &&
				!StringUtils.isBlank(auth.getUid())) {
			return true;	// login user
		}

		String uid = auth.getUid();
		String account = auth.getAccount();
		boolean match = isMatchAclUid(uid, aclUser, entry);
		if (!match) {
			match = isMatchAclAccount(account, aclUser);
		}
		return match;
	}

	/**
	 * ACL対象がUIDの場合のACLチェック
	 * @param uid UID
	 * @param aclUser ACL対象
	 * @param entry ACL指定Entry
	 * @return 認可対象の場合true
	 */
	private boolean isMatchAclUid(String uid, String aclUser, EntryBase entry) {
		if (StringUtils.isBlank(uid)) {
			return false;
		}
		if (aclUser.equals(ACL_USER_SELFALIAS)) {
			// "-"指定(selfまたはエイリアスのユーザトップエントリーのuidがログイン情報のuidと等しい)の場合
			List<String> tmpUids = getSelfAliasUids(entry);
			if (tmpUids == null) {
				return false;
			}
			for (String tmpUid : tmpUids) {
				if (uid.equals(tmpUid)) {
					return true;
				}
			}
			return false;
		}

		if (uid.equals(aclUser)) {	// 完全一致
			return true;
		}
		return false;
	}

	/**
	 * ACL対象がアカウントの場合のACLチェック
	 * @param account アカウント
	 * @param aclUser ACL対象
	 * @return 認可対象の場合true
	 */
	private boolean isMatchAclAccount(String account, String aclUser) {
		if (StringUtils.isBlank(account)) {
			return false;
		}

		// ワイルドカード指定を可能とする
		if (aclUser.startsWith(GROUP_WILDCARD)) {
			String tmpAclUser = aclUser.substring(1);
			if (tmpAclUser.endsWith(GROUP_WILDCARD)) {
				// 前・後方がワイルドカード
				tmpAclUser = editAccount(tmpAclUser.substring(0, tmpAclUser.length() - 1));
				return (account.indexOf(tmpAclUser) > -1);
			} else {
				// 前方がワイルドカード
				tmpAclUser = editAccount(tmpAclUser);
				return account.endsWith(tmpAclUser);
			}
		} else {
			if (aclUser.endsWith(GROUP_WILDCARD)) {
				// 後方がワイルドカード
				String tmpAclUser = editAccount(aclUser.substring(0, aclUser.length() - 1));
				return (account.indexOf(tmpAclUser) > -1);
			} else {
				// 完全一致
				String tmpAclUser = editAccount(aclUser);
				return account.equals(tmpAclUser);
			}
		}
	}

	/**
	 * アカウント指定について、メールアドレス指定も可能とする。
	 * @param account アカウント
	 * @return 整形したアカウント
	 */
	private String editAccount(String account) {
		return UserUtil.editAccount(account);
	}

	/**
	 * ACL対象がグループの場合のACLチェック
	 * @param auth 認証情報
	 * @param aclUser グループ
	 * @return 認可対象の場合true
	 */
	private boolean isMatchAclGroup(ReflexAuthentication auth, String aclUser)
	throws IOException {
		if (auth == null || !isGroup(aclUser)) {
			return false;
		}
		// グループチェック
		if (isAuthedGroup(auth, aclUser)) {
			return true;
		}
		return false;	// グループ認証失敗
	}

	/**
	 * 認証手段のエントリーの直接更新かどうか.
	 * <p>
	 * 対象は２段階認証、Passkey、メールアドレス変更日時(Passkey登録の待機時間の判定に使用)。
	 * これらのエントリーは、本人確認や対象ユーザのチェックを行う専用の処理(_createtotp、_deletepasskey等)
	 * からのみ更新できるようにするため、直接の登録・更新・削除を対象とする。
	 * 専用の処理は、チェック後にSystemContextで更新すること。
	 * </p>
	 * @param uri キー
	 * @param action C, R, U or D
	 * @return 認証手段のエントリーの直接更新の場合true
	 */
	private boolean isUserAuthUpdate(String uri, String action) {
		return uri != null && !ACL_TYPE_RETRIEVE.equals(action) &&
				PATTERN_USER_AUTH_URI.matcher(uri).matches();
	}

	/**
	 * 指定されたグループに参加しているかどうかチェック.
	 * <p>
	 * ワイルドカード対応<br>
	 * "*"をワイルドカードとする。
	 * </p>
	 * @param auth 認証情報
	 * @param groupUri グループ
	 * @return 指定されたグループに参加している場合true
	 */
	private boolean isAuthedGroup(ReflexAuthentication auth, String groupUri) {
		if (auth == null) {
			return false;
		}
		// システム権限はtrue
		if (SystemUtil.isSystem(auth)) {
			return true;
		}
		if (StringUtils.isBlank(groupUri) ||
				auth.getGroups() == null || auth.getGroups().isEmpty()) {
			return false;
		}
		List<String> groups = auth.getGroups();
		if (groupUri.indexOf(GROUP_WILDCARD) == -1) {
			// 完全一致判定
			if (groups.contains(groupUri)) {
				return true;
			}
		} else {
			// ワイルドカード使用
			String patternStr = convertGroupPattern(groupUri);
			Pattern pattern = Pattern.compile(patternStr);
			for (String groupStr : groups) {
				Matcher matcher = pattern.matcher(groupStr);
				if (matcher.matches()) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * 指定されたactionのACL Typeが設定されているかどうかチェック
	 * (NotificationUtilで使用されていたメソッド)
	 * @param urn Contributorに指定されたuri
	 * @param action C, R, U or D
	 * @param isMyLayer 自エントリーの場合true
	 * @param isExternal Externalのみの場合true
	 */
	private boolean hasAclType(String urn, String action, boolean isMyLayer,
			boolean isExternal) {
		if (urn == null || action == null || !urn.startsWith(Constants.URN_PREFIX_ACL)) {
			return false;
		}
		String[] urnParts = urn.split("\\,");
		String aclType = urnParts[IDX_ACLTYPE];

		if (isMyLayer) {
			// 自エントリーのACL設定かつ、Lオプションのみが指定されている場合は認可しない。
			if (aclType.indexOf(ACL_TYPE_LOW) > -1 &&
					aclType.indexOf(ACL_TYPE_OWN) == -1) {
				return false;
			}
		} else {
			// 上位エントリーのACL設定かつ、Oオプションのみが指定されている場合は認可しない。
			if (aclType.indexOf(ACL_TYPE_OWN) > -1 &&
					aclType.indexOf(ACL_TYPE_LOW) == -1) {
				return false;
			}
		}

		return hasAclType(urnParts, action, isExternal);
	}

	/**
	 * 指定されたactionのACL Typeが設定されているかどうかチェック
	 */
	private boolean hasAclType(String[] urn, String action, boolean isExternal) {
		boolean ret = false;
		boolean checkE = false;
		if (urn != null && urn.length > IDX_ACLTYPE) {
			int len = urn[IDX_ACLTYPE].length();
			for (int i = 0; i < len; i++) {
				String t = urn[IDX_ACLTYPE].substring(i, i + 1);
				if (action.equals(t)) {
					ret = true;
				} else if (ACL_TYPE_EXTERNAL.equals(t)) {
					checkE = true;
				}
			}
		}

		if (checkE && !isExternal) {
			ret = false;
		}

		return ret;
	}

	/**
	 * グループを正規表現に編集
	 * @param str グループ文字列
	 * @return 正規表現にした文字列
	 */
	private String convertGroupPattern(String str) {
		if (StringUtils.isBlank(str)) {
			return str;
		}
		StringBuilder sb = new StringBuilder();
		int len = str.length();
		for (int i = 0; i < len; i++) {
			String chr = str.substring(i, i + 1);
			if (GROUP_WILDCARD.equals(chr)) {
				sb.append(".*");
			} else if (GROUP_ESCAPE_CHAR.contains(chr)) {
				sb.append("\\");
				sb.append(chr);
			} else {
				sb.append(chr);
			}
		}
		return sb.toString();
	}

	/**
	 * ACL対象がグループかどうか判定
	 * @param aclUser ACL対象
	 * @return ACL対象がグループの場合true
	 */
	private boolean isGroup(String aclUser) {
		if (aclUser != null && aclUser.startsWith("/")) {
			return true;
		}
		return false;
	}

	/**
	 * Contributorのuriのうち、カンマ以降(,CRUDAE)を除いたurnからACLユーザ名を取得します.
	 * @param urnParts Contributorのuriのうち、カンマ以降(,CRUDAE)を除いたurn
	 * @return ACLユーザ名
	 */
	private String getAclUserByUrn(String[] urnParts) {
		if (urnParts == null || urnParts.length < AclConst.IDX_ID + 1) {
			return null;
		}
		String urn = urnParts[AclConst.IDX_ID];
		if (urn != null && urn.startsWith(Constants.URN_PREFIX_ACL)) {
			return urn.substring(Constants.URN_PREFIX_ACL.length());
		}
		return null;
	}

	/**
	 * エントリーに含まれるlink selfとエイリアスからUIDを取得.
	 * @param entry エントリー
	 * @return UIDリスト
	 */
	private List<String> getSelfAliasUids(EntryBase entry) {
		if (entry == null) {
			return null;
		}

		UserManager userManager = TaggingEnvUtil.getUserManager();
		List<String> users = new ArrayList<String>();
		// ID
		String idUri = TaggingEntryUtil.getUriById(entry.id);
		String uid = userManager.getUidByUri(idUri);
		if (!StringUtils.isBlank(uid)) {
			users.add(uid);
		}
		// エイリアス
		List<String> aliases = entry.getAlternate();
		if (aliases != null) {
			for (String alias : aliases) {
				uid = userManager.getUidByUri(alias);
				if (!StringUtils.isBlank(uid)) {
					users.add(uid);
				}
			}
		}
		return users;
	}

}
