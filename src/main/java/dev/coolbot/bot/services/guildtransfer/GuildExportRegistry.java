package dev.coolbot.bot.services.guildtransfer;

import com.mongodb.client.model.Projections;
import dev.coolbot.bot.Bot;
import org.bson.Document;
import org.bson.conversions.Bson;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static com.mongodb.client.model.Filters.elemMatch;
import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.in;
import static com.mongodb.client.model.Filters.or;
import static com.mongodb.client.model.Filters.regex;

/**
 * Ordered registry of all guild-scoped Mongo collections for full export/import.
 */
public final class GuildExportRegistry {

    private static final List<GuildExportCollection> COLLECTIONS = buildRegistry();

    // Only explicitly reviewed data collections may go into an unencrypted archive.
    private static final Set<String> RAW_DATA = Set.of(
            "roster", "roster_archive", "roster_timeline_entries", "roster_reminders",
            "roster_notification_optins", "roster_feedback_optins", "roster_votes",
            "roster_vote_slots", "roster_feedback", "roster_changelog",
            "embeds", "componentsv2", "polls", "tickets", "ticket_categories", "starboard",
            "timeline", "voice_timeline_tags", "rsi_links", "rsi_compare_reports",
            "guild_lifecycle_members", "guild_basic_user_stats", "guild_audit_log",
            "credit_transactions", "ai_usage_events", "exhang_reminders", "games",
            "guild_kb_articles", "guild_kb_revisions", "guild_kb_ratings",
            "guild_analytics", "user_analytics", "guildactivity", "insights_reports",
            "guildmessages", "guild_message_embeddings"
    );

    static List<GuildExportCollection> rawCollections() {
        List<GuildExportCollection> entries = new ArrayList<>();
        for (GuildExportCollection entry : COLLECTIONS) {
            if (RAW_DATA.contains(entry.collectionName())) entries.add(entry);
        }
        entries.add(new GuildExportCollection("roster_workflow_runs", ctx ->
                or(in("rosterId", ctx.rosterIds()), in("workflowId", ctx.workflowIds()))));
        for (String name : List.of("voice_coordination_sessions", "voice_coordination_operations")) {
            entries.add(new GuildExportCollection(name, ctx -> eq("guildId", ctx.guildId())));
        }
        // Older records keyed only by channel cannot be attributed without Discord.
        for (String name : List.of("reactionroles", "suggestions", "voicechannels")) {
            entries.add(new GuildExportCollection(name, ctx ->
                    or(eq("guildId", ctx.guildId()), eq("guildID", ctx.guildId()))));
        }
        return List.copyOf(entries);
    }

    private GuildExportRegistry() {
    }

    public static List<GuildExportCollection> collections() {
        return COLLECTIONS;
    }

    public static GuildExportContext buildContext(String guildId, net.dv8tion.jda.api.entities.Guild guild) {
        Set<String> channelIds = new HashSet<>();
        if (guild != null) {
            guild.getChannels().forEach(ch -> channelIds.add(ch.getId()));
        }

        Set<String> rosterIds = new HashSet<>();
        for (String name : List.of("roster", "roster_archive")) {
            collectIds(name, eq("guildID", guildId), rosterIds);
        }
        Set<String> workflowIds = new HashSet<>();
        collectIds("workflows", eq("guildId", guildId), workflowIds);

        return new GuildExportContext(guildId, guild, channelIds, rosterIds, workflowIds);
    }

    private static void collectIds(String collection, Bson filter, Set<String> ids) {
        Bot.database.getCollection(collection).find(filter)
                .projection(Projections.include("snowflakeID")).forEach(doc -> {
                    String id = doc.getString("snowflakeID");
                    if (id != null && !id.isBlank()) ids.add(id);
                });
    }

    private static List<GuildExportCollection> buildRegistry() {
        List<GuildExportCollection> list = new ArrayList<>();

        list.add(new GuildExportCollection("guilds", ctx -> eq("snowflakeID", ctx.guildId())));
        list.add(new GuildExportCollection("featureauth", "id", ctx -> {
            Document guildDoc = Bot.database.getCollection("guilds").find(eq("snowflakeID", ctx.guildId())).first();
            if (guildDoc == null) {
                return null;
            }
            List<String> tokenIds = guildDoc.getList("authTokens", String.class);
            if (tokenIds == null || tokenIds.isEmpty()) {
                return null;
            }
            return in("id", tokenIds);
        }));
        list.add(guildIdCollection("guild_ai_configs"));
        list.add(guildIdCollection("rsi_compare_config"));
        list.add(guildIdCollection("analytics_config"));
        list.add(guildIdCollection("guild_branding_profiles"));
        list.add(guildIdCollection("guild_ai_credits"));
        list.add(new GuildExportCollection("api_keys", ctx -> eq("guildId", ctx.guildId())));
        list.add(guildIdCollection("roster_showcase_config"));
        list.add(new GuildExportCollection("roster_vote_config", ctx -> eq("guildId", ctx.guildId())));
        list.add(guildIdCollection("roster_vote_board_config"));

        list.add(new GuildExportCollection("embeds", ctx -> eq("guildID", ctx.guildId())));
        list.add(new GuildExportCollection("componentsv2", ctx -> eq("guildID", ctx.guildId())));
        list.add(new GuildExportCollection("workflows", ctx -> eq("guildId", ctx.guildId())));
        list.add(new GuildExportCollection("workflow_versions", ctx -> {
            if (ctx.workflowIds().isEmpty()) {
                return null;
            }
            List<Bson> versionFilters = new ArrayList<>();
            for (String workflowId : ctx.workflowIds()) {
                versionFilters.add(regex("snowflakeID", Pattern.compile("^" + Pattern.quote(workflowId) + ":")));
            }
            return or(versionFilters);
        }));
        list.add(new GuildExportCollection("workflow_execution_logs", ctx -> eq("guildId", ctx.guildId())));
        list.add(new GuildExportCollection("global_variables", ctx -> eq("guildId", ctx.guildId())));
        list.add(new GuildExportCollection("polls", ctx -> eq("guildID", ctx.guildId())));
        list.add(new GuildExportCollection("tickets", ctx -> eq("guildId", ctx.guildId())));
        list.add(new GuildExportCollection("ticket_categories", ctx -> eq("guildId", ctx.guildId())));
        list.add(new GuildExportCollection("starboard", ctx -> eq("guildID", ctx.guildId())));
        list.add(new GuildExportCollection("timeline", ctx -> eq("guildID", ctx.guildId())));
        list.add(new GuildExportCollection("voice_timeline_tags", ctx -> eq("guildId", ctx.guildId())));
        list.add(new GuildExportCollection("vcman_user_defaults", ctx -> eq("guildId", ctx.guildId())));
        list.add(new GuildExportCollection("voicechannels", ctx -> {
            if (ctx.channelIds().isEmpty()) {
                return null;
            }
            return in("snowflakeID", ctx.channelIds());
        }));
        list.add(new GuildExportCollection("reactionroles", ctx -> {
            if (ctx.channelIds().isEmpty()) {
                return null;
            }
            return in("channelSnowflakeID", ctx.channelIds());
        }));
        list.add(new GuildExportCollection("suggestions", ctx -> {
            if (ctx.channelIds().isEmpty()) {
                return null;
            }
            return in("channelID", ctx.channelIds());
        }));
        list.add(new GuildExportCollection("rsi_links", ctx -> eq("guildId", ctx.guildId())));
        list.add(new GuildExportCollection("rsi_compare_reports", ctx -> eq("guildId", ctx.guildId())));
        list.add(new GuildExportCollection("guild_lifecycle_members", ctx -> eq("guildId", ctx.guildId())));
        list.add(guildIdCollection("guild_basic_user_stats"));
        list.add(new GuildExportCollection("guild_audit_log", ctx -> eq("guildId", ctx.guildId())));
        list.add(new GuildExportCollection("credit_transactions", ctx -> eq("guildId", ctx.guildId())));
        list.add(new GuildExportCollection("ai_usage_events", ctx -> eq("guildId", ctx.guildId())));
        list.add(new GuildExportCollection("exhang_reminders", ctx -> eq("guildId", ctx.guildId())));
        list.add(new GuildExportCollection("games", "gameID", ctx -> eq("guildID", ctx.guildId())));

        list.add(new GuildExportCollection("roster", ctx -> eq("guildID", ctx.guildId())));
        list.add(new GuildExportCollection("roster_archive", ctx -> eq("guildID", ctx.guildId())));
        list.add(new GuildExportCollection("roster_timeline_entries", ctx -> eq("guildId", ctx.guildId())));
        list.add(new GuildExportCollection("roster_reminders", ctx -> eq("guildId", ctx.guildId())));
        list.add(new GuildExportCollection("roster_notification_optins", ctx ->
                regex("snowflakeID", Pattern.compile(".*:" + Pattern.quote(ctx.guildId()) + "$"))));
        list.add(new GuildExportCollection("roster_feedback_optins", ctx ->
                regex("snowflakeID", Pattern.compile(".*:" + Pattern.quote(ctx.guildId()) + "$"))));
        list.add(new GuildExportCollection("roster_votes", ctx -> eq("guildId", ctx.guildId())));
        list.add(new GuildExportCollection("roster_vote_slots", ctx -> eq("guildId", ctx.guildId())));
        list.add(new GuildExportCollection("roster_feedback", ctx -> {
            if (ctx.rosterIds().isEmpty()) {
                return null;
            }
            return in("rosterId", ctx.rosterIds());
        }));
        list.add(new GuildExportCollection("roster_changelog", ctx -> {
            if (ctx.rosterIds().isEmpty()) {
                return null;
            }
            return in("rosterId", ctx.rosterIds());
        }));
        list.add(new GuildExportCollection("federations", ctx ->
                or(eq("hostGuildId", ctx.guildId()), elemMatch("memberGuilds", eq("guildId", ctx.guildId())))));

        list.add(new GuildExportCollection("ccu_server_settings", ctx -> eq("serverId", ctx.guildId())));
        list.add(new GuildExportCollection("ccu_listings", ctx -> eq("serverIds", ctx.guildId())));
        list.add(new GuildExportCollection("ccu_uploads", ctx -> eq("serverIds", ctx.guildId())));

        list.add(new GuildExportCollection("guild_kb_articles", ctx -> eq("guildId", ctx.guildId())));
        list.add(new GuildExportCollection("guild_kb_revisions", ctx -> eq("guildId", ctx.guildId())));
        list.add(new GuildExportCollection("guild_kb_ratings", ctx -> eq("guildId", ctx.guildId())));

        list.add(guildIdCollection("guild_analytics"));
        list.add(new GuildExportCollection("user_analytics", ctx -> eq("guildId", ctx.guildId())));
        list.add(new GuildExportCollection("guildactivity", ctx ->
                regex("snowflakeID", Pattern.compile("^" + Pattern.quote(ctx.guildId()) + ":"))));
        list.add(new GuildExportCollection("insights_reports", ctx -> eq("guildId", ctx.guildId())));

        list.add(new GuildExportCollection("guildmessages", ctx -> eq("guildID", ctx.guildId())));
        list.add(new GuildExportCollection("guild_message_embeddings", ctx -> eq("guildId", ctx.guildId())));

        return List.copyOf(list);
    }

    private static GuildExportCollection guildIdCollection(String collectionName) {
        return new GuildExportCollection(collectionName, ctx -> or(
                eq("snowflakeID", ctx.guildId()),
                eq("guildId", ctx.guildId()),
                eq("guildID", ctx.guildId())
        ));
    }
}
