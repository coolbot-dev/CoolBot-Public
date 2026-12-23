package dev.coolbot.bot;

/**
 * S3 (or S3-compatible) credentials and connection settings.
 * Region/endpoint/bucket have defaults, but must be preserved across config save —
 * Gson skips field initializers when deserializing, so omitted/null JSON fields
 * would otherwise wipe them.
 */
public class S3Config {

    public static final String DEFAULT_REGION = "region";
    public static final String DEFAULT_ENDPOINT = "s3";
    public static final String DEFAULT_BUCKET = "coolbot";

    private String S3_KEY;
    private String S3_SECRET;
    private String S3_REGION;
    private String S3_ENDPOINT;
    private String S3_BUCKET;

    /** Gson / default construction. */
    public S3Config() {
        this(null, null, null, null, null);
    }

    /**
     * Key/secret only. Connection fields stay unset so {@link #merge} can preserve
     * existing region/endpoint/bucket; getters and {@link #withDefaults()} supply defaults.
     */
    public S3Config(String S3_KEY, String S3_SECRET) {
        this.S3_KEY = S3_KEY;
        this.S3_SECRET = S3_SECRET;
    }

    public S3Config(String S3_KEY, String S3_SECRET, String S3_REGION, String S3_ENDPOINT, String S3_BUCKET) {
        this.S3_KEY = S3_KEY;
        this.S3_SECRET = S3_SECRET;
        this.S3_REGION = firstNonBlank(S3_REGION, DEFAULT_REGION);
        this.S3_ENDPOINT = firstNonBlank(S3_ENDPOINT, DEFAULT_ENDPOINT);
        this.S3_BUCKET = firstNonBlank(S3_BUCKET, DEFAULT_BUCKET);
    }

    /**
     * Prefer non-blank values from {@code incoming}, then {@code existing}, then defaults.
     * Used when a client updates only key/secret and must not wipe connection settings.
     */
    public static S3Config merge(S3Config existing, S3Config incoming) {
        if (incoming == null) {
            return existing != null ? existing.withDefaults() : new S3Config();
        }
        String key = firstNonBlank(incoming.S3_KEY, existing != null ? existing.S3_KEY : null);
        String secret = firstNonBlank(incoming.S3_SECRET, existing != null ? existing.S3_SECRET : null);
        String region = firstNonBlank(
                incoming.S3_REGION,
                existing != null ? existing.S3_REGION : null,
                DEFAULT_REGION);
        String endpoint = firstNonBlank(
                incoming.S3_ENDPOINT,
                existing != null ? existing.S3_ENDPOINT : null,
                DEFAULT_ENDPOINT);
        String bucket = firstNonBlank(
                incoming.S3_BUCKET,
                existing != null ? existing.S3_BUCKET : null,
                DEFAULT_BUCKET);
        return new S3Config(key, secret, region, endpoint, bucket);
    }

    /** Fill any null/blank region/endpoint/bucket with defaults (after Gson load). */
    public S3Config withDefaults() {
        return new S3Config(S3_KEY, S3_SECRET, S3_REGION, S3_ENDPOINT, S3_BUCKET);
    }

    public String getS3_KEY() {
        return S3_KEY;
    }

    public String getS3_SECRET() {
        return S3_SECRET;
    }

    public String getS3_REGION() {
        return firstNonBlank(S3_REGION, DEFAULT_REGION);
    }

    public String getS3_ENDPOINT() {
        return firstNonBlank(S3_ENDPOINT, DEFAULT_ENDPOINT);
    }

    public String getS3_BUCKET() {
        return firstNonBlank(S3_BUCKET, DEFAULT_BUCKET);
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    @Override
    public String toString() {
        return "S3Config{" +
                "key=[redacted], " +
                "secret=[redacted], " +
                "region='" + getS3_REGION() + "', " +
                "endpoint='" + getS3_ENDPOINT() + "', " +
                "bucket='" + getS3_BUCKET() + "'" +
                '}';
    }
}
