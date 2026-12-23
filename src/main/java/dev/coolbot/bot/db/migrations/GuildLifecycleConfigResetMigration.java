package dev.coolbot.bot.db.migrations;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.ReplaceOptions;
import com.mongodb.client.model.Updates;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.services.lifecycle.LifecycleConfig;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import org.bson.Document;

import java.util.Date;

import static com.mongodb.client.model.Filters.eq;

/**
 * One-time migration: resets persisted lifecycle configuration on every guild that has it to
 * {@link LifecycleConfig} defaults (same shape as {@link LifecycleConfig#persist}).
 */
public final class GuildLifecycleConfigResetMigration {

    private static final String MIGRATION_NAME = "guild_lifecycle_storage_clear_v1";

    private GuildLifecycleConfigResetMigration() {
    }

    public static void runMigration() {
        try {
            if (isCompleted()) {
                Log.info("GuildLifecycleConfigResetMigration: already completed, skipping");
                return;
            }
            String path = "storage." + LifecycleConfig.STORAGE_KEY;
            Document defaults = Document.parse(GsonUtils.getGson().toJson(new LifecycleConfig()));
            Log.info("GuildLifecycleConfigResetMigration: $set " + path + " to defaults on all guild documents that have it");
            MongoCollection<Document> guilds = Bot.database.getCollection("guilds");
            long modified = guilds.updateMany(
                    Filters.exists(path, true),
                    Updates.set(path, defaults)
            ).getModifiedCount();
            markComplete();
            Log.info("GuildLifecycleConfigResetMigration: completed; updated " + modified + " guild document(s)");
        } catch (Exception e) {
            Log.error("GuildLifecycleConfigResetMigration failed: " + e.getMessage(), e);
            throw new RuntimeException("GuildLifecycleConfigResetMigration failed", e);
        }
    }

    private static boolean isCompleted() {
        MongoCollection<Document> migrations = Bot.database.getCollection("_migrations");
        Document doc = migrations.find(eq("name", MIGRATION_NAME)).first();
        return doc != null && doc.getBoolean("completed", false);
    }

    private static void markComplete() {
        MongoCollection<Document> migrations = Bot.database.getCollection("_migrations");
        Document migrationDoc = new Document()
                .append("name", MIGRATION_NAME)
                .append("completed", true)
                .append("completedAt", new Date())
                .append("description", "One-time reset of storage.lifecycle to default LifecycleConfig on all guilds that had it");
        migrations.replaceOne(eq("name", MIGRATION_NAME), migrationDoc, new ReplaceOptions().upsert(true));
    }
}
