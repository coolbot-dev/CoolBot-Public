package dev.coolbot.bot.db.objects.util;

import dev.coolbot.bot.db.objects.DBObject;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Histogram implementation for accurate percentile calculations.
 * Uses a combination of fixed buckets and a reservoir sample for memory efficiency.
 */
public class MetricsHistogram extends DBObject {
    
    private String metricName;
    private Map<String, String> tags;
    
    // Bucket boundaries for histogram (in milliseconds for latency tracking)
    // Buckets: 0-1, 1-5, 5-10, 10-25, 25-50, 50-100, 100-250, 250-500, 500-1000, 1000-2500, 2500-5000, 5000-10000, 10000+
    private static final double[] BUCKET_BOUNDARIES = {1, 5, 10, 25, 50, 100, 250, 500, 1000, 2500, 5000, 10000};
    private long[] bucketCounts;
    
    // Reservoir sampling for exact percentiles on recent data
    private static final int RESERVOIR_SIZE = 1000;
    private double[] reservoir;
    private int reservoirIndex;
    private long totalSamples;
    
    // Summary statistics
    private double sum;
    private double min;
    private double max;
    private long count;
    
    // Timestamp tracking
    private long createdAt;
    private long lastUpdated;
    
    public MetricsHistogram() {
        super(null);
        initializeFields();
    }
    
    public MetricsHistogram(String metricName, Map<String, String> tags) {
        super(generateSnowflakeId(metricName, tags));
        this.metricName = metricName;
        this.tags = tags != null ? new HashMap<>(tags) : new HashMap<>();
        initializeFields();
    }
    
    private void initializeFields() {
        this.bucketCounts = new long[BUCKET_BOUNDARIES.length + 1];
        this.reservoir = new double[RESERVOIR_SIZE];
        this.reservoirIndex = 0;
        this.totalSamples = 0;
        this.sum = 0;
        this.min = Double.MAX_VALUE;
        this.max = Double.MIN_VALUE;
        this.count = 0;
        this.createdAt = System.currentTimeMillis();
        this.lastUpdated = this.createdAt;
    }
    
    private static String generateSnowflakeId(String metricName, Map<String, String> tags) {
        StringBuilder sb = new StringBuilder(metricName);
        if (tags != null && !tags.isEmpty()) {
            tags.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(e -> sb.append(":").append(e.getKey()).append("=").append(e.getValue()));
        }
        return sb.toString();
    }
    
    /**
     * Record a value in the histogram
     */
    public synchronized void record(double value) {
        // Update bucket
        int bucketIndex = findBucket(value);
        bucketCounts[bucketIndex]++;
        
        // Update reservoir (reservoir sampling algorithm)
        totalSamples++;
        if (totalSamples <= RESERVOIR_SIZE) {
            reservoir[(int) totalSamples - 1] = value;
            reservoirIndex = (int) totalSamples;
        } else {
            // Random replacement with decreasing probability
            long randomIndex = (long) (Math.random() * totalSamples);
            if (randomIndex < RESERVOIR_SIZE) {
                reservoir[(int) randomIndex] = value;
            }
        }
        
        // Update summary stats
        sum += value;
        count++;
        if (value < min) min = value;
        if (value > max) max = value;
        lastUpdated = System.currentTimeMillis();
    }
    
    private int findBucket(double value) {
        for (int i = 0; i < BUCKET_BOUNDARIES.length; i++) {
            if (value <= BUCKET_BOUNDARIES[i]) {
                return i;
            }
        }
        return BUCKET_BOUNDARIES.length; // Overflow bucket
    }
    
    /**
     * Get percentile value (0-100)
     */
    public double getPercentile(double percentile) {
        if (count == 0) return 0;
        
        // Use reservoir for exact percentile calculation
        int sampleCount = (int) Math.min(count, RESERVOIR_SIZE);
        if (sampleCount == 0) return 0;
        
        double[] sorted = Arrays.copyOf(reservoir, sampleCount);
        Arrays.sort(sorted);
        
        double index = (percentile / 100.0) * (sampleCount - 1);
        int lower = (int) Math.floor(index);
        int upper = (int) Math.ceil(index);
        
        if (lower == upper || upper >= sampleCount) {
            return sorted[lower];
        }
        
        // Linear interpolation
        double fraction = index - lower;
        return sorted[lower] + fraction * (sorted[upper] - sorted[lower]);
    }
    
    /**
     * Get all standard percentiles
     */
    public Map<String, Double> getPercentiles() {
        Map<String, Double> percentiles = new HashMap<>();
        percentiles.put("p50", getPercentile(50));
        percentiles.put("p75", getPercentile(75));
        percentiles.put("p90", getPercentile(90));
        percentiles.put("p95", getPercentile(95));
        percentiles.put("p99", getPercentile(99));
        percentiles.put("p999", getPercentile(99.9));
        return percentiles;
    }
    
    /**
     * Get bucket distribution for visualization
     */
    public Map<String, Long> getBucketDistribution() {
        Map<String, Long> distribution = new HashMap<>();
        
        distribution.put("0-1ms", bucketCounts[0]);
        distribution.put("1-5ms", bucketCounts[1]);
        distribution.put("5-10ms", bucketCounts[2]);
        distribution.put("10-25ms", bucketCounts[3]);
        distribution.put("25-50ms", bucketCounts[4]);
        distribution.put("50-100ms", bucketCounts[5]);
        distribution.put("100-250ms", bucketCounts[6]);
        distribution.put("250-500ms", bucketCounts[7]);
        distribution.put("500-1000ms", bucketCounts[8]);
        distribution.put("1000-2500ms", bucketCounts[9]);
        distribution.put("2500-5000ms", bucketCounts[10]);
        distribution.put("5000-10000ms", bucketCounts[11]);
        distribution.put("10000ms+", bucketCounts[12]);
        
        return distribution;
    }
    
    /**
     * Get raw bucket counts array for compact storage
     */
    public long[] getBucketCounts() {
        return Arrays.copyOf(bucketCounts, bucketCounts.length);
    }
    
    /**
     * Get bucket boundaries
     */
    public static double[] getBucketBoundaries() {
        return Arrays.copyOf(BUCKET_BOUNDARIES, BUCKET_BOUNDARIES.length);
    }
    
    // Getters
    public String getMetricName() { return metricName; }
    public Map<String, String> getTags() { return tags; }
    public double getSum() { return sum; }
    public double getMin() { return count > 0 ? min : 0; }
    public double getMax() { return count > 0 ? max : 0; }
    public long getCount() { return count; }
    public double getMean() { return count > 0 ? sum / count : 0; }
    public long getCreatedAt() { return createdAt; }
    public long getLastUpdated() { return lastUpdated; }
    public long getTotalSamples() { return totalSamples; }
    
    /**
     * Reset the histogram
     */
    public synchronized void reset() {
        Arrays.fill(bucketCounts, 0);
        Arrays.fill(reservoir, 0);
        reservoirIndex = 0;
        totalSamples = 0;
        sum = 0;
        min = Double.MAX_VALUE;
        max = Double.MIN_VALUE;
        count = 0;
        lastUpdated = System.currentTimeMillis();
    }
    
    /**
     * Merge another histogram into this one
     */
    public synchronized void merge(MetricsHistogram other) {
        if (other == null || other.count == 0) return;
        
        for (int i = 0; i < bucketCounts.length; i++) {
            bucketCounts[i] += other.bucketCounts[i];
        }
        
        sum += other.sum;
        count += other.count;
        if (other.min < min) min = other.min;
        if (other.max > max) max = other.max;
        lastUpdated = System.currentTimeMillis();
        
        // Note: Merging reservoirs is approximate - we keep our own reservoir
        // For accurate merged percentiles, you'd need to re-sample
    }
    
    /**
     * Convert to map for API response
     */
    public Map<String, Object> toMap() {
        Map<String, Object> map = new HashMap<>();
        map.put("metricName", metricName);
        map.put("tags", tags);
        map.put("count", count);
        map.put("sum", sum);
        map.put("mean", getMean());
        map.put("min", getMin());
        map.put("max", getMax());
        map.put("percentiles", getPercentiles());
        map.put("buckets", getBucketDistribution());
        map.put("createdAt", createdAt);
        map.put("lastUpdated", lastUpdated);
        return map;
    }
}
