package dev.coolbot.bot.services.federation;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.FederationUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.Federation;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.services.BotGuildNotifications;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.channel.concrete.ThreadChannel;
import net.dv8tion.jda.api.entities.channel.middleman.GuildMessageChannel;

import java.awt.Color;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class FederationRelayService {

    private FederationRelayService() {
    }

    public static void announceFederationActivated(Federation federation, String actorUserId) {
        if (federation == null) {
            return;
        }
        Set<String> guildIds = participantGuildIds(federation);
        MessageEmbed embed = new EmbedBuilder()
            .setTitle("Federation active")
            .setDescription("Federation **" + (federation.getTitle() != null ? federation.getTitle() : federation.getSnowflakeID()) + "** is now **active**.")
            .setColor(new Color(0x5865F2))
            .setFooter("Mode: " + federation.getMode())
            .build();
        for (String gid : guildIds) {
            boolean ok = postAnnouncementForGuild(gid, federation, embed);
            if (!ok) {
                federation.setRelayDegraded(true);
                Guild g = Bot.jda != null ? Bot.jda.getGuildById(gid) : null;
                if (g != null) {
                    GuildConfig cfg = GuildsUtils.findGuildByID(gid);
                    BotGuildNotifications.sendPlain(g, cfg,
                        "Federation relay: could not post activation announcement for federation `" + federation.getSnowflakeID() + "`. Check announcement channel/thread permissions.");
                }
            }
        }
        if (federation.isRelayDegraded()) {
            FederationUtils.save(federation);
        }
    }

    private static Set<String> participantGuildIds(Federation f) {
        Set<String> ids = new LinkedHashSet<>();
        if (f.getHostGuildId() != null) {
            ids.add(f.getHostGuildId());
        }
        for (Federation.MemberEntry m : f.getMemberGuilds()) {
            if (m.guildId != null && !"declined".equals(m.status) && !"left".equals(m.status)) {
                ids.add(m.guildId);
            }
        }
        return ids;
    }

    /** Returns true if a message was sent (or non-configured announcements treated as ok). */
    public static boolean postAnnouncementForGuild(String guildId, Federation federation, MessageEmbed embed) {
        Guild guild = Bot.jda != null ? Bot.jda.getGuildById(guildId) : null;
        if (guild == null) {
            return false;
        }
        Federation.GuildRelayBundle bundle = federation.getRelayByGuildId().get(guildId);
        if (bundle == null || bundle.announcements == null) {
            GuildMessageChannel ch = fallbackChannel(guild);
            if (ch == null) {
                return false;
            }
            ch.sendMessageEmbeds(embed).complete();
            return true;
        }
        return sendAnnouncement(guild, bundle.announcements, embed);
    }

    private static GuildMessageChannel fallbackChannel(Guild guild) {
        var defaultUnion = guild.getDefaultChannel();
        if (defaultUnion != null && guild.getSelfMember() != null) {
            GuildMessageChannel def = defaultUnion.asStandardGuildMessageChannel();
            if (def != null && guild.getSelfMember().hasAccess(def)) {
                return def;
            }
        }
        return guild.getChannels().stream()
            .filter(c -> c instanceof GuildMessageChannel)
            .filter(c -> guild.getSelfMember() != null && guild.getSelfMember().hasAccess(c))
            .map(c -> (GuildMessageChannel) c)
            .findFirst()
            .orElse(null);
    }

    private static boolean sendAnnouncement(Guild guild, Federation.RelayTarget t, MessageEmbed embed) {
        if (t == null || t.mode == null) {
            GuildMessageChannel fb = fallbackChannel(guild);
            if (fb == null) {
                return false;
            }
            try {
                fb.sendMessageEmbeds(embed).complete();
                return true;
            } catch (Exception e) {
                return false;
            }
        }
        try {
            switch (t.mode) {
                case "existing_thread" -> {
                    if (t.threadId == null || t.threadId.isBlank()) {
                        return false;
                    }
                    ThreadChannel th = guild.getChannelById(ThreadChannel.class, t.threadId);
                    if (th == null || guild.getSelfMember() == null || !guild.getSelfMember().hasAccess(th)) {
                        return false;
                    }
                    th.sendMessageEmbeds(embed).complete();
                    return true;
                }
                case "channel" -> {
                    if (t.channelId == null || t.channelId.isBlank()) {
                        return false;
                    }
                    GuildMessageChannel ch = guild.getChannelById(GuildMessageChannel.class, t.channelId);
                    if (ch == null || guild.getSelfMember() == null || !guild.getSelfMember().hasAccess(ch)) {
                        return false;
                    }
                    ch.sendMessageEmbeds(embed).complete();
                    return true;
                }
                case "thread_under_channel" -> {
                    if (t.parentChannelId == null || t.parentChannelId.isBlank()) {
                        return false;
                    }
                    GuildMessageChannel parent = guild.getChannelById(GuildMessageChannel.class, t.parentChannelId);
                    if (parent == null || guild.getSelfMember() == null || !guild.getSelfMember().hasAccess(parent)) {
                        return false;
                    }
                    parent.sendMessageEmbeds(embed).complete();
                    return true;
                }
                default -> {
                    GuildMessageChannel fb = fallbackChannel(guild);
                    if (fb == null) {
                        return false;
                    }
                    fb.sendMessageEmbeds(embed).complete();
                    return true;
                }
            }
        } catch (Exception e) {
            return false;
        }
    }

    /** Forward a bridged line to peer guilds' announcement targets (text-only v1). */
    public static void forwardBridgeMessage(Federation federation, String fromGuildId, String authorLabel, String content) {
        if (federation == null || content == null || content.isBlank()) {
            return;
        }
        Set<String> targets = participantGuildIds(federation);
        targets.remove(fromGuildId);
        String line = "**[" + authorLabel + "]** " + content;
        MessageEmbed embed = new EmbedBuilder()
            .setDescription(line)
            .setColor(Color.DARK_GRAY)
            .setFooter("Federation bridge · " + federation.getSnowflakeID())
            .build();
        for (String gid : targets) {
            boolean ok = postAnnouncementForGuild(gid, federation, embed);
            if (!ok) {
                federation.setRelayDegraded(true);
                Guild g = Bot.jda != null ? Bot.jda.getGuildById(gid) : null;
                if (g != null) {
                    GuildConfig cfg = GuildsUtils.findGuildByID(gid);
                    BotGuildNotifications.sendPlain(g, cfg,
                        "Federation bridge failed to deliver to guild " + gid + " (federation `" + federation.getSnowflakeID() + "`).");
                }
            }
        }
        if (federation.isRelayDegraded()) {
            FederationUtils.save(federation);
        }
    }

    public static List<String> peerGuildIds(Federation f, String guildId) {
        List<String> all = new ArrayList<>(participantGuildIds(f));
        all.removeIf(g -> g.equals(guildId));
        return all;
    }
}
