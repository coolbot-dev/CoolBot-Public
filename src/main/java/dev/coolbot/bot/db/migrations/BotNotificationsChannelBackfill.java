package dev.coolbot.bot.db.migrations;

import com.mongodb.client.FindIterable;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.services.BotNotificationsChannelResolver;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import org.bson.Document;

import static dev.coolbot.bot.db.dbutils.DBUtils.getAllObjectByColl;

/**
 * One-time style backfill: persist {@link GuildConfig#getBotNotificationsChannelId()} when unset
 * and a default channel can be resolved (bot must see the guild).
 */
public final class BotNotificationsChannelBackfill {

    private BotNotificationsChannelBackfill() {
    }

    public static int runOnce() {
        if (Bot.jda == null) {
            return 0;
        }
        FindIterable<Document> guilds = getAllObjectByColl("guilds");
        int updated = 0;
        for (Document doc : guilds) {
            try {
                GuildConfig cfg = GsonUtils.getGson().fromJson(doc.toJson(), GuildConfig.class);
                if (cfg == null || cfg.getGuildID() == null) {
                    continue;
                }
                String existing = cfg.getBotNotificationsChannelId();
                if (existing != null && !existing.isBlank()) {
                    continue;
                }
                Guild g = Bot.jda.getGuildById(cfg.getGuildID());
                if (g == null) {
                    continue;
                }
                String resolved = BotNotificationsChannelResolver.resolve(g, cfg);
                if (resolved == null) {
                    continue;
                }
                cfg.setBotNotificationsChannelId(resolved);
                GuildsUtils.updateGuildByConfigObject(cfg);
                updated++;
            } catch (Exception e) {
                Log.warn("BotNotificationsChannelBackfill row failed: " + e.getMessage());
            }
        }
        if (updated > 0) {
            Log.info("BotNotificationsChannelBackfill: persisted default channel for " + updated + " guild(s)");
        }
        return updated;
    }
}
