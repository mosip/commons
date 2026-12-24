package io.mosip.kernel.uingenerator.util;

import java.nio.charset.StandardCharsets;

import com.google.common.hash.BloomFilter;
import com.google.common.hash.Funnels;

public class UinBloomFilter {

    private final BloomFilter<String> bloomFilter;

    public UinBloomFilter(long expectedInsertions, double falsePositiveProbability) {
        if (expectedInsertions <= 0) {
            throw new IllegalArgumentException("Expected insertions must be positive");
        }

        if (falsePositiveProbability <= 0 || falsePositiveProbability >= 1) {
            throw new IllegalArgumentException(
                    "False positive probability must be between 0 and 1");
        }

        this.bloomFilter = BloomFilter.create(
                Funnels.stringFunnel(StandardCharsets.UTF_8),
                expectedInsertions,
                falsePositiveProbability);
    }

    public boolean add(String uin) {
        if (uin == null || uin.isBlank()) {
            return false;
        }
        return bloomFilter.put(uin);
    }

    public boolean mightContain(String uin) {
        return uin != null && !uin.isBlank()
                && bloomFilter.mightContain(uin);
    }
}