package dev.coolbot.bot.listeners;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildMessageUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.GuildMessage;
import dev.coolbot.bot.managers.GuildDebouncedEmbeds;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.Checks;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.InviteJoinTracker;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.audit.ActionType;
import net.dv8tion.jda.api.audit.AuditLogEntry;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.SelfUser;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.events.Event;
import net.dv8tion.jda.api.events.channel.ChannelCreateEvent;
import net.dv8tion.jda.api.events.channel.ChannelDeleteEvent;
import net.dv8tion.jda.api.events.channel.update.ChannelUpdateNameEvent;
import net.dv8tion.jda.api.events.guild.GenericGuildEvent;
import net.dv8tion.jda.api.events.guild.GuildBanEvent;
import net.dv8tion.jda.api.events.guild.GuildReadyEvent;
import net.dv8tion.jda.api.events.guild.GuildUnbanEvent;
import net.dv8tion.jda.api.events.guild.member.GuildMemberJoinEvent;
import net.dv8tion.jda.api.events.guild.member.GuildMemberRemoveEvent;
import net.dv8tion.jda.api.events.guild.member.GuildMemberRoleAddEvent;
import net.dv8tion.jda.api.events.guild.member.GuildMemberRoleRemoveEvent;
import net.dv8tion.jda.api.events.guild.member.update.GuildMemberUpdateNicknameEvent;
import net.dv8tion.jda.api.events.guild.member.update.GuildMemberUpdateTimeOutEvent;
import net.dv8tion.jda.api.events.message.GenericMessageEvent;
import net.dv8tion.jda.api.events.message.MessageBulkDeleteEvent;
import net.dv8tion.jda.api.events.message.MessageDeleteEvent;
import net.dv8tion.jda.api.events.message.MessageUpdateEvent;
import net.dv8tion.jda.api.events.role.RoleCreateEvent;
import net.dv8tion.jda.api.events.role.RoleDeleteEvent;
import net.dv8tion.jda.api.events.role.update.RoleUpdateNameEvent;
import net.dv8tion.jda.api.exceptions.InsufficientPermissionException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.awt.*;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

import static dev.coolbot.bot.db.dbutils.GuildsUtils.findGuildByID;

public class GuildLogListener extends CBGenericListener {

    public GuildLogListener() {
        super();
    }

    /**
     * Logs the stack trace of an exception in a guild's log channel, if logging is enabled and a log channel is set.
     *
     * @param e     the exception for which to log the stack trace
     * @param guild the guild for which to log the stack trace
     * @param cause the cause of the exception (optional)
     */
    public static void logStackTraceGuild(Exception e, Guild guild, String cause, String traceID) {
        GuildConfig guildConfig = findGuildByID(guild.getId());
        if (!guildConfig.isLog() || !Checks.isChannel(guild, guildConfig.getLogChannel())) {
            return;
        }

        EmbedBuilder embedBuilder = EmbedUtils.getBuilder();
        embedBuilder.setTitle("Execution Failure", Bot.config.issuesURL);
        SelfUser selfUser = Bot.jda.getSelfUser();
        embedBuilder.setAuthor(selfUser.getEffectiveName(), null, selfUser.getEffectiveAvatarUrl());
        embedBuilder.setColor(Color.RED);
        embedBuilder.setTimestamp(ZonedDateTime.now());

        StringBuilder descBuilder = new StringBuilder();

        descBuilder.append("## ").append(e.getClass().getSimpleName());
        descBuilder.append("\n### ").append(e.getMessage()).append("\n");
        for (StackTraceElement stackTraceElement : e.getStackTrace()) {
            if (stackTraceElement.getClassName().contains("dev.coolbot")) {
                descBuilder.append("\n\tat ").append(stackTraceElement);
            }
        }

        if (cause != null) {
            descBuilder.append("\nCaused by: `").append(cause).append("`");
        }

        embedBuilder.setDescription(descBuilder);
        embedBuilder.setFooter("Trace ID: " + traceID);

        sendGuildLogEmbed(guild, guildConfig, embedBuilder);
    }

    public static void fireDebugLogEvent(Guild guild) {
        GuildConfig guildConfig = findGuildByID(guild.getId());
        if (!guildConfig.isLog() || !Checks.isChannel(guild, guildConfig.getLogChannel())) {
            return;
        }

        EmbedBuilder embedBuilder = EmbedUtils.getBuilder();
        embedBuilder.setTitle("Execution Failure", Bot.config.issuesURL);
        SelfUser selfUser = Bot.jda.getSelfUser();
        embedBuilder.setAuthor(selfUser.getEffectiveName(), null, selfUser.getEffectiveAvatarUrl());
        embedBuilder.setColor(Color.RED);
        embedBuilder.setTimestamp(ZonedDateTime.now());

        embedBuilder.setDescription("This is a test log event fired from the Cool Bot GUI");

        sendGuildLogEmbed(guild, guildConfig, embedBuilder);
    }

    public static void logVCManEvent(Guild guild, String name, String type, String id) {
        GuildConfig guildConfig = findGuildByID(guild.getId());
        if (!shouldLogVcManagerEvent(guild, guildConfig)) {
            return;
        }


        EmbedBuilder embedBuilder = EmbedUtils.getBuilder();
        embedBuilder.setFooter("Guild Logging - CoolBot " + dev.coolbot.bot.utils.VersionUtils.getDisplayVersion());
        embedBuilder.setTitle(String.format("Voice Channel Manager - %s", type));
        SelfUser selfUser = Bot.jda.getSelfUser();
        embedBuilder.setAuthor(selfUser.getEffectiveName(), null, selfUser.getEffectiveAvatarUrl());
        embedBuilder.setColor(new Color(80, 150, 80, 255));
        embedBuilder.setTimestamp(ZonedDateTime.now());

        embedBuilder.setDescription(String.format(String.format("Channel ID: `%s`", id) + "\nChannel `%s` was %s due to Cool Bot voice manager", name, type.contains("deletion") ? "deleted" : "created"));

        sendGuildLogEmbed(guild, guildConfig, embedBuilder);
    }

    public static void logVCManCommandEvent(Guild guild, Member actor, String channelName, String channelId, String action, String details) {
        GuildConfig guildConfig = findGuildByID(guild.getId());
        if (!shouldLogVcManagerEvent(guild, guildConfig)) {
            return;
        }

        EmbedBuilder embedBuilder = EmbedUtils.getBuilder();
        embedBuilder.setFooter("Guild Logging - CoolBot " + dev.coolbot.bot.utils.VersionUtils.getDisplayVersion());
        embedBuilder.setTitle("Voice Channel Manager - " + action);
        embedBuilder.setColor(new Color(80, 150, 80, 255));
        embedBuilder.setTimestamp(ZonedDateTime.now());

        if (actor != null) {
            embedBuilder.setAuthor(actor.getEffectiveName(), null, actor.getEffectiveAvatarUrl());
        } else {
            SelfUser selfUser = Bot.jda.getSelfUser();
            embedBuilder.setAuthor(selfUser.getEffectiveName(), null, selfUser.getEffectiveAvatarUrl());
        }

        StringBuilder desc = new StringBuilder();
        desc.append("Channel: <#").append(channelId).append("> (`").append(channelName).append("`)\n");
        desc.append("Channel ID: `").append(channelId).append("`");
        if (actor != null) {
            desc.append("\nActor: ").append(actor.getAsMention()).append(" (`").append(actor.getId()).append("`)");
        }
        if (details != null && !details.isBlank()) {
            desc.append("\nDetails: ").append(details);
        }
        embedBuilder.setDescription(desc.toString());

        sendGuildLogEmbed(guild, guildConfig, embedBuilder);
    }

    private static boolean shouldLogVcManagerEvent(Guild guild, GuildConfig guildConfig) {
        if (!guildConfig.isLog() || guildConfig.isErrorOnlyLog() || !Checks.isChannel(guild, guildConfig.getLogChannel())) {
            return false;
        }
        String enabled = guildConfig.getFeature(GuildFeatureType.VCMAN).getOption("logging").getValue();
        return Boolean.parseBoolean(enabled);
    }

    public static void logPTTEvent(Guild guild, String channelName, String channelId, boolean pttEnabled, int memberCount, int threshold) {
        GuildConfig guildConfig = findGuildByID(guild.getId());
        if (!guildConfig.isLog() || !Checks.isChannel(guild, guildConfig.getLogChannel())) {
            return;
        }

        EmbedBuilder embedBuilder = EmbedUtils.getBuilder();
        embedBuilder.setFooter("Guild Logging - CoolBot " + dev.coolbot.bot.utils.VersionUtils.getDisplayVersion());
        embedBuilder.setTitle("AutoPTT - Push-to-Talk " + (pttEnabled ? "Enabled" : "Disabled"));
        SelfUser selfUser = Bot.jda.getSelfUser();
        embedBuilder.setAuthor(selfUser.getEffectiveName(), null, selfUser.getEffectiveAvatarUrl());
        embedBuilder.setColor(pttEnabled ? new Color(255, 100, 100, 255) : new Color(100, 255, 100, 255)); // Red for enabled, Green for disabled
        embedBuilder.setTimestamp(ZonedDateTime.now());

        String status = pttEnabled ? "**ENABLED**" : "**DISABLED**";
        String reason = pttEnabled ? 
            String.format("(%d members ≥ %d threshold)", memberCount, threshold) : 
            String.format("(%d members < %d threshold)", memberCount, threshold);

        StringBuilder description = new StringBuilder();
        description.append("Push-to-Talk ").append(status).append(" for ").append(guild.getVoiceChannelById(channelId).getAsMention()).append("\n");
        description.append("**Reason:** ").append(reason).append("\n");
        description.append("**Channel ID:** `").append(channelId).append("`\n");
        description.append("**Members in channel:** ").append(memberCount).append("\n");
        description.append("**Threshold:** ").append(threshold);

        embedBuilder.setDescription(description.toString());

        sendGuildLogEmbed(guild, guildConfig, embedBuilder);
    }

    public static void logStackTraceGuild(Exception e, Guild guild, String traceID) {
        logStackTraceGuild(e, guild, null, traceID);
    }

    private static void sendGuildLogEmbed(Guild guild, GuildConfig guildConfig, EmbedBuilder embedBuilder) {
        GuildDebouncedEmbeds.enqueue(guild, guildConfig.getLogChannel(), embedBuilder.build());
    }

    private static boolean canLogGuild(Guild guild) {
        GuildConfig guildConfig = findGuildByID(guild.getId());
        return guildConfig.isLog()
                && !guildConfig.isErrorOnlyLog()
                && Checks.isChannel(guild, guildConfig.getLogChannel());
    }

    private void sendGuildEventLog(Guild guild, Event event, EmbedBuilder embedBuilder) {
        GuildConfig guildConfig = findGuildByID(guild.getId());
        sendGuildLogEmbed(guild, guildConfig, embedBuilder);
    }

    private void retrieveRecentAuditEntry(
            Guild guild,
            ActionType type,
            String targetId,
            Consumer<AuditLogEntry> callback
    ) {
        try {
            guild.retrieveAuditLogs().type(type).limit(6).queue(
                    entries -> {
                        Instant cutoff = Instant.now().minus(Duration.ofSeconds(10));
                        for (AuditLogEntry entry : entries) {
                            if (!targetId.equals(entry.getTargetId())) {
                                continue;
                            }
                            if (entry.getTimeCreated().toInstant().isBefore(cutoff)) {
                                continue;
                            }
                            callback.accept(entry);
                            return;
                        }
                        callback.accept(null);
                    },
                    failure -> callback.accept(null)
            );
        } catch (InsufficientPermissionException e) {
            if (dev.coolbot.bot.utils.LogThrottle.shouldLog("auditlogs:" + guild.getId())) {
                Log.warn(String.format(
                        "Cannot retrieve audit logs for guild %s (%s): missing VIEW_AUDIT_LOGS",
                        guild.getName(),
                        guild.getId()
                ));
            }
            callback.accept(null);
        }
    }

    private void setEmbedActor(EmbedBuilder embedBuilder, @Nullable User actor, @NotNull User fallback) {
        User display = actor != null ? actor : fallback;
        embedBuilder.setAuthor(display.getName(), null, display.getEffectiveAvatarUrl());
    }

    private void addReasonField(EmbedBuilder embedBuilder, @Nullable String reason) {
        if (reason != null && !reason.isBlank()) {
            embedBuilder.addField("Reason", reason, false);
        }
    }

    /** Skip generic channel logs for bot-initiated changes (VCMan, roster VCs, etc. log separately). */
    private static boolean isSelfBotActor(@Nullable User actor) {
        if (actor == null) {
            return false;
        }
        SelfUser self = Bot.jda.getSelfUser();
        return self != null && actor.getId().equals(self.getId());
    }

    public static EmbedBuilder getLogEmbedBuilder(Event event) {
        EmbedBuilder embedBuilder = EmbedUtils.getBuilder();
        embedBuilder.setTitle(event.getClass().getSimpleName());
        embedBuilder.setColor(Color.cyan);
        embedBuilder.setTimestamp(ZonedDateTime.now());
        embedBuilder.setFooter("Guild Logging - CoolBot " + dev.coolbot.bot.utils.VersionUtils.getDisplayVersion());
        return embedBuilder;
    }

    @Override
    public void onGuildReady(@NotNull GuildReadyEvent event) {
        InviteJoinTracker.cacheInvites(event.getGuild());
    }

    @Override
    public void onGuildMemberJoin(@NotNull GuildMemberJoinEvent event) {
        if (!Bot.isReady) {
            return;
        }

        Member member = event.getMember();
        if (member.getUser().isBot()) {
            InviteJoinTracker.cacheInvites(event.getGuild());
            return;
        }

        Guild guild = event.getGuild();
        InviteJoinTracker.resolveJoinInvite(guild, resolved -> {
            if (!canLogGuild(guild)) {
                InviteJoinTracker.cacheInvites(guild);
                return;
            }

            EmbedBuilder embedBuilder = getLogEmbedBuilder(event);
            embedBuilder.setAuthor(member.getEffectiveName(), null, member.getEffectiveAvatarUrl());
            embedBuilder.setDescription(member.getAsMention() + " joined the server");
            embedBuilder.addField(
                    "Account created",
                    "<t:" + member.getUser().getTimeCreated().toEpochSecond() + ":R>",
                    false
            );

            if (resolved != null) {
                StringBuilder inviteValue = new StringBuilder();
                inviteValue.append("`").append(resolved.code()).append("`");
                if (resolved.channelMention() != null) {
                    inviteValue.append(" in ").append(resolved.channelMention());
                }
                embedBuilder.addField("Invite", inviteValue.toString(), false);
                if (resolved.inviterMention() != null) {
                    embedBuilder.addField("Invited by", resolved.inviterMention(), false);
                }
            } else {
                embedBuilder.addField(
                        "Invite",
                        "Unknown (vanity link, widget, or discovery)",
                        false
                );
            }

            sendGuildEventLog(guild, event, embedBuilder);
            InviteJoinTracker.cacheInvites(guild);
        });
    }

    @Override
    public void onGuildMemberRemove(@NotNull GuildMemberRemoveEvent event) {
        if (!Bot.isReady) {
            return;
        }

        Guild guild = event.getGuild();
        User user = event.getUser();
        if (user.isBot()) {
            return;
        }

        String userId = user.getId();
        guild.retrieveBan(user).queue(
                ban -> {
                    // GuildBanEvent handles the mod log entry.
                },
                notBanned -> retrieveRecentAuditEntry(guild, ActionType.KICK, userId, kickEntry -> {
                    if (!canLogGuild(guild)) {
                        return;
                    }

                    EmbedBuilder embedBuilder = getLogEmbedBuilder(event);
                    if (kickEntry != null) {
                        setEmbedActor(embedBuilder, kickEntry.getUser(), user);
                        embedBuilder.setDescription(
                                kickEntry.getUser().getAsMention() + " kicked " + user.getAsMention()
                        );
                        addReasonField(embedBuilder, kickEntry.getReason());
                    } else {
                        setEmbedActor(embedBuilder, null, user);
                        embedBuilder.setDescription(user.getAsMention() + " left the server");
                    }

                    sendGuildEventLog(guild, event, embedBuilder);
                })
        );
    }

    @Override
    public void onGuildBan(@NotNull GuildBanEvent event) {
        if (!Bot.isReady) {
            return;
        }

        Guild guild = event.getGuild();
        if (!canLogGuild(guild)) {
            return;
        }

        User user = event.getUser();
        retrieveRecentAuditEntry(guild, ActionType.BAN, user.getId(), banEntry -> {
            EmbedBuilder embedBuilder = getLogEmbedBuilder(event);
            if (banEntry != null) {
                setEmbedActor(embedBuilder, banEntry.getUser(), user);
                embedBuilder.setDescription(banEntry.getUser().getAsMention() + " banned " + user.getAsMention());
                addReasonField(embedBuilder, banEntry.getReason());
            } else {
                setEmbedActor(embedBuilder, null, user);
                embedBuilder.setDescription(user.getAsMention() + " was banned");
            }
            sendGuildEventLog(guild, event, embedBuilder);
        });
    }

    @Override
    public void onGuildUnban(@NotNull GuildUnbanEvent event) {
        if (!Bot.isReady) {
            return;
        }

        Guild guild = event.getGuild();
        if (!canLogGuild(guild)) {
            return;
        }

        User user = event.getUser();
        retrieveRecentAuditEntry(guild, ActionType.UNBAN, user.getId(), unbanEntry -> {
            EmbedBuilder embedBuilder = getLogEmbedBuilder(event);
            if (unbanEntry != null) {
                setEmbedActor(embedBuilder, unbanEntry.getUser(), user);
                embedBuilder.setDescription(unbanEntry.getUser().getAsMention() + " unbanned " + user.getAsMention());
                addReasonField(embedBuilder, unbanEntry.getReason());
            } else {
                setEmbedActor(embedBuilder, null, user);
                embedBuilder.setDescription(user.getAsMention() + " was unbanned");
            }
            sendGuildEventLog(guild, event, embedBuilder);
        });
    }

    @Override
    public void onGuildMemberUpdateTimeOut(@NotNull GuildMemberUpdateTimeOutEvent event) {
        if (!Bot.isReady) {
            return;
        }

        Guild guild = event.getGuild();
        if (!canLogGuild(guild)) {
            return;
        }

        Member member = event.getMember();
        EmbedBuilder embedBuilder = getLogEmbedBuilder(event);
        retrieveRecentAuditEntry(guild, ActionType.MEMBER_UPDATE, member.getId(), auditEntry -> {
            if (auditEntry != null) {
                setEmbedActor(embedBuilder, auditEntry.getUser(), member.getUser());
                embedBuilder.setDescription(
                        auditEntry.getUser().getAsMention() + " updated timeout for " + member.getAsMention()
                );
                addReasonField(embedBuilder, auditEntry.getReason());
            } else {
                setEmbedActor(embedBuilder, null, member.getUser());
                embedBuilder.setDescription("Timeout updated for " + member.getAsMention());
            }

            if (event.getOldTimeOutEnd() != null) {
                embedBuilder.addField(
                        "Old timeout ends",
                        "<t:" + event.getOldTimeOutEnd().toEpochSecond() + ":F>",
                        false
                );
            } else {
                embedBuilder.addField("Old timeout ends", "None", false);
            }

            if (event.getNewTimeOutEnd() != null) {
                embedBuilder.addField(
                        "New timeout ends",
                        "<t:" + event.getNewTimeOutEnd().toEpochSecond() + ":F>",
                        false
                );
            } else {
                embedBuilder.addField("New timeout ends", "None", false);
            }

            sendGuildEventLog(guild, event, embedBuilder);
        });
    }

    @Override
    public void onChannelCreate(@NotNull ChannelCreateEvent event) {
        if (!Bot.isReady || !(event.getChannel() instanceof GuildChannel guildChannel)) {
            return;
        }

        Guild guild = event.getGuild();
        if (!canLogGuild(guild)) {
            return;
        }

        retrieveRecentAuditEntry(guild, ActionType.CHANNEL_CREATE, guildChannel.getId(), auditEntry -> {
            if (isSelfBotActor(auditEntry != null ? auditEntry.getUser() : null)) {
                return;
            }
            EmbedBuilder embedBuilder = getLogEmbedBuilder(event);
            SelfUser selfUser = Bot.jda.getSelfUser();
            if (auditEntry != null) {
                setEmbedActor(embedBuilder, auditEntry.getUser(), selfUser);
                embedBuilder.setDescription(
                        auditEntry.getUser().getAsMention() + " created channel " + guildChannel.getAsMention()
                );
            } else {
                setEmbedActor(embedBuilder, null, selfUser);
                embedBuilder.setDescription("Channel " + guildChannel.getAsMention() + " was created");
            }
            sendGuildEventLog(guild, event, embedBuilder);
        });
    }

    @Override
    public void onChannelDelete(@NotNull ChannelDeleteEvent event) {
        if (!Bot.isReady || !(event.getChannel() instanceof GuildChannel guildChannel)) {
            return;
        }

        Guild guild = event.getGuild();
        if (!canLogGuild(guild)) {
            return;
        }

        String channelLabel = "#" + guildChannel.getName();
        retrieveRecentAuditEntry(guild, ActionType.CHANNEL_DELETE, guildChannel.getId(), auditEntry -> {
            if (isSelfBotActor(auditEntry != null ? auditEntry.getUser() : null)) {
                return;
            }
            EmbedBuilder embedBuilder = getLogEmbedBuilder(event);
            SelfUser selfUser = Bot.jda.getSelfUser();
            if (auditEntry != null) {
                setEmbedActor(embedBuilder, auditEntry.getUser(), selfUser);
                embedBuilder.setDescription(
                        auditEntry.getUser().getAsMention() + " deleted channel " + channelLabel
                );
            } else {
                setEmbedActor(embedBuilder, null, selfUser);
                embedBuilder.setDescription("Channel " + channelLabel + " was deleted");
            }
            sendGuildEventLog(guild, event, embedBuilder);
        });
    }

    @Override
    public void onChannelUpdateName(@NotNull ChannelUpdateNameEvent event) {
        if (!Bot.isReady || !(event.getChannel() instanceof GuildChannel guildChannel)) {
            return;
        }

        Guild guild = event.getGuild();
        if (!canLogGuild(guild)) {
            return;
        }

        String oldName = event.getOldValue();
        String newName = event.getNewValue();
        if (Objects.equals(oldName, newName)) {
            return;
        }

        retrieveRecentAuditEntry(guild, ActionType.CHANNEL_UPDATE, guildChannel.getId(), auditEntry -> {
            if (isSelfBotActor(auditEntry != null ? auditEntry.getUser() : null)) {
                return;
            }
            EmbedBuilder embedBuilder = getLogEmbedBuilder(event);
            SelfUser selfUser = Bot.jda.getSelfUser();
            if (auditEntry != null) {
                setEmbedActor(embedBuilder, auditEntry.getUser(), selfUser);
                embedBuilder.setDescription(
                        auditEntry.getUser().getAsMention() + " renamed channel " + guildChannel.getAsMention()
                );
            } else {
                setEmbedActor(embedBuilder, null, selfUser);
                embedBuilder.setDescription("Channel " + guildChannel.getAsMention() + " was renamed");
            }
            embedBuilder.addField("Old name", oldName, false);
            embedBuilder.addField("New name", newName, false);
            sendGuildEventLog(guild, event, embedBuilder);
        });
    }

    @Override
    public void onRoleCreate(@NotNull RoleCreateEvent event) {
        if (!Bot.isReady) {
            return;
        }

        Guild guild = event.getGuild();
        if (!canLogGuild(guild)) {
            return;
        }

        Role role = event.getRole();
        retrieveRecentAuditEntry(guild, ActionType.ROLE_CREATE, role.getId(), auditEntry -> {
            EmbedBuilder embedBuilder = getLogEmbedBuilder(event);
            SelfUser selfUser = Bot.jda.getSelfUser();
            if (auditEntry != null) {
                setEmbedActor(embedBuilder, auditEntry.getUser(), selfUser);
                embedBuilder.setDescription(auditEntry.getUser().getAsMention() + " created role " + role.getAsMention());
            } else {
                setEmbedActor(embedBuilder, null, selfUser);
                embedBuilder.setDescription("Role " + role.getAsMention() + " was created");
            }
            sendGuildEventLog(guild, event, embedBuilder);
        });
    }

    @Override
    public void onRoleDelete(@NotNull RoleDeleteEvent event) {
        if (!Bot.isReady) {
            return;
        }

        Guild guild = event.getGuild();
        if (!canLogGuild(guild)) {
            return;
        }

        Role role = event.getRole();
        String roleLabel = "@" + role.getName();
        retrieveRecentAuditEntry(guild, ActionType.ROLE_DELETE, role.getId(), auditEntry -> {
            EmbedBuilder embedBuilder = getLogEmbedBuilder(event);
            SelfUser selfUser = Bot.jda.getSelfUser();
            if (auditEntry != null) {
                setEmbedActor(embedBuilder, auditEntry.getUser(), selfUser);
                embedBuilder.setDescription(auditEntry.getUser().getAsMention() + " deleted role " + roleLabel);
            } else {
                setEmbedActor(embedBuilder, null, selfUser);
                embedBuilder.setDescription("Role " + roleLabel + " was deleted");
            }
            sendGuildEventLog(guild, event, embedBuilder);
        });
    }

    @Override
    public void onRoleUpdateName(@NotNull RoleUpdateNameEvent event) {
        if (!Bot.isReady) {
            return;
        }

        Guild guild = event.getGuild();
        if (!canLogGuild(guild)) {
            return;
        }

        String oldName = event.getOldValue();
        String newName = event.getNewValue();
        if (Objects.equals(oldName, newName)) {
            return;
        }

        Role role = event.getRole();
        retrieveRecentAuditEntry(guild, ActionType.ROLE_UPDATE, role.getId(), auditEntry -> {
            EmbedBuilder embedBuilder = getLogEmbedBuilder(event);
            SelfUser selfUser = Bot.jda.getSelfUser();
            if (auditEntry != null) {
                setEmbedActor(embedBuilder, auditEntry.getUser(), selfUser);
                embedBuilder.setDescription(auditEntry.getUser().getAsMention() + " renamed role " + role.getAsMention());
            } else {
                setEmbedActor(embedBuilder, null, selfUser);
                embedBuilder.setDescription("Role " + role.getAsMention() + " was renamed");
            }
            embedBuilder.addField("Old name", oldName, false);
            embedBuilder.addField("New name", newName, false);
            sendGuildEventLog(guild, event, embedBuilder);
        });
    }

    @Override
    public void onMessageBulkDelete(@NotNull MessageBulkDeleteEvent event) {
        if (!Bot.isReady) {
            return;
        }

        Guild guild = event.getGuild();
        if (!canLogGuild(guild)) {
            return;
        }

        EmbedBuilder embedBuilder = getLogEmbedBuilder(event);
        SelfUser selfUser = Bot.jda.getSelfUser();
        setEmbedActor(embedBuilder, null, selfUser);

        String channelMention = event.getChannel().getAsMention();
        int count = event.getMessageIds().size();
        embedBuilder.setDescription(count + " messages were deleted in " + channelMention);
        embedBuilder.addField("Channel", channelMention, false);
        embedBuilder.addField("Count", String.valueOf(count), false);

        sendGuildEventLog(guild, event, embedBuilder);
    }

    @Override
    public void onMessageUpdate(@NotNull MessageUpdateEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        
        if (event.getMessage().getAuthor().isBot()) {
            return;
        }

        Message message = event.getMessage();
        String newContent = message.getContentRaw();
        Optional<GuildMessage> existing = GuildMessageUtils.findGuildMessageByIDOptional(message.getId());

        if (existing.isEmpty()) {
            GuildMessageUtils.upsertFromDiscordMessage(message, event.getMember());
            return;
        }

        String oldContent = existing.get().getContentRaw();
        if (Objects.equals(oldContent, newContent)) {
            // Discord fires MESSAGE_UPDATE when link embeds render; text is unchanged.
            GuildMessageUtils.upsertFromDiscordMessage(message, event.getMember());
            return;
        }

        GuildMessageUtils.updateGuildMessageContent(message.getId(), newContent);
        GuildMessageUtils.upsertFromDiscordMessage(message, event.getMember());

        Guild guild = event.getGuild();
        GuildConfig guildConfig = findGuildByID(guild.getId());
        if (!guildConfig.isLog() || guildConfig.isErrorOnlyLog() || !Checks.isChannel(guild, guildConfig.getLogChannel())) {
            return;
        }

        EmbedBuilder embedBuilder = getLogEmbedBuilder(event);
        embedBuilder.setDescription(getDescription(event));

        String authorName = event.getMember().getEffectiveName();
        String authorProfile = event.getMember().getEffectiveAvatarUrl();
        AuditLogEntry logEntry = getLatestAuditLogEntry(guild);
        if (logEntry != null && logEntry.getType() == ActionType.MESSAGE_UPDATE) {
            authorName = logEntry.getUser().getAsMention();
            authorProfile = logEntry.getUser().getEffectiveAvatarUrl();
        }

        embedBuilder.setAuthor(authorName, null, authorProfile);

        embedBuilder.addField("Old content", oldContent, false);
        embedBuilder.addField("New content", newContent, false);

        sendGuildLogEmbed(guild, guildConfig, embedBuilder);


    }

    @Override
    public void onMessageDelete(@NotNull MessageDeleteEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        
        Guild guild = event.getGuild();
        GuildConfig guildConfig = findGuildByID(guild.getId());
        if (!guildConfig.isLog() || guildConfig.isErrorOnlyLog() || !Checks.isChannel(guild, guildConfig.getLogChannel())) {
            return;
        }
        EmbedBuilder embedBuilder = getLogEmbedBuilder(event);
        GuildMessage guildMessage;
        try {
            guildMessage = GuildMessageUtils.findGuildMessageByID(event.getMessageId());
        } catch (NullPointerException ignored) {
            return;
        }

        embedBuilder.setDescription(getDescription(event));
        String authorName = guild.getMemberById(guildMessage.getAuthorID()).getEffectiveName();
        String authorMention = guild.getMemberById(guildMessage.getAuthorID()).getAsMention();
        String authorProfile = guild.getMemberById(guildMessage.getAuthorID()).getEffectiveAvatarUrl();
        AuditLogEntry logEntry = getLatestAuditLogEntry(guild);
        if (logEntry != null && logEntry.getType() == ActionType.MESSAGE_DELETE) {
            authorName = logEntry.getUser().getName();
            authorMention = logEntry.getUser().getAsMention();
            authorProfile = logEntry.getUser().getEffectiveAvatarUrl();
        }
        embedBuilder.setAuthor(authorName, null, authorProfile);


        embedBuilder.addField("Message", guildMessage.getLatestUpdate(), false);

        sendGuildLogEmbed(guild, guildConfig, embedBuilder);
    }

    @Override
    public void onGuildMemberRoleAdd(@NotNull GuildMemberRoleAddEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        
        Guild guild = event.getGuild();
        GuildConfig guildConfig = findGuildByID(guild.getId());
        if (!guildConfig.isLog() || guildConfig.isErrorOnlyLog() || !Checks.isChannel(guild, guildConfig.getLogChannel())) {
            return;
        }
        EmbedBuilder embedBuilder = getLogEmbedBuilder(event);

        String authorName = event.getMember().getEffectiveName();
        String authorMention = event.getMember().getAsMention();
        String authorProfile = event.getMember().getEffectiveAvatarUrl();
        AuditLogEntry logEntry = getLatestAuditLogEntry(guild);
        if (logEntry != null && logEntry.getType() == ActionType.MEMBER_ROLE_UPDATE) {
            authorName = logEntry.getUser().getName();
            authorMention = logEntry.getUser().getAsMention();
            authorProfile = logEntry.getUser().getEffectiveAvatarUrl();
        }
        embedBuilder.setAuthor(authorName, null, authorProfile);

        embedBuilder.setDescription(authorMention + " added role " + event.getRoles().get(0).getAsMention() + " to " + event.getMember().getAsMention());

        sendGuildLogEmbed(guild, guildConfig, embedBuilder);
    }

    // TODO ? move to own class? depends on how complicated GuildManager gets
    @Override
    public void onGenericGuild(@NotNull GenericGuildEvent event) {
        Guild guild = event.getGuild();
        // Database access must not run on the JDA gateway read thread
        dev.coolbot.bot.utils.DbExecutor.execute(() -> {
            String ownerId = guild.getOwnerId();
            GuildConfig config = GuildsUtils.findGuildByID(guild.getId());
            // Skip the write when nothing changed; this handler fires for every guild event
            if (config != null && (ownerId == null ? config.getOwnerID() != null : !ownerId.equals(config.getOwnerID()))) {
                config.setOwnerID(ownerId).updateSelf(false);
            }
            GuildManager guildManager = Bot.guildManagers.get(guild.getId());
            if (guildManager != null) {
                guildManager.updateMemory(guild);
                Bot.guildManagers.put(guild.getId(), guildManager);
            }
        });
    }

    @Override
    public void onGuildMemberRoleRemove(@NotNull GuildMemberRoleRemoveEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        
        Guild guild = event.getGuild();
        GuildConfig guildConfig = findGuildByID(guild.getId());
        if (!guildConfig.isLog() || guildConfig.isErrorOnlyLog() || !Checks.isChannel(guild, guildConfig.getLogChannel())) {
            return;
        }
        EmbedBuilder embedBuilder = getLogEmbedBuilder(event);
        String authorName = event.getMember().getEffectiveName();
        String authorMention = event.getMember().getAsMention();
        String authorProfile = event.getMember().getEffectiveAvatarUrl();
        AuditLogEntry logEntry = getLatestAuditLogEntry(guild);
        if (logEntry != null && logEntry.getType() == ActionType.MEMBER_ROLE_UPDATE) {
            authorName = logEntry.getUser().getName();
            authorMention = logEntry.getUser().getAsMention();
            authorProfile = logEntry.getUser().getEffectiveAvatarUrl();
        }
        embedBuilder.setAuthor(authorName, null, authorProfile);
        embedBuilder.setDescription(authorMention + " removed role " + event.getRoles().get(0).getAsMention() + " from " + event.getMember().getAsMention());

        sendGuildLogEmbed(guild, guildConfig, embedBuilder);
    }

    @Override
    public void onGuildMemberUpdateNickname(@NotNull GuildMemberUpdateNicknameEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }

        Guild guild = event.getGuild();
        GuildConfig guildConfig = findGuildByID(guild.getId());
        if (!guildConfig.isLog() || guildConfig.isErrorOnlyLog() || !Checks.isChannel(guild, guildConfig.getLogChannel())) {
            return;
        }

        EmbedBuilder embedBuilder = getLogEmbedBuilder(event);


        String authorName = event.getMember().getEffectiveName();
        String authorMention = event.getMember().getAsMention();
        String authorProfile = event.getMember().getEffectiveAvatarUrl();
        AuditLogEntry logEntry = getLatestAuditLogEntry(guild);
        if (logEntry != null && logEntry.getType() == ActionType.MEMBER_UPDATE) {
            authorName = logEntry.getUser().getName();
            authorMention = logEntry.getUser().getAsMention();
            authorProfile = logEntry.getUser().getEffectiveAvatarUrl();
        }
        embedBuilder.setAuthor(authorName, null, authorProfile);
        embedBuilder.setDescription(authorMention + " changed the nickname of " + event.getMember().getAsMention());

        String newName = event.getMember().getUser().getName();
        if (event.getNewNickname() != null) {
            newName = event.getNewNickname();
        }
        embedBuilder.addField("New nickname", newName, false);

        String oldName = event.getMember().getUser().getName();
        if (event.getOldNickname() != null) {
            oldName = event.getOldNickname();
        }
        embedBuilder.addField("Old nickname", oldName, false);


        sendGuildLogEmbed(guild, guildConfig, embedBuilder);
    }

    private String getDescription(GenericMessageEvent event) {

        GuildMessage guildMessage;
        try {
            guildMessage = GuildMessageUtils.findGuildMessageByID(event.getMessageId());
        } catch (NullPointerException ignored) {
            return "Error generating description:`Message not found!`";
        }

        StringBuilder sb = new StringBuilder();
        sb.append(">>> Channel: ").append(event.getChannel().getAsMention());
        Guild guild = event.getGuild();
        Member member = guild.getMemberById(guildMessage.getAuthorID());
        sb.append("\nAuthor: ").append(member.getAsMention());
        sb.append("\nMessageID: [").append(event.getMessageId()).append("](").append(event.getJumpUrl()).append(")");
        sb.append("\nSent at: <t:").append(guildMessage.timeCreated / 1000).append(":R>");

        return sb.toString();
    }

    public AuditLogEntry getLatestAuditLogEntry(Guild guild) {
        List<AuditLogEntry> auditLog;
        try {
            auditLog = guild.retrieveAuditLogs().complete();
        } catch (InsufficientPermissionException e) {
            if (dev.coolbot.bot.utils.LogThrottle.shouldLog("auditlogs:" + guild.getId())) {
                Log.warn(String.format("Cannot retrieve audit logs for guild %s (%s): missing VIEW_AUDIT_LOGS", guild.getName(), guild.getId()));
            }
            return null;
        }

        if (auditLog.isEmpty()) {
            Log.warn(String.format("No audit log entries found for guild %s (%s)", guild.getName(), guild.getId()));
            return null;
        }

        return auditLog.get(0);
    }

    public ActionType getLatestAuditLogType(Guild guild) {
        List<AuditLogEntry> auditLog = guild.retrieveAuditLogs().complete();
        AuditLogEntry logEntry = auditLog.get(0);
        return logEntry.getType();
    }

    public String getAuthorName(Guild guild) {
        List<AuditLogEntry> auditLog = guild.retrieveAuditLogs().complete();
        AuditLogEntry logEntry = auditLog.get(0);

        Member member = guild.getMemberById(logEntry.getUserId());
        return member.getEffectiveName();
    }

    public String getAuthorProfile(Guild guild) {
        List<AuditLogEntry> auditLog = guild.retrieveAuditLogs().complete();
        AuditLogEntry logEntry = auditLog.get(0);

        Member member = guild.getMemberById(logEntry.getUserId());
        return member.getEffectiveAvatarUrl();
    }

    public String getMemberNameFromID(Guild guild, String id) {
        return guild.getMemberById(id).getAsMention();
    }

    public String getAuthorMention(Guild guild) {
        List<AuditLogEntry> auditLog = guild.retrieveAuditLogs().complete();
        AuditLogEntry logEntry = auditLog.get(0);

        Member member = guild.getMemberById(logEntry.getUserId());
        return member.getAsMention();
    }


}
