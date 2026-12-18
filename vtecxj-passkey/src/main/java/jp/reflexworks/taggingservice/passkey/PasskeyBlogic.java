package jp.reflexworks.taggingservice.passkey;

import java.io.IOException;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.json.JSONArray;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.webauthn4j.WebAuthnManager;
import com.webauthn4j.credential.CredentialRecordImpl;
import com.webauthn4j.data.AuthenticationData;
import com.webauthn4j.data.AuthenticationParameters;
import com.webauthn4j.data.AuthenticatorTransport;
import com.webauthn4j.data.PublicKeyCredentialParameters;
import com.webauthn4j.data.PublicKeyCredentialType;
import com.webauthn4j.data.RegistrationData;
import com.webauthn4j.data.RegistrationParameters;
import com.webauthn4j.data.attestation.authenticator.AAGUID;
import com.webauthn4j.data.attestation.authenticator.AttestedCredentialData;
import com.webauthn4j.data.attestation.authenticator.AuthenticatorData;
import com.webauthn4j.data.attestation.authenticator.COSEKey;
import com.webauthn4j.data.attestation.statement.COSEAlgorithmIdentifier;
import com.webauthn4j.data.attestation.statement.NoneAttestationStatement;
import com.webauthn4j.data.client.CollectedClientData;
import com.webauthn4j.data.client.Origin;
import com.webauthn4j.data.client.challenge.DefaultChallenge;
import com.webauthn4j.data.extension.authenticator.AuthenticationExtensionAuthenticatorOutput;
import com.webauthn4j.data.extension.authenticator.RegistrationExtensionAuthenticatorOutput;
import com.webauthn4j.server.ServerProperty;
import com.webauthn4j.util.exception.WebAuthnException;
import com.webauthn4j.verifier.exception.MaliciousCounterValueException;

import tools.jackson.core.JacksonException;

import jp.reflexworks.atom.entry.EntryBase;
import jp.reflexworks.atom.entry.FeedBase;
import jp.reflexworks.servlet.HttpStatus;
import jp.reflexworks.taggingservice.api.ReflexAuthentication;
import jp.reflexworks.taggingservice.api.ReflexContext;
import jp.reflexworks.taggingservice.api.ReflexRequest;
import jp.reflexworks.taggingservice.api.ReflexResponse;
import jp.reflexworks.taggingservice.api.RequestInfo;
import jp.reflexworks.taggingservice.blogic.LoginLogoutBlogic;
import jp.reflexworks.taggingservice.blogic.SecurityBlogic;
import jp.reflexworks.taggingservice.blogic.SessionBlogic;
import jp.reflexworks.taggingservice.env.TaggingEnvUtil;
import jp.reflexworks.taggingservice.exception.AuthenticationException;
import jp.reflexworks.taggingservice.exception.IllegalParameterException;
import jp.reflexworks.taggingservice.exception.InvalidServiceSettingException;
import jp.reflexworks.taggingservice.exception.NoExistingEntryException;
import jp.reflexworks.taggingservice.exception.TaggingException;
import jp.reflexworks.taggingservice.plugin.RequestResponseManager;
import jp.reflexworks.taggingservice.plugin.UserManager;
import jp.reflexworks.taggingservice.plugin.def.UserManagerDefaultConst;
import jp.reflexworks.taggingservice.provider.ProviderUtil;
import jp.reflexworks.taggingservice.servlet.TaggingServletUtil;
import jp.reflexworks.taggingservice.sys.SystemContext;
import jp.reflexworks.taggingservice.util.Constants;
import jp.reflexworks.taggingservice.util.LogUtil;
import jp.reflexworks.taggingservice.util.TaggingEntryUtil;
import jp.reflexworks.taggingservice.util.VerifyMailUtil;
import jp.sourceforge.reflex.util.DateUtil;
import jp.sourceforge.reflex.util.StringUtils;

/**
 * Passkey ビジネスロジック.
 * 登録(ログイン済みユーザ)とログイン(未ログイン)の処理本体。
 */
public class PasskeyBlogic {

	/** WebAuthn 検証 (スレッドセーフ)。attestationは"none"のため機種証明の検証は行わない。 */
	private static final WebAuthnManager WEBAUTHN_MANAGER =
			WebAuthnManager.createNonStrictWebAuthnManager(PasskeyUtil.getObjectConverter());

	/** 許可する公開鍵アルゴリズム (ES256、RS256) */
	private static final List<PublicKeyCredentialParameters> PUB_KEY_CRED_PARAMS = List.of(
			new PublicKeyCredentialParameters(PublicKeyCredentialType.PUBLIC_KEY,
					COSEAlgorithmIdentifier.ES256),
			new PublicKeyCredentialParameters(PublicKeyCredentialType.PUBLIC_KEY,
					COSEAlgorithmIdentifier.RS256));

	/** ロガー. */
	private Logger logger = LoggerFactory.getLogger(this.getClass());

	// ========== 登録 (ログイン済みユーザ) ==========

	/**
	 * Passkey登録の確認コードをメール送信.
	 * @param feed メールのタイトル・本文 (任意)
	 * @param reflexContext ReflexContext
	 */
	public void sendVerifyCode(FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException {
		String serviceName = reflexContext.getServiceName();
		RequestInfo requestInfo = reflexContext.getRequestInfo();
		SystemContext systemContext = createSystemContext(reflexContext);
		String uid = reflexContext.getUid();
		UserManager userManager = TaggingEnvUtil.getUserManager();
		String userTopUri = userManager.getUserTopUriByUid(uid);

		PasskeyUtil.checkEnabled(serviceName);
		// 登録数チェック
		checkMax(getPasskeyEntries(userTopUri, systemContext), serviceName);
		// メールアドレスの登録チェック、メールアドレス変更直後のチェック
		EntryBase userTopEntry = userManager.getUserTopEntryByUid(uid, systemContext);
		String email = getEmailForRegister(userTopEntry);
		checkEmailChangeWait(userTopUri, systemContext);

		// メール設定
		EntryBase reqEntry = null;
		if (feed != null && feed.entry != null && !feed.entry.isEmpty()) {
			reqEntry = feed.entry.get(0);
		}
		EntryBase mailEntry = VerifyMailUtil.getMailEntry(reqEntry,
				PasskeyConst.URI_SETTINGS_PASSKEYVERIFY, systemContext);
		if (mailEntry == null) {
			throw new InvalidServiceSettingException("There is no mail setting. (passkeyverify)");
		}

		// 確認コードを発行し、キャッシュに登録 (上書き)。有効時間はRXIDと同じ。
		String verifyCode = VerifyMailUtil.createVerifyCode(serviceName);
		int expireSec = VerifyMailUtil.getVerifyExpireSec(serviceName);
		systemContext.setCacheString(PasskeyUtil.getVerifyCodeCacheUri(uid), verifyCode,
				expireSec);
		systemContext.setCacheLong(PasskeyUtil.getVerifyErrorCountCacheUri(uid), 0,
				expireSec);

		// メール本文の置換
		VerifyMailUtil.replaceMailBody(mailEntry, UserManagerDefaultConst.REPLACE_REGEX_VERIFY,
				verifyCode);
		VerifyMailUtil.replaceMailBody(mailEntry, UserManagerDefaultConst.REPLACE_REGEX_ACCOUNT,
				userTopEntry.title);

		if (logger.isDebugEnabled()) {
			logger.debug(LogUtil.getRequestInfoStr(requestInfo) +
					"[sendVerifyCode] sendMail. uid=" + uid);
		}
		systemContext.sendMail(mailEntry, email, null);
	}

	/**
	 * Passkey登録オプションを取得.
	 * @param feed feed.titleに確認コード
	 * @param reflexContext ReflexContext
	 * @return 登録オプション (entry.summaryにJSON文字列)
	 */
	public FeedBase getRegisterOptions(FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException {
		String serviceName = reflexContext.getServiceName();
		ReflexAuthentication auth = reflexContext.getAuth();
		SystemContext systemContext = createSystemContext(reflexContext);
		String uid = reflexContext.getUid();
		UserManager userManager = TaggingEnvUtil.getUserManager();
		String userTopUri = userManager.getUserTopUriByUid(uid);

		PasskeyUtil.checkEnabled(serviceName);
		// 登録数チェック
		List<EntryBase> passkeyEntries = getPasskeyEntries(userTopUri, systemContext);
		checkMax(passkeyEntries, serviceName);
		// メールアドレスの登録チェック、メールアドレス変更直後のチェック
		EntryBase userTopEntry = userManager.getUserTopEntryByUid(uid, systemContext);
		getEmailForRegister(userTopEntry);
		checkEmailChangeWait(userTopUri, systemContext);

		// 確認コードによる再認証
		String verifyCode = feed != null ? feed.title : null;
		checkVerifyCode(uid, verifyCode, auth, systemContext);

		// ユーザハンドル。未発行の場合は生成する。(この時点ではBDBに登録しない)
		EntryBase userHandleEntry = systemContext.getEntry(
				PasskeyUtil.getUserHandleUri(userTopUri), false);
		String userHandle = PasskeyUtil.getUserHandle(userHandleEntry);
		if (StringUtils.isBlank(userHandle)) {
			userHandle = PasskeyUtil.createRandomBase64Url();
		}

		// challengeを生成し、キャッシュに登録 (上書き)
		String challenge = PasskeyUtil.createRandomBase64Url();
		int expireSec = PasskeyUtil.getChallengeExpireSec(serviceName);
		systemContext.setCacheString(PasskeyUtil.getRegisterChallengeCacheUri(uid),
				PasskeyUtil.toRegisterChallengeJson(challenge, userHandle), expireSec);

		// 登録オプション
		String account = auth.getAccount();
		JSONObject rp = new JSONObject();
		rp.put("id", PasskeyUtil.getRpId(serviceName));
		rp.put("name", PasskeyUtil.getRpName(serviceName));
		JSONObject user = new JSONObject();
		user.put("id", userHandle);
		user.put("name", account);
		user.put("displayName", account);
		JSONArray pubKeyCredParams = new JSONArray();
		for (PublicKeyCredentialParameters param : PUB_KEY_CRED_PARAMS) {
			JSONObject p = new JSONObject();
			p.put("type", param.getType().getValue());
			p.put("alg", param.getAlg().getValue());
			pubKeyCredParams.put(p);
		}
		JSONArray excludeCredentials = new JSONArray();
		for (EntryBase passkeyEntry : passkeyEntries) {
			String credentialId = getCredentialIdByUri(passkeyEntry.getMyUri());
			if (credentialId == null) {
				continue;
			}
			JSONObject exclude = new JSONObject();
			exclude.put("type", PublicKeyCredentialType.PUBLIC_KEY.getValue());
			exclude.put("id", credentialId);
			PasskeyUtil.PasskeySummary summary = PasskeyUtil.parseSummaryJson(passkeyEntry.summary);
			if (!summary.transports.isEmpty()) {
				exclude.put("transports", new JSONArray(summary.transports));
			}
			excludeCredentials.put(exclude);
		}
		JSONObject authenticatorSelection = new JSONObject();
		authenticatorSelection.put("residentKey", "required");
		authenticatorSelection.put("requireResidentKey", true);
		authenticatorSelection.put("userVerification", "required");

		JSONObject options = new JSONObject();
		options.put("rp", rp);
		options.put("user", user);
		options.put("challenge", challenge);
		options.put("pubKeyCredParams", pubKeyCredParams);
		options.put("timeout", (long)expireSec * 1000L);
		options.put("excludeCredentials", excludeCredentials);
		options.put("authenticatorSelection", authenticatorSelection);
		options.put("attestation", "none");

		return createSummaryFeed(options.toString(), serviceName);
	}

	/**
	 * Passkey登録.
	 * @param feed entry.titleに表示名(任意)、entry.summaryに登録レスポンス(JSON文字列)
	 * @param reflexContext ReflexContext
	 * @return 登録したPasskeyエントリー (公開鍵を除く)
	 */
	public FeedBase createPasskey(FeedBase feed, ReflexContext reflexContext)
	throws IOException, TaggingException {
		String serviceName = reflexContext.getServiceName();
		RequestInfo requestInfo = reflexContext.getRequestInfo();
		SystemContext systemContext = createSystemContext(reflexContext);
		String uid = reflexContext.getUid();
		UserManager userManager = TaggingEnvUtil.getUserManager();
		String userTopUri = userManager.getUserTopUriByUid(uid);

		PasskeyUtil.checkEnabled(serviceName);

		// 入力チェック
		if (feed == null || feed.entry == null || feed.entry.isEmpty() ||
				feed.entry.get(0) == null || StringUtils.isBlank(feed.entry.get(0).summary)) {
			throw new IllegalParameterException("The registration response is required.");
		}
		EntryBase reqEntry = feed.entry.get(0);
		String title = reqEntry.title;
		if (title != null && title.length() > PasskeyConst.TITLE_MAX_LEN) {
			throw new IllegalParameterException("The title is too long. (max " +
					PasskeyConst.TITLE_MAX_LEN + ")");
		}

		// challengeを取得・削除 (1回のみ使用可能)
		String registerChallengeUri = PasskeyUtil.getRegisterChallengeCacheUri(uid);
		String[] challengeAndUserHandle = PasskeyUtil.parseRegisterChallengeJson(
				systemContext.getCacheString(registerChallengeUri));
		if (challengeAndUserHandle == null ||
				!systemContext.deleteCacheString(registerChallengeUri)) {
			throw new IllegalParameterException("Passkey registration has timed out.");
		}
		String challenge = challengeAndUserHandle[0];
		String userHandle = challengeAndUserHandle[1];

		// attestationの検証
		ServerProperty serverProperty = createServerProperty(challenge, serviceName);
		RegistrationParameters registrationParameters = new RegistrationParameters(
				serverProperty, PUB_KEY_CRED_PARAMS, true, true);
		RegistrationData registrationData = null;
		try {
			registrationData = WEBAUTHN_MANAGER.verifyRegistrationResponseJSON(
					reqEntry.summary, registrationParameters);
		} catch (WebAuthnException | IllegalArgumentException | JacksonException e) {
			// JacksonException : JSON・Base64URLの形式不正 (webauthn4jはJSON解析エラーをラップせずに投げる)
			if (logger.isInfoEnabled()) {
				logger.info(LogUtil.getRequestInfoStr(requestInfo) +
						"[createPasskey] verification failed. uid=" + uid + ", " +
						e.getClass().getSimpleName() + ": " + e.getMessage());
			}
			throw new IllegalParameterException("Passkey verification failed.");
		}
		AuthenticatorData<RegistrationExtensionAuthenticatorOutput> authenticatorData =
				registrationData.getAttestationObject().getAuthenticatorData();
		AttestedCredentialData attestedCredentialData =
				authenticatorData.getAttestedCredentialData();
		if (attestedCredentialData == null) {
			throw new IllegalParameterException("Passkey verification failed.");
		}
		String credentialId = PasskeyUtil.encodeBase64Url(
				attestedCredentialData.getCredentialId());
		PasskeyUtil.checkCredentialId(credentialId);

		// 登録済みチェック
		String alias = PasskeyUtil.getPasskeyAlias(credentialId);
		if (systemContext.getEntry(alias, false) != null) {
			throw new IllegalParameterException("The passkey is already registered.");
		}
		// 登録数チェック
		checkMax(getPasskeyEntries(userTopUri, systemContext), serviceName);
		// /_passkey フォルダがない場合は作成する。(機能追加前に作成されたサービス)
		createPasskeyFolderIfAbsent(systemContext);

		// 登録内容
		FeedBase postFeed = TaggingEntryUtil.createFeed(serviceName);
		String userHandleUri = PasskeyUtil.getUserHandleUri(userTopUri);
		EntryBase userHandleEntry = systemContext.getEntry(userHandleUri, false);
		if (userHandleEntry == null) {
			EntryBase newUserHandleEntry = TaggingEntryUtil.createEntry(serviceName);
			newUserHandleEntry.setMyUri(userHandleUri);
			PasskeyUtil.addContributorUri(newUserHandleEntry, PasskeyConst.URN_USERHANDLE,
					userHandle);
			postFeed.addEntry(newUserHandleEntry);
		} else if (!userHandle.equals(PasskeyUtil.getUserHandle(userHandleEntry))) {
			// 登録オプション取得後に他のリクエストでユーザハンドルが登録された場合
			throw new IllegalParameterException("Passkey registration has timed out.");
		}

		String passkeyUri = PasskeyUtil.getPasskeyUri(userTopUri, credentialId);
		EntryBase passkeyEntry = TaggingEntryUtil.createEntry(serviceName);
		passkeyEntry.setMyUri(passkeyUri);
		passkeyEntry.addAlternate(alias);
		passkeyEntry.title = StringUtils.isBlank(title) ? getDefaultTitle() : title;
		AAGUID aaguid = attestedCredentialData.getAaguid();
		if (aaguid != null && aaguid.getValue() != null) {
			passkeyEntry.subtitle = aaguid.getValue().toString();
		}
		PasskeyUtil.addContributorUri(passkeyEntry, PasskeyConst.URN_PUBLICKEY,
				PasskeyUtil.serializeCOSEKey(attestedCredentialData.getCOSEKey()));
		PasskeyUtil.PasskeySummary summary = new PasskeyUtil.PasskeySummary();
		summary.signCount = authenticatorData.getSignCount();
		Set<AuthenticatorTransport> transports = registrationData.getTransports();
		if (transports != null) {
			for (AuthenticatorTransport transport : transports) {
				summary.transports.add(transport.getValue());
			}
		}
		summary.backupEligible = authenticatorData.isFlagBE();
		summary.backupState = authenticatorData.isFlagBS();
		passkeyEntry.summary = PasskeyUtil.toSummaryJson(summary);
		postFeed.addEntry(passkeyEntry);

		// 1トランザクションで登録
		systemContext.post(postFeed);
		if (logger.isInfoEnabled()) {
			logger.info(LogUtil.getRequestInfoStr(requestInfo) +
					"[createPasskey] registered. uid=" + uid + ", credentialId=" + credentialId);
		}

		EntryBase registeredEntry = systemContext.getEntry(passkeyUri, false);
		FeedBase retFeed = TaggingEntryUtil.createFeed(serviceName);
		retFeed.addEntry(toResponseEntry(registeredEntry != null ? registeredEntry : passkeyEntry,
				serviceName));
		return retFeed;
	}

	/**
	 * Passkey一覧を取得.
	 * @param uid 対象ユーザのUID
	 * @param reflexContext ReflexContext
	 * @return Passkeyエントリー一覧 (公開鍵を除く)。登録がない場合null。
	 */
	public FeedBase getPasskeys(String uid, ReflexContext reflexContext)
	throws IOException, TaggingException {
		String serviceName = reflexContext.getServiceName();
		PasskeyUtil.checkEnabled(serviceName);
		SystemContext systemContext = createSystemContext(reflexContext);
		UserManager userManager = TaggingEnvUtil.getUserManager();
		List<EntryBase> passkeyEntries = getPasskeyEntries(
				userManager.getUserTopUriByUid(uid), systemContext);
		if (passkeyEntries.isEmpty()) {
			return null;
		}
		FeedBase retFeed = TaggingEntryUtil.createFeed(serviceName);
		for (EntryBase passkeyEntry : passkeyEntries) {
			retFeed.addEntry(toResponseEntry(passkeyEntry, serviceName));
		}
		return retFeed;
	}

	/**
	 * Passkey削除.
	 * @param uid 対象ユーザのUID
	 * @param credentialId credentialId。"*"の場合は対象ユーザのPasskeyをすべて削除する。
	 * @param reflexContext ReflexContext
	 */
	public void deletePasskey(String uid, String credentialId, ReflexContext reflexContext)
	throws IOException, TaggingException {
		String serviceName = reflexContext.getServiceName();
		RequestInfo requestInfo = reflexContext.getRequestInfo();
		PasskeyUtil.checkEnabled(serviceName);
		SystemContext systemContext = createSystemContext(reflexContext);
		UserManager userManager = TaggingEnvUtil.getUserManager();
		String userTopUri = userManager.getUserTopUriByUid(uid);

		List<EntryBase> targetEntries = new ArrayList<>();
		if (ReflexPasskeyManager.CREDENTIAL_ID_ALL.equals(credentialId)) {
			targetEntries.addAll(getPasskeyEntries(userTopUri, systemContext));
		} else {
			PasskeyUtil.checkCredentialId(credentialId);
			EntryBase passkeyEntry = systemContext.getEntry(
					PasskeyUtil.getPasskeyUri(userTopUri, credentialId), false);
			if (passkeyEntry != null) {
				targetEntries.add(passkeyEntry);
			}
		}
		if (targetEntries.isEmpty()) {
			throw new NoExistingEntryException("The passkey does not exist.");
		}
		deleteEntries(targetEntries, systemContext);
		if (logger.isInfoEnabled()) {
			logger.info(LogUtil.getRequestInfoStr(requestInfo) +
					"[deletePasskey] deleted. uid=" + uid + ", credentialId=" + credentialId +
					", count=" + targetEntries.size());
		}
	}

	/**
	 * ユーザ削除時のPasskey削除.
	 * Passkeyエントリーを削除する。(エイリアスの逆引きエントリーも削除される)
	 * ユーザハンドルエントリーはユーザ削除処理で削除される。
	 * @param uid UID
	 * @param reflexContext ReflexContext
	 */
	public void deleteUser(String uid, ReflexContext reflexContext)
	throws IOException, TaggingException {
		SystemContext systemContext = createSystemContext(reflexContext);
		UserManager userManager = TaggingEnvUtil.getUserManager();
		List<EntryBase> passkeyEntries = getPasskeyEntries(
				userManager.getUserTopUriByUid(uid), systemContext);
		if (!passkeyEntries.isEmpty()) {
			deleteEntries(passkeyEntries, systemContext);
		}
	}

	// ========== ログイン (未ログイン) ==========

	/**
	 * ログインオプション取得.
	 * @param req リクエスト
	 * @return ログインオプション (entry.summaryにJSON文字列)。
	 *         取得回数の上限を超えた場合はnull。
	 */
	public FeedBase getLoginOptions(ReflexRequest req)
	throws IOException, TaggingException {
		String serviceName = req.getServiceName();
		RequestInfo requestInfo = req.getRequestInfo();
		SystemContext systemContext = new SystemContext(serviceName, requestInfo,
				req.getConnectionInfo());

		// APIKeyチェック
		ProviderUtil.checkAPIKey(req);
		PasskeyUtil.checkEnabled(serviceName);

		// IPアドレスごとの回数制限
		String ip = req.getLastForwardedAddr();
		String countUri = PasskeyUtil.getLoginOptionsCacheUri(ip);
		long count = systemContext.incrementCache(countUri, 1);
		if (count <= 1) {
			systemContext.setExpireCacheLong(countUri, PasskeyConst.LOGINOPTIONS_COUNT_SEC);
		}
		if (count > PasskeyUtil.getLoginOptionsLimit(serviceName)) {
			if (logger.isInfoEnabled()) {
				logger.info(LogUtil.getRequestInfoStr(requestInfo) +
						"[getLoginOptions] too many requests. ip=" + ip + ", count=" + count);
			}
			return null;
		}

		// challengeを生成し、キャッシュに登録
		String challenge = PasskeyUtil.createRandomBase64Url();
		int expireSec = PasskeyUtil.getChallengeExpireSec(serviceName);
		systemContext.setCacheString(PasskeyUtil.getLoginChallengeCacheUri(challenge),
				PasskeyConst.CACHE_VALUE_LOGIN_CHALLENGE, expireSec);

		JSONObject options = new JSONObject();
		options.put("rpId", PasskeyUtil.getRpId(serviceName));
		options.put("challenge", challenge);
		options.put("timeout", (long)expireSec * 1000L);
		options.put("allowCredentials", new JSONArray());
		options.put("userVerification", "required");

		return createSummaryFeed(options.toString(), serviceName);
	}

	/**
	 * ログイン.
	 * 認証に成功した場合、セッションを生成してレスポンスを返す。
	 * @param req リクエスト
	 * @param resp レスポンス
	 * @param feed リクエストデータ (entry.summaryに認証レスポンス)
	 */
	public void login(ReflexRequest req, ReflexResponse resp, FeedBase feed)
	throws IOException, TaggingException {
		String serviceName = req.getServiceName();
		RequestInfo requestInfo = req.getRequestInfo();
		SystemContext systemContext = new SystemContext(serviceName, requestInfo,
				req.getConnectionInfo());

		// APIKeyチェック
		ProviderUtil.checkAPIKey(req);
		PasskeyUtil.checkEnabled(serviceName);

		// 入力チェック
		if (feed == null || feed.entry == null || feed.entry.isEmpty() ||
				feed.entry.get(0) == null || StringUtils.isBlank(feed.entry.get(0).summary)) {
			throw new IllegalParameterException("The authentication response is required.");
		}
		String responseJson = feed.entry.get(0).summary;

		// assertionの解析
		AuthenticationData authenticationData = null;
		try {
			authenticationData = parseAuthenticationResponse(responseJson);
		} catch (WebAuthnException | IllegalArgumentException | JacksonException e) {
			// JacksonException : JSON・Base64URLの形式不正 (webauthn4jはJSON解析エラーをラップせずに投げる)
			throw newAuthenticationException("The authentication response is invalid. " +
					e.getClass().getSimpleName() + ": " + e.getMessage());
		}
		CollectedClientData clientData = authenticationData.getCollectedClientData();
		if (clientData == null || clientData.getChallenge() == null) {
			throw newAuthenticationException("The challenge does not exist in clientDataJSON.");
		}

		// challengeを取得・削除 (1回のみ使用可能)
		String challenge = PasskeyUtil.encodeBase64Url(clientData.getChallenge().getValue());
		if (!PasskeyUtil.isBase64Url(challenge)) {
			throw newAuthenticationException("The challenge is invalid.");
		}
		String loginChallengeUri = PasskeyUtil.getLoginChallengeCacheUri(challenge);
		if (systemContext.getCacheString(loginChallengeUri) == null ||
				!systemContext.deleteCacheString(loginChallengeUri)) {
			throw newAuthenticationException("The challenge has expired or has already been used.");
		}

		// credentialIdからPasskeyエントリーとUIDを取得
		String credentialId = PasskeyUtil.encodeBase64Url(authenticationData.getCredentialId());
		if (!PasskeyUtil.isValidCredentialId(credentialId)) {
			throw newAuthenticationException("The credentialId is invalid.");
		}
		EntryBase passkeyEntry = systemContext.getEntry(
				PasskeyUtil.getPasskeyAlias(credentialId), false);
		String uid = passkeyEntry != null ? getUidByUri(passkeyEntry.getMyUri(), credentialId) : null;
		if (StringUtils.isBlank(uid)) {
			throw newAuthenticationException("The passkey is not registered. credentialId=" +
					credentialId);
		}

		// IPアドレスのチェック (UIDをキーとする)
		SecurityBlogic securityBlogic = new SecurityBlogic();
		securityBlogic.checkAuthFailureCount(uid, req, systemContext);

		UserManager userManager = TaggingEnvUtil.getUserManager();
		try {
			verifyAssertion(uid, credentialId, passkeyEntry, authenticationData,
					challenge, serviceName, requestInfo, systemContext, userManager);
		} catch (AuthenticationException e) {
			// 認証失敗回数を加算
			securityBlogic.incrementAuthFailureCount(uid, req, systemContext);
			throw e;
		}

		// ログイン
		String account = userManager.getAccountByUid(uid, systemContext);
		SessionBlogic sessionBlogic = new SessionBlogic();
		ReflexAuthentication auth = sessionBlogic.createSession(account, uid,
				PasskeyConst.AUTH_TYPE, serviceName, requestInfo, req.getConnectionInfo());
		RequestResponseManager reqRespManager = TaggingEnvUtil.getRequestResponseManager();
		reqRespManager.afterAuthenticate(req, resp, auth);

		// loginメソッド内でログイン履歴が出力される。
		LoginLogoutBlogic loginLogoutBlogic = new LoginLogoutBlogic();
		FeedBase retFeed = loginLogoutBlogic.login(req, resp);
		if (retFeed != null) {
			TaggingServletUtil.doResponse(req, resp, retFeed, HttpStatus.SC_OK);
		}
	}

	/**
	 * assertionの検証とPasskeyエントリーの更新.
	 * @param uid UID
	 * @param credentialId credentialId
	 * @param passkeyEntry Passkeyエントリー
	 * @param authenticationData assertion
	 * @param challenge challenge
	 * @param serviceName サービス名
	 * @param requestInfo リクエスト情報
	 * @param systemContext SystemContext
	 * @param userManager ユーザ管理プラグイン
	 * @throws AuthenticationException 認証エラー
	 */
	private void verifyAssertion(String uid, String credentialId, EntryBase passkeyEntry,
			AuthenticationData authenticationData, String challenge, String serviceName,
			RequestInfo requestInfo, SystemContext systemContext, UserManager userManager)
	throws IOException, TaggingException {
		// ユーザステータス
		EntryBase userstatusEntry = userManager.getUserstatusByUid(uid, systemContext);
		String userstatus = userManager.getUserstatus(userstatusEntry);
		if (!Constants.USERSTATUS_ACTIVATED.equals(userstatus)) {
			throw newAuthenticationException("User status is invalid. " + userstatus);
		}

		// ユーザハンドル
		String userTopUri = userManager.getUserTopUriByUid(uid);
		EntryBase userHandleEntry = systemContext.getEntry(
				PasskeyUtil.getUserHandleUri(userTopUri), false);
		String userHandle = PasskeyUtil.getUserHandle(userHandleEntry);
		String reqUserHandle = PasskeyUtil.encodeBase64Url(authenticationData.getUserHandle());
		if (StringUtils.isBlank(userHandle) || !userHandle.equals(reqUserHandle)) {
			throw newAuthenticationException("The user handle does not match. uid=" + uid);
		}

		// 登録内容
		String publicKey = PasskeyUtil.getPublicKey(passkeyEntry);
		if (StringUtils.isBlank(publicKey)) {
			throw newAuthenticationException("The public key does not exist. uid=" + uid);
		}
		COSEKey coseKey = null;
		try {
			coseKey = PasskeyUtil.deserializeCOSEKey(publicKey);
		} catch (WebAuthnException | IllegalArgumentException e) {
			throw newAuthenticationException("The public key is invalid. uid=" + uid);
		}
		PasskeyUtil.PasskeySummary summary = PasskeyUtil.parseSummaryJson(passkeyEntry.summary);
		AuthenticatorData<AuthenticationExtensionAuthenticatorOutput> authenticatorData =
				authenticationData.getAuthenticatorData();
		long receivedSignCount = authenticatorData != null ? authenticatorData.getSignCount() : 0;

		// assertionの検証
		ServerProperty serverProperty = createServerProperty(challenge, serviceName);
		try {
			verifyAuthenticationData(authenticationData, credentialId, coseKey, summary,
					serverProperty);
		} catch (MaliciousCounterValueException e) {
			// 認証器が複製された可能性がある
			logger.warn(LogUtil.getRequestInfoStr(requestInfo) +
					"[login] signCount is not greater than the stored value. The authenticator may be cloned. uid=" +
					uid + ", credentialId=" + credentialId + ", stored=" + summary.signCount +
					", received=" + receivedSignCount);
			throw newAuthenticationException("signCount is invalid. uid=" + uid);
		} catch (WebAuthnException | IllegalArgumentException e) {
			throw newAuthenticationException("Passkey verification failed. uid=" + uid + ", " +
					e.getClass().getSimpleName() + ": " + e.getMessage());
		}

		// Passkeyエントリーの更新 (signCount、backupState、updated)
		if (receivedSignCount > summary.signCount) {
			summary.signCount = receivedSignCount;
		}
		if (authenticatorData != null) {
			summary.backupState = authenticatorData.isFlagBS();
		}
		passkeyEntry.summary = PasskeyUtil.toSummaryJson(summary);
		systemContext.put(passkeyEntry);
	}

	/**
	 * assertionの検証 (webauthn4j).
	 * 保存したPasskeyの内容からCredentialRecordを復元し、署名・origin・RP ID・UP/UV・signCountを検証する。
	 * @param authenticationData assertion
	 * @param credentialId credentialId
	 * @param coseKey 保存した公開鍵
	 * @param summary 保存したsummaryの内容
	 * @param serverProperty origin、RP ID、challenge
	 * @throws MaliciousCounterValueException signCountが保存値以下の場合 (認証器が複製された可能性)
	 * @throws WebAuthnException 検証エラー
	 */
	static void verifyAuthenticationData(AuthenticationData authenticationData,
			String credentialId, COSEKey coseKey, PasskeyUtil.PasskeySummary summary,
			ServerProperty serverProperty) {
		AuthenticatorData<AuthenticationExtensionAuthenticatorOutput> authenticatorData =
				authenticationData.getAuthenticatorData();
		long receivedSignCount = authenticatorData != null ? authenticatorData.getSignCount() : 0;
		// signCount : 保存値・受信値のどちらかが0の場合はチェックしない。(同期型Passkeyは常に0を返す)
		// webauthn4jは保存値・受信値の両方が0の場合のみチェックしないため、受信値が0の場合は保存値を0として検証する。
		long storedSignCount = receivedSignCount == 0 ? 0 : summary.signCount;

		AttestedCredentialData attestedCredentialData = new AttestedCredentialData(
				AAGUID.NULL, PasskeyUtil.decodeBase64Url(credentialId), coseKey);
		CredentialRecordImpl credentialRecord = new CredentialRecordImpl(
				new NoneAttestationStatement(), true, summary.backupEligible,
				summary.backupState, storedSignCount, attestedCredentialData,
				null, null, null, summary.getAuthenticatorTransports());
		AuthenticationParameters authenticationParameters = new AuthenticationParameters(
				serverProperty, credentialRecord, null, true, true);
		WEBAUTHN_MANAGER.verify(authenticationData, authenticationParameters);
	}

	/**
	 * assertion(AuthenticationResponseJSON)の解析 (webauthn4j).
	 * @param responseJson AuthenticationResponseJSON形式の文字列
	 * @return assertion
	 */
	static AuthenticationData parseAuthenticationResponse(String responseJson) {
		return WEBAUTHN_MANAGER.parseAuthenticationResponseJSON(responseJson);
	}

	// ========== 共通 ==========

	/**
	 * SystemContextを生成.
	 * @param reflexContext ReflexContext
	 * @return SystemContext
	 */
	private SystemContext createSystemContext(ReflexContext reflexContext) {
		if (reflexContext instanceof SystemContext) {
			return (SystemContext)reflexContext;
		}
		return new SystemContext(reflexContext.getAuth(), reflexContext.getRequestInfo(),
				reflexContext.getConnectionInfo());
	}

	/**
	 * ServerPropertyを生成.
	 * @param challenge challenge
	 * @param serviceName サービス名
	 * @return ServerProperty
	 */
	private ServerProperty createServerProperty(String challenge, String serviceName)
	throws InvalidServiceSettingException {
		Set<Origin> origins = new HashSet<>();
		for (String origin : PasskeyUtil.getOrigins(serviceName)) {
			origins.add(new Origin(origin));
		}
		return ServerProperty.builder()
				.origins(origins)
				.rpId(PasskeyUtil.getRpId(serviceName))
				.challenge(new DefaultChallenge(PasskeyUtil.decodeBase64Url(challenge)))
				.build();
	}

	/**
	 * ユーザのPasskeyエントリー一覧を取得.
	 * @param userTopUri ユーザトップエントリーのURI
	 * @param systemContext SystemContext
	 * @return Passkeyエントリー一覧
	 */
	private List<EntryBase> getPasskeyEntries(String userTopUri, SystemContext systemContext)
	throws IOException, TaggingException {
		List<EntryBase> entries = new ArrayList<>();
		FeedBase feed = systemContext.getFeed(PasskeyUtil.getUserHandleUri(userTopUri), false);
		if (TaggingEntryUtil.isExistData(feed)) {
			for (EntryBase entry : feed.entry) {
				if (entry != null) {
					entries.add(entry);
				}
			}
		}
		return entries;
	}

	/**
	 * 登録数チェック.
	 * @param passkeyEntries Passkeyエントリー一覧
	 * @param serviceName サービス名
	 */
	private void checkMax(List<EntryBase> passkeyEntries, String serviceName)
	throws InvalidServiceSettingException {
		int max = PasskeyUtil.getMax(serviceName);
		if (passkeyEntries.size() >= max) {
			throw new IllegalParameterException(
					"The number of passkeys has reached the limit. (max " + max + ")");
		}
	}

	/**
	 * Passkey登録に使用するメールアドレスを取得.
	 * @param userTopEntry ユーザトップエントリー
	 * @return メールアドレス
	 * @throws IllegalParameterException メールアドレスが登録されていない場合
	 */
	private String getEmailForRegister(EntryBase userTopEntry) {
		String email = VerifyMailUtil.getEmail(userTopEntry);
		if (StringUtils.isBlank(email)) {
			throw new IllegalParameterException(
					"An email address is required to register a passkey. Please register your email address.");
		}
		return email;
	}

	/**
	 * メールアドレス変更直後のチェック.
	 * /_user/{UID}/email_changed のupdated + 設定時間 が現在日時より後の場合はエラー。
	 * @param userTopUri ユーザトップエントリーのURI
	 * @param systemContext SystemContext
	 */
	private void checkEmailChangeWait(String userTopUri, SystemContext systemContext)
	throws IOException, TaggingException {
		int waitHour = PasskeyUtil.getEmailChangeWaitHour(systemContext.getServiceName());
		if (waitHour <= 0) {
			return;
		}
		EntryBase emailChangedEntry = systemContext.getEntry(
				userTopUri + PasskeyConst.URI_LAYER_EMAIL_CHANGED, false);
		if (emailChangedEntry == null || StringUtils.isBlank(emailChangedEntry.updated)) {
			return;
		}
		Date changed = null;
		try {
			changed = DateUtil.getDate(emailChangedEntry.updated);
		} catch (ParseException e) {
			logger.warn(LogUtil.getRequestInfoStr(systemContext.getRequestInfo()) +
					"[checkEmailChangeWait] updated is invalid. " + emailChangedEntry.updated);
			return;
		}
		Date available = new Date(changed.getTime() + waitHour * 60L * 60L * 1000L);
		if (available.after(new Date())) {
			throw new IllegalParameterException(
					"A passkey cannot be registered for a while after changing the email address. Available after " +
					DateUtil.getDateTime(available));
		}
	}

	/**
	 * 確認コードによる再認証.
	 * @param uid UID
	 * @param verifyCode リクエストの確認コード
	 * @param auth 認証情報
	 * @param systemContext SystemContext
	 */
	private void checkVerifyCode(String uid, String verifyCode, ReflexAuthentication auth,
			SystemContext systemContext)
	throws IOException, TaggingException {
		String serviceName = systemContext.getServiceName();
		String verifyUri = PasskeyUtil.getVerifyCodeCacheUri(uid);
		String errorCountUri = PasskeyUtil.getVerifyErrorCountCacheUri(uid);

		// 不一致回数が上限を超えている場合はエラー
		Long errorCount = systemContext.getCacheLong(errorCountUri);
		if (errorCount != null && errorCount > VerifyMailUtil.getVerifyFailedCount(serviceName)) {
			AuthenticationException ae = new AuthenticationException("Verify failed count exceeded.");
			ae.setSubMessage("Verify failed count exceeded: " + errorCount);
			throw ae;
		}
		// 確認コードを取得。存在しない場合は有効時間切れ、または確認コード未送信。
		String verifyCodeOfCache = systemContext.getCacheString(verifyUri);
		if (StringUtils.isBlank(verifyCodeOfCache)) {
			AuthenticationException ae = new AuthenticationException("The verification code has timed out.");
			ae.setSubMessage("The verification code has timed out. uid=" + uid);
			throw ae;
		}
		// 照合
		if (StringUtils.isBlank(verifyCode) || !verifyCode.equals(verifyCodeOfCache)) {
			systemContext.incrementCache(errorCountUri, 1);
			AuthenticationException ae = new AuthenticationException("The verification codes do not match.");
			ae.setSubMessage("The verification codes do not match. account=" + auth.getAccount() +
					", failed count=" + (errorCount != null ? errorCount : 0));
			throw ae;
		}
		// 確認コードは1回のみ使用可能。削除できなかった場合は他のリクエストで使用済み。
		if (!systemContext.deleteCacheString(verifyUri)) {
			AuthenticationException ae = new AuthenticationException("The verification code has timed out.");
			ae.setSubMessage("The verification code has already been used. uid=" + uid);
			throw ae;
		}
		systemContext.deleteCacheLong(errorCountUri);
	}

	/**
	 * /_passkey フォルダが存在しない場合は作成する.
	 * @param systemContext SystemContext
	 */
	private void createPasskeyFolderIfAbsent(SystemContext systemContext)
	throws IOException, TaggingException {
		if (systemContext.getEntry(PasskeyConst.URI_PASSKEY, false) != null) {
			return;
		}
		EntryBase folderEntry = TaggingEntryUtil.createEntry(systemContext.getServiceName());
		folderEntry.setMyUri(PasskeyConst.URI_PASSKEY);
		FeedBase folderFeed = TaggingEntryUtil.createFeed(systemContext.getServiceName());
		folderFeed.addEntry(folderEntry);
		try {
			systemContext.post(folderFeed);
		} catch (jp.reflexworks.taggingservice.exception.EntryDuplicatedException e) {
			// 他のリクエストで作成済み
		}
	}

	/**
	 * エントリーを削除.
	 * @param entries 削除対象エントリー
	 * @param systemContext SystemContext
	 */
	private void deleteEntries(List<EntryBase> entries, SystemContext systemContext)
	throws IOException, TaggingException {
		String serviceName = systemContext.getServiceName();
		FeedBase delFeed = TaggingEntryUtil.createFeed(serviceName);
		for (EntryBase entry : entries) {
			EntryBase delEntry = TaggingEntryUtil.createEntry(serviceName);
			delEntry.setMyUri(TaggingEntryUtil.getUriById(entry.id));
			delFeed.addEntry(delEntry);
		}
		systemContext.delete(delFeed);
	}

	/**
	 * レスポンス用のPasskeyエントリーを生成 (公開鍵を除く).
	 * @param passkeyEntry Passkeyエントリー
	 * @param serviceName サービス名
	 * @return レスポンス用のPasskeyエントリー
	 */
	private EntryBase toResponseEntry(EntryBase passkeyEntry, String serviceName) {
		EntryBase entry = TaggingEntryUtil.createEntry(serviceName);
		entry.setMyUri(passkeyEntry.getMyUri());
		entry.title = passkeyEntry.title;
		entry.subtitle = passkeyEntry.subtitle;
		entry.summary = passkeyEntry.summary;
		entry.published = passkeyEntry.published;
		entry.updated = passkeyEntry.updated;
		return entry;
	}

	/**
	 * entry.summaryに値を設定したFeedを生成.
	 * @param summary summary
	 * @param serviceName サービス名
	 * @return Feed
	 */
	private FeedBase createSummaryFeed(String summary, String serviceName) {
		EntryBase entry = TaggingEntryUtil.createEntry(serviceName);
		entry.summary = summary;
		FeedBase feed = TaggingEntryUtil.createFeed(serviceName);
		feed.addEntry(entry);
		return feed;
	}

	/**
	 * 表示名を指定しない場合の表示名を取得.
	 * @return Passkey yyyy-MM-dd
	 */
	private String getDefaultTitle() {
		return PasskeyConst.TITLE_DEFAULT_PREFIX +
				DateUtil.getDateTimeFormat(new Date(), PasskeyConst.TITLE_DEFAULT_DATE_FORMAT);
	}

	/**
	 * PasskeyエントリーのURIからcredentialIdを取得.
	 * @param uri /_user/{UID}/passkey/{credentialId}
	 * @return credentialId。形式が異なる場合null。
	 */
	static String getCredentialIdByUri(String uri) {
		String[] uriParts = TaggingEntryUtil.getUriParts(uri);
		if (uriParts == null || uriParts.length != 5) {
			return null;
		}
		return uriParts[4];
	}

	/**
	 * PasskeyエントリーのURIからUIDを取得.
	 * @param uri /_user/{UID}/passkey/{credentialId}
	 * @param credentialId credentialId
	 * @return UID。形式が異なる場合null。
	 */
	static String getUidByUri(String uri, String credentialId) {
		String[] uriParts = TaggingEntryUtil.getUriParts(uri);
		if (uriParts == null || uriParts.length != 5) {
			return null;
		}
		if (!("/" + uriParts[1]).equals(Constants.URI_USER) ||
				!("/" + uriParts[3]).equals(PasskeyConst.URI_LAYER_PASSKEY) ||
				!uriParts[4].equals(credentialId)) {
			return null;
		}
		return uriParts[2];
	}

	/**
	 * Passkeyログインの認証エラーを生成.
	 * レスポンスにはエラー原因を含めず、サブメッセージ(ログ・ログイン履歴)に出力する。
	 * @param subMessage エラー原因
	 * @return 認証エラー
	 */
	private AuthenticationException newAuthenticationException(String subMessage) {
		AuthenticationException ae = new AuthenticationException(PasskeyConst.MSG_AUTH_FAILED);
		ae.setSubMessage(subMessage);
		return ae;
	}

}
