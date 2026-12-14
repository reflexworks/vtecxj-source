package jp.reflexworks.taggingservice.passkey;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Set;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;

import com.webauthn4j.data.AuthenticationData;
import com.webauthn4j.data.attestation.authenticator.COSEKey;
import com.webauthn4j.data.attestation.authenticator.EC2COSEKey;
import com.webauthn4j.data.attestation.statement.COSEAlgorithmIdentifier;
import com.webauthn4j.data.client.Origin;
import com.webauthn4j.data.client.challenge.DefaultChallenge;
import com.webauthn4j.server.ServerProperty;
import com.webauthn4j.util.exception.WebAuthnException;
import com.webauthn4j.verifier.exception.MaliciousCounterValueException;

import tools.jackson.core.JacksonException;

/**
 * Passkeyログインのassertion検証のテスト.
 * 認証器の動作(ES256署名)をテスト内で再現し、保存した公開鍵から復元したCredentialRecordで検証できることを確認する。
 */
public class PasskeyAssertionTest {

	private static final String RP_ID = "example.com";
	private static final String ORIGIN = "https://example.com";
	/** flags : UP */
	private static final byte FLAG_UP = 0x01;
	/** flags : UV */
	private static final byte FLAG_UV = 0x04;

	private KeyPair keyPair;
	private String credentialId;
	private String userHandle;
	private String challenge;
	/** 登録時に保存した公開鍵 (COSE形式のbase64url) */
	private String storedPublicKey;

	@Before
	public void setUp() throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
		generator.initialize(new ECGenParameterSpec("secp256r1"));
		keyPair = generator.generateKeyPair();
		credentialId = PasskeyUtil.createRandomBase64Url();
		userHandle = PasskeyUtil.createRandomBase64Url();
		challenge = PasskeyUtil.createRandomBase64Url();
		storedPublicKey = PasskeyUtil.serializeCOSEKey(EC2COSEKey.create(
				(ECPublicKey)keyPair.getPublic(), COSEAlgorithmIdentifier.ES256));
	}

	@Test
	public void testValid() throws Exception {
		AuthenticationData data = parse(createResponse(ORIGIN, challenge, RP_ID,
				(byte)(FLAG_UP | FLAG_UV), 5, false));
		assertArrayEquals(PasskeyUtil.decodeBase64Url(userHandle), data.getUserHandle());
		assertEquals(credentialId, PasskeyUtil.encodeBase64Url(data.getCredentialId()));
		assertEquals(challenge, PasskeyUtil.encodeBase64Url(
				data.getCollectedClientData().getChallenge().getValue()));
		verify(data, summary(4));
	}

	@Test(expected = WebAuthnException.class)
	public void testInvalidOrigin() throws Exception {
		verify(parse(createResponse("https://evil.example.net", challenge, RP_ID,
				(byte)(FLAG_UP | FLAG_UV), 0, false)), summary(0));
	}

	@Test(expected = WebAuthnException.class)
	public void testInvalidChallenge() throws Exception {
		verify(parse(createResponse(ORIGIN, PasskeyUtil.createRandomBase64Url(), RP_ID,
				(byte)(FLAG_UP | FLAG_UV), 0, false)), summary(0));
	}

	@Test(expected = WebAuthnException.class)
	public void testInvalidRpId() throws Exception {
		verify(parse(createResponse(ORIGIN, challenge, "evil.example.net",
				(byte)(FLAG_UP | FLAG_UV), 0, false)), summary(0));
	}

	@Test(expected = WebAuthnException.class)
	public void testUserVerificationRequired() throws Exception {
		verify(parse(createResponse(ORIGIN, challenge, RP_ID, FLAG_UP, 0, false)), summary(0));
	}

	@Test(expected = WebAuthnException.class)
	public void testInvalidSignature() throws Exception {
		verify(parse(createResponse(ORIGIN, challenge, RP_ID,
				(byte)(FLAG_UP | FLAG_UV), 0, true)), summary(0));
	}

	@Test(expected = WebAuthnException.class)
	public void testOtherPublicKey() throws Exception {
		AuthenticationData data = parse(createResponse(ORIGIN, challenge, RP_ID,
				(byte)(FLAG_UP | FLAG_UV), 0, false));
		// 別の鍵で登録されたPasskey
		KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
		generator.initialize(new ECGenParameterSpec("secp256r1"));
		storedPublicKey = PasskeyUtil.serializeCOSEKey(EC2COSEKey.create(
				(ECPublicKey)generator.generateKeyPair().getPublic(), COSEAlgorithmIdentifier.ES256));
		verify(data, summary(0));
	}

	/** signCount : 受信値が保存値以下の場合はエラー (認証器の複製) */
	@Test(expected = MaliciousCounterValueException.class)
	public void testSignCountNotIncreased() throws Exception {
		verify(parse(createResponse(ORIGIN, challenge, RP_ID,
				(byte)(FLAG_UP | FLAG_UV), 5, false)), summary(5));
	}

	/** signCount : 受信値が0の場合はチェックしない (同期型Passkey) */
	@Test
	public void testSignCountReceivedZero() throws Exception {
		verify(parse(createResponse(ORIGIN, challenge, RP_ID,
				(byte)(FLAG_UP | FLAG_UV), 0, false)), summary(10));
	}

	/** signCount : 保存値が0の場合はチェックしない */
	@Test
	public void testSignCountStoredZero() throws Exception {
		verify(parse(createResponse(ORIGIN, challenge, RP_ID,
				(byte)(FLAG_UP | FLAG_UV), 7, false)), summary(0));
	}

	/**
	 * 形式不正 : rawIdがBase64URLでない場合、webauthn4jはJacksonExceptionを投げる。
	 * (WebAuthnExceptionにラップされない。PasskeyBlogicで認証エラーとするために捕捉している)
	 */
	@Test(expected = JacksonException.class)
	public void testInvalidRawId() throws Exception {
		JSONObject credential = new JSONObject(createResponse(ORIGIN, challenge, RP_ID,
				(byte)(FLAG_UP | FLAG_UV), 1, false));
		credential.put("id", "invalid!credential");
		credential.put("rawId", "invalid!credential");
		PasskeyBlogic.parseAuthenticationResponse(credential.toString());
	}

	/** 形式不正 : JSONでない場合、webauthn4jはJacksonExceptionを投げる。 */
	@Test(expected = JacksonException.class)
	public void testNotJson() throws Exception {
		PasskeyBlogic.parseAuthenticationResponse("not json");
	}

	// ---------- helper ----------

	private PasskeyUtil.PasskeySummary summary(long signCount) {
		PasskeyUtil.PasskeySummary summary = new PasskeyUtil.PasskeySummary();
		summary.signCount = signCount;
		summary.transports.add("internal");
		return summary;
	}

	private AuthenticationData parse(String responseJson) {
		return PasskeyBlogic.parseAuthenticationResponse(responseJson);
	}

	private void verify(AuthenticationData data, PasskeyUtil.PasskeySummary summary) {
		COSEKey coseKey = PasskeyUtil.deserializeCOSEKey(storedPublicKey);
		ServerProperty serverProperty = new ServerProperty(Set.of(new Origin(ORIGIN)), RP_ID,
				new DefaultChallenge(PasskeyUtil.decodeBase64Url(challenge)));
		PasskeyBlogic.verifyAuthenticationData(data, credentialId, coseKey, summary,
				serverProperty);
	}

	/**
	 * 認証器のレスポンス(AuthenticationResponseJSON)を生成.
	 */
	private String createResponse(String origin, String clientChallenge, String rpId,
			byte flags, int signCount, boolean tamper) throws Exception {
		JSONObject clientData = new JSONObject();
		clientData.put("type", "webauthn.get");
		clientData.put("challenge", clientChallenge);
		clientData.put("origin", origin);
		clientData.put("crossOrigin", false);
		byte[] clientDataBytes = clientData.toString().getBytes(StandardCharsets.UTF_8);

		MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
		ByteArrayOutputStream authData = new ByteArrayOutputStream();
		authData.write(sha256.digest(rpId.getBytes(StandardCharsets.UTF_8)));
		authData.write(flags);
		authData.write(ByteBuffer.allocate(4).putInt(signCount).array());
		byte[] authDataBytes = authData.toByteArray();

		ByteArrayOutputStream signed = new ByteArrayOutputStream();
		signed.write(authDataBytes);
		signed.write(MessageDigest.getInstance("SHA-256").digest(clientDataBytes));
		Signature signature = Signature.getInstance("SHA256withECDSA");
		signature.initSign(keyPair.getPrivate());
		signature.update(signed.toByteArray());
		byte[] signatureBytes = signature.sign();
		if (tamper) {
			signatureBytes[signatureBytes.length - 1] ^= 0x01;
		}

		JSONObject response = new JSONObject();
		response.put("clientDataJSON", PasskeyUtil.encodeBase64Url(clientDataBytes));
		response.put("authenticatorData", PasskeyUtil.encodeBase64Url(authDataBytes));
		response.put("signature", PasskeyUtil.encodeBase64Url(signatureBytes));
		response.put("userHandle", userHandle);

		JSONObject credential = new JSONObject();
		credential.put("id", credentialId);
		credential.put("rawId", credentialId);
		credential.put("type", "public-key");
		credential.put("response", response);
		credential.put("clientExtensionResults", new JSONObject());
		credential.put("authenticatorAttachment", "platform");
		return credential.toString();
	}

}
