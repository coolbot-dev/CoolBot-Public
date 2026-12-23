package dev.coolbot.bot.services.rsi;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBObjectCache;
import dev.coolbot.bot.db.objects.RsiLink;
import dev.coolbot.bot.utils.GsonUtils;
import org.bson.Document;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.exists;
import static com.mongodb.client.model.Filters.gt;
import static com.mongodb.client.model.Filters.or;

/**
 * Repository for RSI account links (guild-scoped).
 * getByGuild uses the write-through cache in DBObjectCache (same as rosters and guild configs); invalidate on create/verify/save.
 */
public class RsiLinkRepository {

    private static final String COLLECTION = "rsi_links";

    public Optional<RsiLink> getByGuildAndUser(String guildId, String discordUserId) {
        Optional<List<RsiLink>> cached = DBObjectCache.getRsiLinksByGuild(guildId);
        if (cached.isPresent()) {
            return cached.get().stream()
                    .filter(l -> discordUserId.equals(l.getDiscordUserId()))
                    .findFirst();
        }
        String snowflakeId = RsiLink.snowflakeIdFor(guildId, discordUserId);
        Document doc = Bot.database.getCollection(COLLECTION).find(eq("snowflakeID", snowflakeId)).first();
        if (doc == null) return Optional.empty();
        return Optional.of(GsonUtils.getGson().fromJson(doc.toJson(), RsiLink.class));
    }

    public List<RsiLink> getByGuild(String guildId) {
        Optional<List<RsiLink>> cached = DBObjectCache.getRsiLinksByGuild(guildId);
        if (cached.isPresent()) {
            return cached.get();
        }
        var docs = Bot.database.getCollection(COLLECTION).find(eq("guildId", guildId));
        List<RsiLink> result = new ArrayList<>();
        for (Document doc : docs) {
            result.add(GsonUtils.getGson().fromJson(doc.toJson(), RsiLink.class));
        }
        DBObjectCache.putRsiLinksByGuild(guildId, result);
        return result;
    }

    public RsiLink createPending(String discordUserId, String guildId, String code) {
        RsiLink link = new RsiLink(RsiLink.snowflakeIdFor(guildId, discordUserId), discordUserId, guildId);
        link.setCode(code);
        link.updateSelf();
        DBObjectCache.invalidateRsiLinksByGuild(guildId);
        return link;
    }

    public void verify(RsiLink link, String rsiHandle) {
        verify(link, rsiHandle, 0L);
    }

    /**
     * @param rsiEnlistedAtEpoch start of enlisted day UTC from profile scrape; 0 to leave unset
     */
    public void verify(RsiLink link, String rsiHandle, long rsiEnlistedAtEpoch) {
        String sanitized = RsiProfileScraper.sanitizeHandle(rsiHandle);
        if (sanitized == null) {
            throw new IllegalArgumentException("RSI handle is empty after sanitization");
        }
        link.setRsiHandle(sanitized);
        link.setVerifiedAt(System.currentTimeMillis());
        link.setCode(null);
        if (rsiEnlistedAtEpoch > 0L) {
            link.setRsiEnlistedAt(rsiEnlistedAtEpoch);
        }
        link.updateSelf();
        DBObjectCache.invalidateRsiLinksByGuild(link.getGuildId());
    }

    public void save(RsiLink link) {
        link.updateSelf();
        DBObjectCache.invalidateRsiLinksByGuild(link.getGuildId());
    }

    /**
     * Verified links with a handle but no stored enlist date (for backfill).
     */
    public List<RsiLink> listVerifiedMissingEnlisted(int limit) {
        int cap = Math.max(1, Math.min(50_000, limit));
        var filter = and(
                gt("verifiedAt", 0L),
                or(
                        eq("rsiEnlistedAt", 0L),
                        exists("rsiEnlistedAt", false)
                )
        );
        var docs = Bot.database.getCollection(COLLECTION)
                .find(filter)
                .limit(cap);
        List<RsiLink> result = new ArrayList<>();
        for (Document doc : docs) {
            RsiLink row = GsonUtils.getGson().fromJson(doc.toJson(), RsiLink.class);
            if (row != null
                    && row.getRsiHandle() != null
                    && !row.getRsiHandle().isBlank()
                    && row.isVerified()
                    && row.getRsiEnlistedAt() <= 0L) {
                result.add(row);
            }
        }
        return result;
    }
}
