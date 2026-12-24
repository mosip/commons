package io.mosip.kernel.uingenerator.test.util;

import org.junit.Test;

import io.mosip.kernel.uingenerator.util.UinBloomFilter;

import static org.junit.Assert.*;

public class UinBloomFilterTest {

    @Test
    public void shouldFindInsertedUin() {
        UinBloomFilter filter = new UinBloomFilter(1000, 0.001);

        filter.add("1234567890");

        assertTrue(filter.mightContain("1234567890"));
    }

    @Test
    public void shouldNotFindUninsertedUin() {
        UinBloomFilter filter = new UinBloomFilter(1000, 0.001);

        assertFalse(filter.mightContain("9876543210"));
    }

    @Test
    public void shouldHandleNullAndBlankValues() {
        UinBloomFilter filter = new UinBloomFilter(1000, 0.001);

        assertFalse(filter.add(null));
        assertFalse(filter.add(" "));
        assertFalse(filter.mightContain(null));
        assertFalse(filter.mightContain(" "));
    }

    @Test(expected = IllegalArgumentException.class)
    public void shouldRejectInvalidExpectedInsertions() {
        new UinBloomFilter(0, 0.001);
    }

    @Test(expected = IllegalArgumentException.class)
    public void shouldRejectInvalidProbability() {
        new UinBloomFilter(1000, 1.0);
    }
}