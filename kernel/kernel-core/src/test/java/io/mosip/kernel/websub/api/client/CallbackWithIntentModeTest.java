package io.mosip.kernel.websub.api.client;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

import io.mosip.kernel.websub.api.exception.WebSubClientException;

public class CallbackWithIntentModeTest {

	private final SubscriberClientImpl client = new SubscriberClientImpl();

	@Test
	public void keepsPercentEscapesAndExistingQuery() {
		String result = ReflectionTestUtils.invokeMethod(client, "callbackWithIntentMode",
				"https://subscriber.example/cb/a%20b?tenant=a", "subscribe");
		assertEquals("https://subscriber.example/cb/a%20b?tenant=a&intentMode=subscribe", result);
	}

	@Test
	public void appendsIntentModeWhenCallbackHasNoQuery() {
		String result = ReflectionTestUtils.invokeMethod(client, "callbackWithIntentMode",
				"https://subscriber.example/callback", "unsubscribe");
		assertEquals("https://subscriber.example/callback?intentMode=unsubscribe", result);
	}

	@Test(expected = WebSubClientException.class)
	public void rejectsRawSpaceInCallback() {
		ReflectionTestUtils.invokeMethod(client, "callbackWithIntentMode",
				"https://subscriber.example/cb/a b", "subscribe");
	}
}
