package com.fhg.analytics.dto;

public record ClusterStat(
        String label,
        long count,
        long highCount,
        long mediumCount,
        long lowCount
) {
    public ClusterStat(String label, long count, long highCount) {
        this(label, count, highCount, 0, 0);
    }
}
