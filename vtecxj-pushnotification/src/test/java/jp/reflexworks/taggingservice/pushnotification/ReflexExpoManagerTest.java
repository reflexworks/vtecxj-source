package jp.reflexworks.taggingservice.pushnotification;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

/**
 * ReflexExpoManager のExpo Push APIリクエスト生成・レスポンス解析のテスト.
 */
public class ReflexExpoManagerTest {

	@Test
	public void chunkPushTokens_skipsBlankAndSplitsBy100() {
		List<String> tokens = new ArrayList<>();
		for (int i = 0; i < 205; i++) {
			tokens.add("ExponentPushToken[" + i + "]");
		}
		tokens.add("");
		tokens.add(null);

		List<List<String>> chunks = ReflexExpoManager.chunkPushTokens(tokens);
		assertEquals(3, chunks.size());
		assertEquals(100, chunks.get(0).size());
		assertEquals(100, chunks.get(1).size());
		assertEquals(5, chunks.get(2).size());
		assertEquals("ExponentPushToken[200]", chunks.get(2).get(0));
	}

	@Test
	public void chunkPushTokens_emptyOrNull() {
		assertTrue(ReflexExpoManager.chunkPushTokens(null).isEmpty());
		assertTrue(ReflexExpoManager.chunkPushTokens(Arrays.asList("", null)).isEmpty());
	}

	@Test
	public void createRequestJson_allFields() {
		Map<String, Object> data = new HashMap<>();
		data.put("message", "hello data");
		data.put("imageurl", "https://example.com/a.png");

		String json = ReflexExpoManager.createRequestJson(
				Arrays.asList("ExponentPushToken[a]", "ExponentPushToken[b]"),
				"title1", "subtitle1", "body1", 3L, data);

		JSONArray messages = new JSONArray(json);
		assertEquals(1, messages.length());
		JSONObject message = messages.getJSONObject(0);
		JSONArray to = message.getJSONArray("to");
		assertEquals(2, to.length());
		assertEquals("ExponentPushToken[a]", to.getString(0));
		assertEquals("title1", message.getString("title"));
		assertEquals("subtitle1", message.getString("subtitle"));
		assertEquals("body1", message.getString("body"));
		assertEquals(3L, message.getLong("badge"));
		assertEquals("hello data", message.getJSONObject("data").getString("message"));
		assertEquals("https://example.com/a.png",
				message.getJSONObject("data").getString("imageurl"));
	}

	@Test
	public void createRequestJson_omitsUnsetFields() {
		String json = ReflexExpoManager.createRequestJson(
				Arrays.asList("ExponentPushToken[a]"), null, "", null, null, new HashMap<>());

		JSONObject message = new JSONArray(json).getJSONObject(0);
		assertTrue(message.has("to"));
		assertFalse(message.has("title"));
		assertFalse(message.has("subtitle"));
		assertFalse(message.has("body"));
		assertFalse(message.has("badge"));
		assertFalse(message.has("data"));
	}

	@Test
	public void parseTickets_okAndError() throws IOException {
		String response = "{\"data\":["
				+ "{\"status\":\"ok\",\"id\":\"XXXX-1\"},"
				+ "{\"status\":\"error\",\"message\":\"\\\"ExponentPushToken[b]\\\" is not a registered push notification recipient\","
				+ "\"details\":{\"error\":\"DeviceNotRegistered\"}}"
				+ "]}";
		List<JSONObject> tickets = ReflexExpoManager.parseTickets(200, response);
		assertEquals(2, tickets.size());
		assertEquals("ok", tickets.get(0).getString("status"));
		assertEquals("error", tickets.get(1).getString("status"));
		assertEquals("DeviceNotRegistered:\"ExponentPushToken[b]\" is not a registered push notification recipient",
				ReflexExpoManager.getTicketErrorMessage(tickets.get(1)));
	}

	@Test
	public void getTicketErrorMessage_withoutDetails() {
		JSONObject ticket = new JSONObject("{\"status\":\"error\",\"message\":\"msg\"}");
		assertEquals("null:msg", ReflexExpoManager.getTicketErrorMessage(ticket));
	}

	@Test
	public void parseTickets_requestErrors() {
		String response = "{\"errors\":[{\"code\":\"VALIDATION_ERROR\",\"message\":\"\\\"to\\\" is required\"}]}";
		try {
			ReflexExpoManager.parseTickets(400, response);
			fail("IOException expected");
		} catch (IOException e) {
			assertTrue(e.getMessage().contains("VALIDATION_ERROR"));
			assertTrue(e.getMessage().contains("status=400"));
		}
	}

	@Test
	public void parseTickets_emptyResponse() {
		try {
			ReflexExpoManager.parseTickets(502, null);
			fail("IOException expected");
		} catch (IOException e) {
			assertTrue(e.getMessage().contains("status=502"));
		}
	}

	@Test
	public void parseTickets_errorStatusWithoutData() {
		try {
			ReflexExpoManager.parseTickets(500, "{\"foo\":\"bar\"}");
			fail("IOException expected");
		} catch (IOException e) {
			assertTrue(e.getMessage().contains("status=500"));
		}
	}

	@Test(expected = JSONException.class)
	public void parseTickets_notJson() throws IOException {
		ReflexExpoManager.parseTickets(502, "<html>Bad Gateway</html>");
	}

}
