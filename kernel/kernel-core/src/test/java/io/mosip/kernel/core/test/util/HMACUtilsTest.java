package io.mosip.kernel.core.test.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;

import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

import org.junit.After;
import org.junit.Test;

import io.mosip.kernel.core.util.HMACUtils2;

public class HMACUtilsTest {

	@After
	public void cleanup() {
		HMACUtils2.removeThreadLocals();
	}

	@Test
	public void testGenerateHash() throws NoSuchAlgorithmException{
		String name = "Bal Vikash Sharma";
		assertNotNull(HMACUtils2.generateHash(name.getBytes()));
	}


	@Test
	public void testDigestAsPlainText() throws NoSuchAlgorithmException{
		assertNotNull(HMACUtils2.digestAsPlainText("Bal Vikash Sharma".getBytes()));
	}
	
	@Test
	public void testDigestAsPlainWithSaltText() throws NoSuchAlgorithmException{
		assertNotNull(HMACUtils2.digestAsPlainTextWithSalt("testData".getBytes(),"randomsalt".getBytes()));
	}

	@Test
	public void testGenerateRandomIV() {
		assertNotEquals(HMACUtils2.generateSalt(), HMACUtils2.generateSalt());
	}

	@Test
	public void testGenerateRandomIVInputBytes() {
		assertNotEquals(HMACUtils2.generateSalt(16), HMACUtils2.generateSalt(16));
	}

	@Test
	public void testGenerateHashSha512() throws NoSuchAlgorithmException {
		byte[] hash = HMACUtils2.generateHashSha512("test".getBytes());
		assertNotNull(hash);
		assertEquals(64, hash.length);
	}

	@Test
	public void testDigestAsPlainTextSha512() throws NoSuchAlgorithmException {
		String hex = HMACUtils2.digestAsPlainTextSha512("test".getBytes());
		assertEquals(128, hex.length());
		assertEquals("EE26B0DD4AF7E749AA1A8EE3C10AE9923F618980772E473F8819A5D4940E0DB2"
				+ "7AC185F8A0E1D5F84F88BC887FD67B143732C304CC5FA9AD8E6F57F50028A8FF", hex);
		assertEquals(hex, HMACUtils2.digestAsPlainTextSha512("test".getBytes()));
	}

	@Test
	public void testHmacSha512AsPlainTextKeyed() throws InvalidKeyException {
		byte[] key = new byte[20];
		Arrays.fill(key, (byte) 0x0b);
		String hex = HMACUtils2.hmacSha512AsPlainText(key, "Hi There".getBytes());
		assertEquals(128, hex.length());
		assertEquals("87AA7CDEA5EF619D4FF0B4241A1D6CB02379F4E2CE4EC2787AD0B30545E17CDE"
				+ "DAA833B7D6B8A702038B274EAEA3F4E4BE9D914EEB61F1702E696C203A126854", hex);
		assertEquals(hex, HMACUtils2.hmacSha512AsPlainText(key, "Hi There".getBytes()));
	}

	@Test
	public void testHmacSha512AsPlainTextDiffersFromSha512Digest() throws Exception {
		byte[] data = "test".getBytes();
		byte[] key = "0123456789abcdef0123456789abcdef".getBytes();
		assertNotEquals(HMACUtils2.digestAsPlainTextSha512(data), HMACUtils2.hmacSha512AsPlainText(key, data));
	}

	@Test(expected = InvalidKeyException.class)
	public void testHmacSha512AsPlainTextNullKey() throws InvalidKeyException {
		HMACUtils2.hmacSha512AsPlainText(null, "test".getBytes());
	}

	@Test(expected = IllegalArgumentException.class)
	public void testHmacSha512AsPlainTextNullDataKeyed() throws InvalidKeyException {
		HMACUtils2.hmacSha512AsPlainText("key".getBytes(), null);
	}

}
