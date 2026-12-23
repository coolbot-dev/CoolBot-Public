package dev.coolbot.bot.utils;

import dev.coolbot.bot.Bot;

import java.util.Map;

/**
 * Version formatting helpers. {@link Bot#versionString} stays semver-only ({@code v-2.60.28}) for
 * updates, JAR naming, and S3 comparisons. Use {@link #getDisplayVersion()} for human-facing labels.
 */
public final class VersionUtils {

    private VersionUtils() {
    }

    /** Semver without the {@code v-} prefix, e.g. {@code 2.60.28}. */
    public static String getCoreVersion() {
        if (Bot.versionString == null || Bot.versionString.isBlank()) {
            return "";
        }
        return Bot.versionString.startsWith("v-") ? Bot.versionString.substring(2) : Bot.versionString;
    }

    /** Canonical prefixed version, e.g. {@code v-2.60.28}. */
    public static String getPrefixedVersion() {
        if (Bot.versionString == null || Bot.versionString.isBlank()) {
            return "unknown";
        }
        return Bot.versionString;
    }

    /** Optional suffix from config, e.g. {@code " (OSS)"} or empty. */
    public static String getDisplaySuffix() {
        if (Bot.config == null) {
            return "";
        }
        String suffix = Bot.config.getVersionDisplaySuffix();
        if (suffix == null || suffix.isBlank()) {
            return "";
        }
        suffix = suffix.trim();
        if (!suffix.startsWith("(")) {
            suffix = "(" + suffix.replaceAll("^\\(|\\)$", "") + ")";
        }
        return " " + suffix;
    }

    /** Human-facing version, e.g. {@code v-2.60.28 (OSS)}. */
    public static String getDisplayVersion() {
        String base = getPrefixedVersion();
        if ("unknown".equals(base)) {
            return base;
        }
        return base + getDisplaySuffix();
    }

    /** Writes {@code version} (semver) and {@code versionDisplay} (label) into a response map. */
    public static void putVersionFields(Map<String, Object> map) {
        map.put("version", getPrefixedVersion());
        map.put("versionDisplay", getDisplayVersion());
    }
}
