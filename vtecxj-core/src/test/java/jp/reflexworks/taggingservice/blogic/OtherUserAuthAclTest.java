package jp.reflexworks.taggingservice.blogic;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import jp.reflexworks.atom.entry.Contributor;
import jp.reflexworks.atom.entry.EntryBase;
import jp.reflexworks.atom.entry.FeedBase;
import jp.reflexworks.atom.mapper.FeedTemplateMapper;
import jp.reflexworks.taggingservice.api.ConnectionInfo;
import jp.reflexworks.taggingservice.api.ReflexAuthentication;
import jp.reflexworks.taggingservice.api.ReflexContext;
import jp.reflexworks.taggingservice.api.ReflexEnv;
import jp.reflexworks.taggingservice.api.ReflexStatic;
import jp.reflexworks.taggingservice.api.RequestInfo;
import jp.reflexworks.taggingservice.auth.Authentication;
import jp.reflexworks.taggingservice.exception.IllegalParameterException;
import jp.reflexworks.taggingservice.exception.PermissionException;
import jp.reflexworks.taggingservice.model.RequestInfoImpl;
import jp.reflexworks.taggingservice.plugin.DatastoreManager;
import jp.reflexworks.taggingservice.plugin.PasskeyManager;
import jp.reflexworks.taggingservice.plugin.UserManager;
import jp.reflexworks.taggingservice.plugin.def.AclManagerDefault;
import jp.reflexworks.taggingservice.sys.SystemContext;
import jp.reflexworks.taggingservice.util.Constants;
import jp.reflexworks.taggingservice.util.TaggingEntryUtil;

/**
 * 自分以外の２段階認証(TOTP)削除、Passkey一覧・削除と、
 * 認証手段のエントリーの直接更新の権限チェックのテスト.
 * ACL判定(AclManagerDefault)は実際の処理を使い、データ検索のみ模擬する。
 */
public class OtherUserAuthAclTest {

	private static final String SERVICE = "testservice";
	private static final String GROUPADMIN1 = "/_group/$groupadmin_group1";
	private static final String GROUPADMIN2 = "/_group/$groupadmin_group2";
	private static final String UID_TARGET = "100";
	private static final String ACCOUNT_TARGET = "target";
	private static final String URI_TARGET = Constants.URI_USER + "/" + UID_TARGET;

	private static final RequestInfo REQUEST_INFO = new RequestInfoImpl(
			SERVICE, "127.0.0.1", null, null, Constants.DELETE, "/d/?_deletetotp");
	private static final ConnectionInfo CONNECTION_INFO = proxy(ConnectionInfo.class, (p, method, args) -> null);

	/** エントリーのACL (キー: URI) */
	private static final Map<String, List<Contributor>> acls = new HashMap<>();
	/** 対象ユーザの参加グループ */
	private static List<String> targetGroups;
	/** UserManager.deleteTotpに渡されたアカウント */
	private static String deletedAccount;
	/** PasskeyManagerの呼び出し内容 */
	private static String passkeyCall;

	@BeforeClass
	public static void setUpEnv() throws Exception {
		FeedTemplateMapper mapper = new FeedTemplateMapper(
				new String[]{"default{}", "article", " title"}, null, 30, "secretkey");
		AclManagerDefault aclManager = new AclManagerDefault();
		DatastoreManager datastoreManager = proxy(DatastoreManager.class, (p, method, args) -> {
			if ("getParentPathEntries".equals(method.getName())) {
				FeedBase feed = TaggingEntryUtil.createFeed(mapper);
				feed.entry = new ArrayList<>();
				for (String uri : TaggingEntryUtil.getParentPathUris((String)args[0])) {
					EntryBase entry = null;
					if (acls.containsKey(uri)) {
						entry = TaggingEntryUtil.createEntry(mapper);
						entry.setMyUri(uri);
						entry.contributor = new ArrayList<>(acls.get(uri));
					}
					feed.entry.add(entry);
				}
				return feed;
			}
			throw new UnsupportedOperationException(method.getName());
		});
		UserManager userManager = proxy(UserManager.class, (p, method, args) -> {
			switch (method.getName()) {
			case "getUidByAccount":
				return ACCOUNT_TARGET.equals(args[0]) ? UID_TARGET : null;
			case "getUserTopUriByUid":
				return Constants.URI_USER + "/" + args[0];
			case "getGroupsByUid":
				return targetGroups;
			case "deleteTotp":
				deletedAccount = (String)args[0];
				return null;
			default:
				throw new UnsupportedOperationException(method.getName());
			}
		});
		PasskeyManager passkeyManager = proxy(PasskeyManager.class, (p, method, args) -> {
			switch (method.getName()) {
			case "getPasskeys":
				passkeyCall = "get " + args[0];
				return null;
			case "deletePasskey":
				passkeyCall = "delete " + args[0] + " " + args[1];
				return null;
			default:
				throw new UnsupportedOperationException(method.getName());
			}
		});
		ReflexStatic.setEnv(proxy(ReflexEnv.class, (p, method, args) -> {
			switch (method.getName()) {
			case "getAclManager":
				return aclManager;
			case "getDatastoreManager":
				return datastoreManager;
			case "getUserManager":
				return userManager;
			case "getPasskeyManager":
				return passkeyManager;
			default:
				Class<?> type = method.getReturnType();
				if (type == boolean.class) {
					return false;
				}
				return type.isPrimitive() && type != void.class ? (Object)0 : null;
			}
		}));
	}

	@Before
	public void setUp() {
		acls.clear();
		deletedAccount = null;
		passkeyCall = null;
		targetGroups = Arrays.asList("/_group/group1");
		// adduserByGroupadminで登録されたユーザ
		acls.put(URI_TARGET, Arrays.asList(
				TaggingEntryUtil.getAclContributor(Constants.URI_GROUP_ADMIN, Constants.ACL_TYPE_CRUD),
				TaggingEntryUtil.getAclContributor(Constants.URI_GROUP_USERADMIN, Constants.ACL_TYPE_CRUD),
				TaggingEntryUtil.getAclContributor(UID_TARGET, Constants.ACL_TYPE_RETRIEVE),
				TaggingEntryUtil.getAclContributor(UID_TARGET, "CUD/"),
				TaggingEntryUtil.getAclContributor(GROUPADMIN1, Constants.ACL_TYPE_CRUD)));
	}

	@Test
	public void deleteTotp_groupadmin() throws Exception {
		deleteTotp(auth("1", GROUPADMIN1), ACCOUNT_TARGET);
		assertEquals(ACCOUNT_TARGET, deletedAccount);
	}

	@Test
	public void deleteTotp_otherGroupadmin() throws Exception {
		assertForbidden(auth("2", GROUPADMIN2));
	}

	@Test
	public void deleteTotp_generalUser() throws Exception {
		assertForbidden(auth("3", "/_group/group1"));
		assertForbidden(auth("3"));
	}

	@Test
	public void deleteTotp_groupadminAclRemoved() throws Exception {
		// revokeuserでisDeleteGroups=trueを指定した場合
		acls.put(URI_TARGET, Arrays.asList(
				TaggingEntryUtil.getAclContributor(Constants.URI_GROUP_USERADMIN, Constants.ACL_TYPE_CRUD)));
		assertForbidden(auth("1", GROUPADMIN1));
	}

	@Test
	public void deleteTotp_targetIsAdmin() throws Exception {
		for (String group : new String[]{Constants.URI_GROUP_ADMIN, Constants.URI_GROUP_USERADMIN}) {
			targetGroups = Arrays.asList("/_group/group1", group);
			assertForbidden(auth("1", GROUPADMIN1));
			// ユーザ管理者は可能
			deleteTotp(auth("9", Constants.URI_GROUP_USERADMIN), ACCOUNT_TARGET);
			assertEquals(ACCOUNT_TARGET, deletedAccount);
			deletedAccount = null;
		}
	}

	@Test
	public void deleteTotp_targetHasNoGroups() throws Exception {
		targetGroups = null;
		deleteTotp(auth("1", GROUPADMIN1), ACCOUNT_TARGET);
		assertEquals(ACCOUNT_TARGET, deletedAccount);
	}

	@Test
	public void deleteTotp_self() throws Exception {
		for (String account : new String[]{null, "", "account3"}) {
			deleteTotp(auth("3"), account);
			assertEquals("account3", deletedAccount);
			deletedAccount = null;
		}
	}

	@Test
	public void deleteTotp_notExist() throws Exception {
		try {
			deleteTotp(auth("1", GROUPADMIN1), "nobody");
			fail();
		} catch (IllegalParameterException e) {
			assertNull(deletedAccount);
		}
	}

	@Test
	public void directUpdate() throws Exception {
		AclBlogic aclBlogic = new AclBlogic();
		acls.put("/_passkey", Arrays.asList(
				TaggingEntryUtil.getAclContributor(Constants.URI_GROUP_ADMIN, Constants.ACL_TYPE_CRUD)));
		ReflexAuthentication admin = auth("8", Constants.URI_GROUP_ADMIN);
		ReflexAuthentication system =
				new SystemContext(auth(UID_TARGET), REQUEST_INFO, CONNECTION_INFO).getAuth();
		for (String uri : new String[]{URI_TARGET + "/totp", URI_TARGET + "/totp/child", URI_TARGET + "/totp_temp",
				URI_TARGET + "/trusted_device", URI_TARGET + "/passkey", URI_TARGET + "/passkey/#",
				URI_TARGET + "/passkey/cred", URI_TARGET + "/email_changed", "/_passkey/cred"}) {
			for (String action : new String[]{"C", "U", "D"}) {
				// 本人、グループ管理者、ユーザ管理者、未ログインは不可
				for (ReflexAuthentication auth : new ReflexAuthentication[]{auth(UID_TARGET),
						auth("1", GROUPADMIN1), auth("9", Constants.URI_GROUP_USERADMIN),
						new Authentication(null, null, null, null, SERVICE)}) {
					assertAclForbidden(uri, action, auth);
				}
				// サービス管理者は削除のみ可能
				if ("D".equals(action)) {
					aclBlogic.checkAcl(uri, action, admin, REQUEST_INFO, CONNECTION_INFO);
				} else {
					assertAclForbidden(uri, action, admin);
				}
				// 内部処理(SystemContext)は可能
				aclBlogic.checkAcl(uri, action, system, REQUEST_INFO, CONNECTION_INFO);
			}
			// 参照は従来通り
			aclBlogic.checkAcl(uri, "R", admin, REQUEST_INFO, CONNECTION_INFO);
			if (uri.startsWith(URI_TARGET)) {
				aclBlogic.checkAcl(uri, "R", auth("1", GROUPADMIN1), REQUEST_INFO, CONNECTION_INFO);
			}
		}
		// 認証手段以外のエントリーは従来通り
		for (String uri : new String[]{URI_TARGET, URI_TARGET + "/#", URI_TARGET + "/totp2", URI_TARGET + "/a/totp",
				URI_TARGET + "/passkey2", URI_TARGET + "/email"}) {
			for (String action : new String[]{"U", "D"}) {
				aclBlogic.checkAcl(uri, action, auth("1", GROUPADMIN1), REQUEST_INFO, CONNECTION_INFO);
				aclBlogic.checkAcl(uri, action, admin, REQUEST_INFO, CONNECTION_INFO);
				if (!uri.equals(URI_TARGET)) {
					aclBlogic.checkAcl(uri, action, auth(UID_TARGET), REQUEST_INFO, CONNECTION_INFO);
				}
			}
		}
	}

	private void assertAclForbidden(String uri, String action, ReflexAuthentication auth) throws Exception {
		try {
			new AclBlogic().checkAcl(uri, action, auth, REQUEST_INFO, CONNECTION_INFO);
			fail(uri + " " + action);
		} catch (PermissionException e) {
			// 期待通り
		}
	}

	@Test
	public void passkey_groupadmin() throws Exception {
		assertPasskeyAllowed(auth("1", GROUPADMIN1));
	}

	@Test
	public void passkey_useradmin() throws Exception {
		targetGroups = Arrays.asList(Constants.URI_GROUP_ADMIN);
		assertPasskeyAllowed(auth("9", Constants.URI_GROUP_USERADMIN));
	}

	@Test
	public void passkey_forbidden() throws Exception {
		assertPasskeyForbidden(auth("2", GROUPADMIN2));
		assertPasskeyForbidden(auth("3", "/_group/group1"));
		assertPasskeyForbidden(auth("3"));
	}

	@Test
	public void passkey_targetIsAdmin() throws Exception {
		for (String group : new String[]{Constants.URI_GROUP_ADMIN, Constants.URI_GROUP_USERADMIN}) {
			targetGroups = Arrays.asList("/_group/group1", group);
			assertPasskeyForbidden(auth("1", GROUPADMIN1));
		}
	}

	@Test
	public void passkey_self() throws Exception {
		for (String account : new String[]{null, "", "account3"}) {
			new UserBlogic().getPasskeys(account, context(auth("3")));
			assertEquals("get 3", passkeyCall);
			new UserBlogic().deletePasskey("cred", account, context(auth("3")));
			assertEquals("delete 3 cred", passkeyCall);
			passkeyCall = null;
			// 自分のPasskeyの全削除は不可
			try {
				new UserBlogic().deletePasskey("*", account, context(auth("3")));
				fail();
			} catch (IllegalParameterException e) {
				assertNull(passkeyCall);
			}
		}
	}

	@Test
	public void passkey_notExist() throws Exception {
		for (String group : new String[]{GROUPADMIN1, Constants.URI_GROUP_USERADMIN}) {
			try {
				new UserBlogic().deletePasskey("*", "nobody", context(auth("1", group)));
				fail();
			} catch (IllegalParameterException e) {
				assertNull(passkeyCall);
			}
		}
	}

	private void assertPasskeyAllowed(ReflexAuthentication auth) throws Exception {
		new UserBlogic().getPasskeys(ACCOUNT_TARGET, context(auth));
		assertEquals("get " + UID_TARGET, passkeyCall);
		for (String credentialId : new String[]{"cred", "*"}) {
			new UserBlogic().deletePasskey(credentialId, ACCOUNT_TARGET, context(auth));
			assertEquals("delete " + UID_TARGET + " " + credentialId, passkeyCall);
		}
	}

	private void assertPasskeyForbidden(ReflexAuthentication auth) throws Exception {
		try {
			new UserBlogic().getPasskeys(ACCOUNT_TARGET, context(auth));
			fail();
		} catch (PermissionException e) {
			assertNull(passkeyCall);
		}
		for (String credentialId : new String[]{"cred", "*"}) {
			try {
				new UserBlogic().deletePasskey(credentialId, ACCOUNT_TARGET, context(auth));
				fail();
			} catch (PermissionException e) {
				assertNull(passkeyCall);
			}
		}
	}

	private void deleteTotp(ReflexAuthentication auth, String account) throws Exception {
		new UserBlogic().deleteTotp(account, null, context(auth));
	}

	private ReflexContext context(ReflexAuthentication auth) {
		return proxy(ReflexContext.class, (p, method, args) ->
				switch (method.getName()) {
				case "getAuth" -> auth;
				case "getRequestInfo" -> REQUEST_INFO;
				case "getConnectionInfo" -> CONNECTION_INFO;
				default -> null;
				});
	}

	private void assertForbidden(ReflexAuthentication auth) throws Exception {
		try {
			deleteTotp(auth, ACCOUNT_TARGET);
			fail();
		} catch (PermissionException e) {
			assertNull(deletedAccount);
		}
	}

	private static ReflexAuthentication auth(String uid, String... groups) {
		Authentication auth = new Authentication("account" + uid, uid, "sid", Constants.AUTH_TYPE_SESSION, SERVICE);
		for (String group : groups) {
			auth.addGroup(group);
		}
		return auth;
	}

	@SuppressWarnings("unchecked")
	private static <T> T proxy(Class<T> type, InvocationHandler handler) {
		return (T)Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler);
	}
}
