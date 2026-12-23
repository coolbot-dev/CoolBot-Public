package dev.coolbot.bot.services.guildtransfer;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBObjectCache;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.utils.Log;

/**
 * Refreshes in-memory caches after a guild import.
 */
public final class GuildImportCacheRefresh {

    private GuildImportCacheRefresh() {
    }

    public static void refresh(String guildId) {
        DBObjectCache.remove("guilds", guildId);
        DBObjectCache.invalidateRsiLinksByGuild(guildId);

        if (Bot.guildManagers == null) {
            return;
        }
        GuildManager gm = Bot.guildManagers.get(guildId);
        if (gm == null) {
            return;
        }
        try {
            gm.reloadAnalyticsCache();
            gm.reloadWorkflows();
        } catch (Exception e) {
            Log.info("[guild-import] cache refresh partial failure guildId=" + guildId + " error=" + e.getMessage());
        }
    }
}
