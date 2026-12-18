package io.mosip.kernel.websub.api.test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

import io.mosip.kernel.websub.api.verifier.IntentVerifier;

public class IntentVerifierTest {

	private final IntentVerifier verifier = new IntentVerifier();

	@Before
	public void enableModeCheck() {
		ReflectionTestUtils.setField(verifier, "isWebsubDbVersionClientBehaviourEnable", true);
	}

	@Test
	public void subscribeChallengeMatches() {
		assertTrue(verifier.isIntentVerified("topic-a", "subscribe", "topic-a", "subscribe"));
	}

	@Test
	public void unsubscribeOnSubscribeCallbackIsRejected() {
		assertFalse(verifier.isIntentVerified("topic-a", "subscribe", "topic-a", "unsubscribe"));
	}

	@Test
	public void missingIntentModeIsRejected() {
		assertFalse(verifier.isIntentVerified("topic-a", null, "topic-a", "unsubscribe"));
	}

	@Test
	public void topicMismatchIsRejected() {
		assertFalse(verifier.isIntentVerified("topic-a", "subscribe", "topic-b", "subscribe"));
	}
}
