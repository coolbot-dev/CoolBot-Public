package dev.coolbot.bot.utils;

import spark.Spark;

/**
 * Releasing the embedded Spark port before the new JVM starts its API during zero-downtime update/restart.
 */
public final class SparkHandoff {

    private SparkHandoff() {}

    /**
     * Stops Spark/Jetty on the <em>outgoing</em> process so the replacement can bind the same port immediately
     * after {@code SHUTDOWN_COMPLETE}. Safe to call if the API was never started.
     */
    public static void stopEmbeddedServerQuietly() {
        try {
            Spark.stop();
        } catch (Throwable t) {
            Log.warn("Spark.stop during handoff (ignored): " + t.getMessage());
        }
    }
}
