package dev.coolbot.bot.api.v1.controllers;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.internal.utils.Checks;
import org.bson.Document;
import org.bson.types.ObjectId;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class ParamValidator {
    public static ParamValidationResult require(String value, String name) {
        if (value == null || value.equals("invalid") || value.equals("INVALID")) {
            return ParamValidationResult.error(name + " is null or invalid!");
        }
        return ParamValidationResult.ok();
    }

    public static ParamValidationResult requireSnowflake(String value, String name) {
        ParamValidationResult base = require(value, name);
        if (!base.isOk()) return base;
        try {
            Checks.isSnowflake(value);
            return ParamValidationResult.ok();
        } catch (Exception e) {
            return ParamValidationResult.error(name + " is not a valid snowflake!");
        }
    }

    public static ParamValidationResult requireNotBlank(String value, String name) {
        if (value == null || value.isBlank()) {
            return ParamValidationResult.error(name + " is required!");
        }
        return ParamValidationResult.ok();
    }

    /**
     * Cool Bot roster document IDs (e.g. hex from UUID) - not Discord snowflakes. Use this instead of
     * {@link #requireSnowflake(String, String)} for rosterId parameters.
     */
    public static ParamValidationResult requireRosterId(String value, String name) {
        ParamValidationResult base = requireNotBlank(value, name);
        if (!base.isOk()) {
            return base;
        }
        String v = value.trim();
        if (v.length() < 4 || v.length() > 80) {
            return ParamValidationResult.error(name + " has invalid length");
        }
        if (!v.matches("[a-zA-Z0-9_-]+")) {
            return ParamValidationResult.error(name + " has invalid format");
        }
        return ParamValidationResult.ok();
    }

    /**
     * Converts a dashboard user ID to a Discord user ID (snowflake), or returns 'invalid' if not possible.
     */
    public static String convertUserID(String dashId) {
        if (dashId == null) {
            return "invalid";
        }
        String trimmed = dashId.trim();
        if (trimmed.isEmpty()) {
            return "invalid";
        }
        // Some deploys/session providers place Discord snowflake directly in JWT/header userId.
        // Accept that shape first so user endpoints do not depend on dash-id lookup.
        try {
            Checks.isSnowflake(trimmed);
            return trimmed;
        } catch (Exception ignored) {
            // Not a raw snowflake; continue through dashboard-id conversion paths.
        }
        String id = UsersUtils.findUserByDashId(dashId);
        if (id != null) {
            try {
                Checks.isSnowflake(id);
                return id;
            } catch (Exception e) {
                // continue to try DB lookup
            }
        }
        try {
            MongoDatabase database = Bot.dashMongoDatabase;
            if (database == null) {
                return "invalid";
            }
            MongoCollection<Document> accounts = database.getCollection("accounts");
            Document doc = accounts.find(com.mongodb.client.model.Filters.eq("userId", new ObjectId(dashId))).first();
            if (doc == null) {
                return "invalid";
            }
            String discordId = doc.get("providerAccountId").toString();
            Log.format(dev.coolbot.bot.utils.LogLevel.INFO, "Updated user %s dashboard id (%s)", discordId, dashId);
            UsersUtils.findUserByID(discordId).setDashId(dashId).updateSelf();
            return discordId;
        } catch (IllegalArgumentException e) {
            return "invalid";
        } catch (Exception e) {
            Log.logStackTrace(e);
            return "invalid";
        }
    }

    // Additional helpers for pagination and strings
    public static int getInt(spark.Request req, String name, int def, int min, int max) {
        try {
            String v = req.queryParams(name);
            if (v == null) return def;
            int i = Integer.parseInt(v);
            if (i < min) return min;
            if (i > max) return max;
            return i;
        } catch (Exception e) {
            return def;
        }
    }

    public static String getString(spark.Request req, String name, String def) {
        String v = req.queryParams(name);
        return (v == null || v.isBlank()) ? def : v;
    }
} 