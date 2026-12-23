package dev.coolbot.bot.db.migrations;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.ReplaceOptions;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.GuildAdminSettings;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import org.bson.Document;

import java.util.Date;

import static com.mongodb.client.model.Filters.eq;
import static dev.coolbot.bot.db.dbutils.DBUtils.getAllObjectByColl;
import static dev.coolbot.bot.db.dbutils.DBUtils.updateObjInDB;

/**
 * One-time: rewrite {@link GuildFeatureType#TICKETS} options from the pre-category-overrides
 * schema ({@code role}/{@code channel}/{@code category}) to {@code manager_role}/{@code transcript_channel}.
 */
public final class TicketsGuildFeatureOptionsMigration {

    private static final String MIGRATION_NAME = "tickets_guild_feature_options_v1";

    private TicketsGuildFeatureOptionsMigration() {
    }

    public static void runMigration() {
        try {
            if (isCompleted()) {
                Log.info("TicketsGuildFeatureOptionsMigration: already completed, skipping");
                return;
            }
            int guildsUpdated = 0;
            for (Document guildDoc : getAllObjectByColl("guilds")) {
                GuildConfig gc = GsonUtils.getGson().fromJson(guildDoc.toJson(), GuildConfig.class);
                if (gc == null || gc.features == null || gc.features.isEmpty()) {
                    continue;
                }
                boolean changed = false;
                for (GuildFeature feature : gc.features) {
                    if (feature == null || feature.type != GuildFeatureType.TICKETS) {
                        continue;
                    }
                    if (GuildAdminSettings.migrateTicketsFeatureOptions(feature)) {
                        changed = true;
                    }
                }
                if (changed) {
                    updateObjInDB(gc, false);
                    guildsUpdated++;
                }
            }
            markComplete();
            Log.info("TicketsGuildFeatureOptionsMigration: completed; updated " + guildsUpdated + " guild document(s)");
        } catch (Exception e) {
            Log.error("TicketsGuildFeatureOptionsMigration failed: " + e.getMessage(), e);
            throw new RuntimeException("TicketsGuildFeatureOptionsMigration failed", e);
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
                .append("description", "Normalize TICKETS guild feature options to manager_role + transcript_channel");
        migrations.replaceOne(eq("name", MIGRATION_NAME), migrationDoc, new ReplaceOptions().upsert(true));
    }
}
