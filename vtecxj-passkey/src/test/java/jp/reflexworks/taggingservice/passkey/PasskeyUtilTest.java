package jp.reflexworks.taggingservice.passkey;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;

import org.junit.Test;

import com.webauthn4j.data.attestation.authenticator.COSEKey;
import com.webauthn4j.data.attestation.authenticator.EC2COSEKey;
import com.webauthn4j.data.attestation.statement.COSEAlgorithmIdentifier;

import jp.reflexworks.taggingservice.exception.IllegalParameterException;

/**
 * PasskeyUtil のテスト.
 */
public class PasskeyUtilTest {

	@Test
	public void testCreateRandomBase64Url() {
		String r1 = PasskeyUtil.createRandomBase64Url();
		String r2 = PasskeyUtil.createRandomBase64Url();
		// 32バイト → base64url(パディングなし)で43文字
		assertEquals(43, r1.length());
		assertTrue(PasskeyUtil.isBase64Url(r1));
		assertFalse(r1.contains("="));
		assertNotEquals(r1, r2);
		assertEquals(PasskeyConst.RANDOM_BYTES, PasskeyUtil.decodeBase64Url(r1).length);
	}

	@Test
	public void testBase64UrlRoundTrip() {
		byte[] bytes = new byte[]{(byte)0xfb, (byte)0xff, 0x00, 0x3e, 0x3f};
		String str = PasskeyUtil.encodeBase64Url(bytes);
		assertTrue(str.indexOf('+') < 0 && str.indexOf('/') < 0);
		assertArrayEquals(bytes, PasskeyUtil.decodeBase64Url(str));
		assertNull(PasskeyUtil.encodeBase64Url(null));
	}

	@Test(expected = IllegalParameterException.class)
	public void testDecodeBase64UrlInvalid() {
		PasskeyUtil.decodeBase64Url("abc+/=");
	}

	@Test
	public void testIsValidCredentialId() {
		assertTrue(PasskeyUtil.isValidCredentialId("AbC_-09"));
		assertFalse(PasskeyUtil.isValidCredentialId(null));
		assertFalse(PasskeyUtil.isValidCredentialId(""));
		assertFalse(PasskeyUtil.isValidCredentialId("abc/def"));
		assertFalse(PasskeyUtil.isValidCredentialId("../x"));
		assertFalse(PasskeyUtil.isValidCredentialId("*"));
		char[] tooLong = new char[PasskeyConst.CREDENTIAL_ID_MAX_LEN + 1];
		Arrays.fill(tooLong, 'a');
		assertFalse(PasskeyUtil.isValidCredentialId(new String(tooLong)));
	}

	@Test
	public void testEditIpForKey() {
		assertEquals("192.168.0.1", PasskeyUtil.editIpForKey("192.168.0.1"));
		assertEquals("2001_db8__1", PasskeyUtil.editIpForKey("2001:db8::1"));
		assertEquals("unknown", PasskeyUtil.editIpForKey(null));
		assertEquals("/_passkeyloginoptions/2001_db8__1",
				PasskeyUtil.getLoginOptionsCacheUri("2001:db8::1"));
	}

	@Test
	public void testOrigin() {
		assertEquals("https://example.com", PasskeyUtil.editOrigin(" https://example.com/ "));
	}

	@Test
	public void testUri() {
		assertEquals("/_user/123/passkey", PasskeyUtil.getUserHandleUri("/_user/123"));
		assertEquals("/_user/123/passkey/cred", PasskeyUtil.getPasskeyUri("/_user/123", "cred"));
		assertEquals("/_passkey/cred", PasskeyUtil.getPasskeyAlias("cred"));
		assertEquals("/_passkeyverify/123/verify", PasskeyUtil.getVerifyCodeCacheUri("123"));
		assertEquals("/_passkeyverify/123/error_count", PasskeyUtil.getVerifyErrorCountCacheUri("123"));
		assertEquals("/_passkeychallenge/register/123", PasskeyUtil.getRegisterChallengeCacheUri("123"));
		assertEquals("/_passkeychallenge/login/abc", PasskeyUtil.getLoginChallengeCacheUri("abc"));
	}

	@Test
	public void testGetUidByUri() {
		assertEquals("123", PasskeyBlogic.getUidByUri("/_user/123/passkey/cred", "cred"));
		assertEquals("cred", PasskeyBlogic.getCredentialIdByUri("/_user/123/passkey/cred"));
		// credentialIdが一致しない
		assertNull(PasskeyBlogic.getUidByUri("/_user/123/passkey/cred", "other"));
		// 形式が異なる
		assertNull(PasskeyBlogic.getUidByUri("/_user/123/oauth/cred", "cred"));
		assertNull(PasskeyBlogic.getUidByUri("/foo/123/passkey/cred", "cred"));
		assertNull(PasskeyBlogic.getUidByUri("/_user/123/passkey", "passkey"));
	}

	@Test
	public void testSummaryJson() {
		PasskeyUtil.PasskeySummary summary = new PasskeyUtil.PasskeySummary();
		summary.signCount = 12;
		summary.transports.add("internal");
		summary.transports.add("hybrid");
		summary.backupEligible = true;
		summary.backupState = false;
		PasskeyUtil.PasskeySummary parsed = PasskeyUtil.parseSummaryJson(
				PasskeyUtil.toSummaryJson(summary));
		assertEquals(12, parsed.signCount);
		assertEquals(Arrays.asList("internal", "hybrid"), parsed.transports);
		assertTrue(parsed.backupEligible);
		assertFalse(parsed.backupState);
		assertEquals(2, parsed.getAuthenticatorTransports().size());

		// 不正な形式は初期値
		PasskeyUtil.PasskeySummary invalid = PasskeyUtil.parseSummaryJson("{invalid");
		assertEquals(0, invalid.signCount);
		assertTrue(invalid.transports.isEmpty());
		assertEquals(0, PasskeyUtil.parseSummaryJson(null).signCount);
	}

	@Test
	public void testRegisterChallengeJson() {
		String[] parsed = PasskeyUtil.parseRegisterChallengeJson(
				PasskeyUtil.toRegisterChallengeJson("ch", "uh"));
		assertEquals("ch", parsed[0]);
		assertEquals("uh", parsed[1]);
		assertNull(PasskeyUtil.parseRegisterChallengeJson(null));
		assertNull(PasskeyUtil.parseRegisterChallengeJson("{\"challenge\":\"ch\"}"));
		assertNull(PasskeyUtil.parseRegisterChallengeJson("not json"));
	}

	@Test
	public void testCOSEKeyRoundTrip() throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
		generator.initialize(new ECGenParameterSpec("secp256r1"));
		KeyPair keyPair = generator.generateKeyPair();
		COSEKey coseKey = EC2COSEKey.create((ECPublicKey)keyPair.getPublic(),
				COSEAlgorithmIdentifier.ES256);

		String serialized = PasskeyUtil.serializeCOSEKey(coseKey);
		assertTrue(PasskeyUtil.isBase64Url(serialized));
		COSEKey restored = PasskeyUtil.deserializeCOSEKey(serialized);
		assertEquals(COSEAlgorithmIdentifier.ES256, restored.getAlgorithm());
		assertEquals(keyPair.getPublic(), restored.getPublicKey());
	}

}
