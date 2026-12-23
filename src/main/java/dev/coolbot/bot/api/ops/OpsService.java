package dev.coolbot.bot.api.ops;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.RosterUtils;
import dev.coolbot.bot.db.dbutils.VoiceChannelUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.VCManChannel;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.MessageUtil;
import dev.coolbot.bot.utils.RosterActions;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.PermissionOverride;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.entities.channel.middleman.MessageChannel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Shared ops console logic for HTTP (OpsControllerV2) and WebSocket (OpsRealtimeCommands).
 */
public final class OpsService {

    private OpsService() {
    }

    public static Map<String, Object> buildContextPayload(Guild g) {
        List<Map<String, Object>> rosters = new ArrayList<>();
        for (Roster roster : RosterUtils.findRostersByGuild(g.getId(), 1, 200, false, null, null)) {
            Map<String, Object> row = new HashMap<>();
            row.put("id", roster.getSnowflakeID());
            row.put("name", roster.getName());
            row.put("started", roster.isStarted());
            row.put("ended", roster.isEnded());
            row.put("draft", roster.isDraft());
            row.put("template", roster.isTemplate());
            long startSeconds = roster.getStartTimeSeconds();
            row.put("startTime", startSeconds > 0 ? startSeconds : null);
            String description = roster.getDescription();
            if (description != null) {
                description = description.replaceAll("\\s+", " ").trim();
                if (description.length() > 180) {
                    description = description.substring(0, 177) + "...";
                }
            }
            row.put("description", description == null || description.isEmpty() ? null : description);
            row.put("mediaUrls", roster.getMediaUrls());
            List<String> rosterVoiceIds = new ArrayList<>();
            Map<String, String> rv = roster.getVoiceChannels();
            if (rv != null) {
                for (String cid : rv.values()) {
                    if (cid != null && !cid.isBlank()) {
                        rosterVoiceIds.add(cid);
                    }
                }
            }
            row.put("voiceChannelIds", rosterVoiceIds);
            rosters.add(row);
        }

        List<Map<String, Object>> categories = new ArrayList<>();
        for (Category category : g.getCategories()) {
            categories.add(Map.of(
                    "id", category.getId(),
                    "name", category.getName()
            ));
        }

        List<Map<String, Object>> voiceChannels = new ArrayList<>();
        for (VoiceChannel channel : g.getVoiceChannels()) {
            Map<String, Object> vc = new HashMap<>();
            vc.put("id", channel.getId());
            vc.put("name", channel.getName());
            boolean managed = VoiceChannelUtils.isVoiceChannelInDB(channel.getId());
            vc.put("managed", managed);
            vc.put("locked", isVoiceChannelLockedViaRoleOverrides(channel, g));
            vc.put("pttEnforced", channelDeniesVad(channel));
            vc.put("userLimit", channel.getUserLimit());
            voiceChannels.add(vc);
        }

        List<Map<String, Object>> participants = new ArrayList<>();
        for (VoiceChannel channel : g.getVoiceChannels()) {
            for (Member m : channel.getMembers()) {
                if (m.getUser().isBot()) {
                    continue;
                }
                Map<String, Object> p = new HashMap<>();
                p.put("userId", m.getId());
                p.put("displayName", m.getEffectiveName());
                p.put("channelId", channel.getId());
                p.put("avatarUrl", m.getEffectiveAvatarUrl());
                var voiceState = m.getVoiceState();
                p.put("serverMuted", voiceState != null && voiceState.isMuted());
                p.put("serverDeafened", voiceState != null && voiceState.isDeafened());
                participants.add(p);
            }
        }

        List<Map<String, Object>> announcementChannels = new ArrayList<>();
        g.getTextChannels().forEach(channel -> announcementChannels.add(Map.of(
                "id", channel.getId(),
                "name", channel.getName(),
                "type", "text"
        )));
        g.getNewsChannels().forEach(channel -> announcementChannels.add(Map.of(
                "id", channel.getId(),
                "name", channel.getName(),
                "type", "announcement"
        )));

        List<Map<String, Object>> mentionRoles = g.getRoles().stream()
                .sorted(Comparator.comparingInt(Role::getPosition).reversed())
                .limit(120)
                .map(role -> {
                    Map<String, Object> r = new HashMap<>();
                    r.put("id", role.getId());
                    r.put("name", role.getName());
                    return r;
                })
                .collect(Collectors.toList());

        Map<String, Object> payload = new HashMap<>();
        payload.put("guildId", g.getId());
        payload.put("rosters", rosters);
        payload.put("categories", categories);
        payload.put("voiceChannels", voiceChannels);
        payload.put("voiceParticipants", participants);
        payload.put("announcementChannels", announcementChannels);
        payload.put("mentionRoles", mentionRoles);
        return payload;
    }

    private static boolean channelDeniesVad(VoiceChannel channel) {
        for (PermissionOverride override : channel.getPermissionOverrides()) {
            if (override.getDenied().contains(Permission.VOICE_USE_VAD)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Locked when every role-specific override (excluding @everyone and member-only overrides) denies
     * {@link Permission#VOICE_CONNECT}, and at least one such override exists.
     */
    public static boolean isVoiceChannelLockedViaRoleOverrides(VoiceChannel channel, Guild guild) {
        Role everyone = guild.getPublicRole();
        boolean anyRoleOverride = false;
        for (PermissionOverride ov : channel.getPermissionOverrides()) {
            Role r = ov.getRole();
            if (r == null || r.equals(everyone)) {
                continue;
            }
            anyRoleOverride = true;
            if (!ov.getDenied().contains(Permission.VOICE_CONNECT)) {
                return false;
            }
        }
        return anyRoleOverride;
    }

    /**
     * Deny {@link Permission#VOICE_CONNECT} on each role override (skips @everyone and member overrides).
     *
     * @return count of overrides queued for update
     */
    public static int lockVoiceChannelForRoleOverrides(VoiceChannel channel, Guild guild) {
        Role everyone = guild.getPublicRole();
        int n = 0;
        for (PermissionOverride ov : channel.getPermissionOverrides()) {
            Role r = ov.getRole();
            if (r == null || r.equals(everyone)) {
                continue;
            }
            ov.getManager()
                    .deny(Permission.VOICE_CONNECT)
                    .grant(Permission.USE_APPLICATION_COMMANDS)
                    .queue();
            n++;
        }
        return n;
    }

    /**
     * Clear then allow {@link Permission#VOICE_CONNECT} on each role override (skips @everyone and member overrides).
     *
     * @return count of overrides queued for update
     */
    public static int unlockVoiceChannelForRoleOverrides(VoiceChannel channel, Guild guild) {
        Role everyone = guild.getPublicRole();
        int n = 0;
        for (PermissionOverride ov : channel.getPermissionOverrides()) {
            Role r = ov.getRole();
            if (r == null || r.equals(everyone)) {
                continue;
            }
            ov.getManager()
                    .clear(Permission.VOICE_CONNECT)
                    .grant(Permission.VOICE_CONNECT)
                    .grant(Permission.USE_APPLICATION_COMMANDS)
                    .queue();
            n++;
        }
        return n;
    }

    public static Optional<String> startRoster(Guild guild, String rosterId, String categoryId, String pttMode) {
        Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
        if (rosterOpt.isEmpty()) {
            return Optional.of("NOT_FOUND:Roster not found");
        }
        Roster roster = rosterOpt.get();
        if (!guild.getId().equals(roster.getGuildID())) {
            return Optional.of("VALIDATION_ERROR:Roster does not belong to guild");
        }
        if (roster.isStarted() && !roster.isEnded()) {
            return Optional.of("VALIDATION_ERROR:Roster is already started");
        }
        Category category = guild.getCategoryById(categoryId);
        if (category == null) {
            return Optional.of("NOT_FOUND:Category not found");
        }
        try {
            String result = RosterActions.StartRoster(category, RosterActions.StartPttMode.fromValue(pttMode), guild, roster);
            return Optional.of("OK:" + result);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return Optional.of("INTERNAL_ERROR:" + e.getMessage());
        }
    }

    public static Optional<String> endRoster(Guild guild, String rosterId, String moveToVoiceChannelId) {
        Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
        if (rosterOpt.isEmpty()) {
            return Optional.of("NOT_FOUND:Roster not found");
        }
        Roster roster = rosterOpt.get();
        if (!guild.getId().equals(roster.getGuildID())) {
            return Optional.of("VALIDATION_ERROR:Roster does not belong to guild");
        }
        VoiceChannel moveToVoiceChannel = guild.getVoiceChannelById(moveToVoiceChannelId);
        if (moveToVoiceChannel == null) {
            return Optional.of("NOT_FOUND:Move-to voice channel not found");
        }
        try {
            String result = RosterActions.EndRoster(moveToVoiceChannel, guild, roster);
            return Optional.of("OK:" + result);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return Optional.of("INTERNAL_ERROR:" + e.getMessage());
        }
    }

    /**
     * Ops may target VC Manager channels (in DB) or voice channels created for an active roster run
     * (not necessarily in the voicechannels collection).
     */
    private static boolean isOpsVoiceTargetAllowed(Guild guild, String rosterId, String channelId) {
        if (channelId == null || channelId.isBlank()) {
            return false;
        }
        if (VoiceChannelUtils.isVoiceChannelInDB(channelId)) {
            return true;
        }
        if (rosterId == null || rosterId.isBlank()) {
            return false;
        }
        Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
        if (rosterOpt.isEmpty()) {
            return false;
        }
        Roster roster = rosterOpt.get();
        if (!guild.getId().equals(roster.getGuildID())) {
            return false;
        }
        if (!roster.isStarted() || roster.isEnded()) {
            return false;
        }
        Map<String, String> vcMap = roster.getVoiceChannels();
        if (vcMap == null) {
            return false;
        }
        return vcMap.values().stream().filter(Objects::nonNull).anyMatch(channelId::equals);
    }

    /**
     * Voice actions for ops (lock, permit, mute, etc.). Pass {@code rosterId} for roster-scoped moderation
     * ({@code mute}, {@code unmute}, {@code deafen}, {@code undeafen}, {@code kick_voice}).
     */
    public static Optional<String> voiceAction(Guild guild, String rosterId, String action, String channelId,
                                                String userId, Integer limit) {
        if (action != null && (action.equals("mute") || action.equals("unmute") || action.equals("deafen")
                || action.equals("undeafen") || action.equals("kick_voice"))) {
            return voiceModerateMember(guild, rosterId, channelId, userId, action);
        }

        VoiceChannel channel = guild.getVoiceChannelById(channelId);
        if (channel == null) {
            return Optional.of("NOT_FOUND:Voice channel not found");
        }
        if (!isOpsVoiceTargetAllowed(guild, rosterId, channelId)) {
            return Optional.of("VALIDATION_ERROR:Channel is not a VC Manager channel or a live roster voice channel");
        }
        if ("lock".equals(action)) {
            int updated = lockVoiceChannelForRoleOverrides(channel, guild);
            if (updated == 0) {
                return Optional.of(
                        "VALIDATION_ERROR:No role permission overrides (other than @everyone) to lock, add role-specific channel permissions first");
            }
            return Optional.of("OK:Locked voice channel.");
        }
        if ("unlock".equals(action)) {
            int updated = unlockVoiceChannelForRoleOverrides(channel, guild);
            if (updated == 0) {
                return Optional.of(
                        "VALIDATION_ERROR:No role permission overrides (other than @everyone) to unlock, add role-specific channel permissions first");
            }
            return Optional.of("OK:Unlocked voice channel.");
        }
        if ("limit".equals(action)) {
            if (limit == null || limit < 0 || limit > 99) {
                return Optional.of("VALIDATION_ERROR:Limit must be between 0 and 99");
            }
            channel.getManager().setUserLimit(limit).queue();
            return Optional.of("OK:Updated voice channel user limit.");
        }
        if (userId == null || userId.isBlank()) {
            return Optional.of("VALIDATION_ERROR:User ID is required");
        }
        Member target = guild.getMemberById(userId);
        if (target == null) {
            return Optional.of("NOT_FOUND:Member not found");
        }
        if ("permit".equals(action)) {
            channel.upsertPermissionOverride(target).setAllowed(Permission.VOICE_CONNECT).queue();
            return Optional.of("OK:Permitted member.");
        }
        if ("reject".equals(action)) {
            VCManChannel managedChannel = VoiceChannelUtils.findVoiceChannelByID(channelId);
            if (managedChannel != null && userId.equals(managedChannel.getOwnerId())) {
                return Optional.of("VALIDATION_ERROR:Cannot reject the current channel owner");
            }
            channel.upsertPermissionOverride(target).setDenied(Permission.VOICE_CONNECT).queue();
            return Optional.of("OK:Rejected member.");
        }
        return Optional.of("VALIDATION_ERROR:Invalid voice action");
    }

    /**
     * Server mute / deafen / disconnect for a member in a roster voice channel (channel must belong to the roster).
     */
    public static Optional<String> voiceModerateMember(Guild guild, String rosterId, String channelId,
                                                     String userId, String action) {
        if (rosterId == null || rosterId.isBlank()) {
            return Optional.of("VALIDATION_ERROR:Roster ID is required");
        }
        if (userId == null || userId.isBlank()) {
            return Optional.of("VALIDATION_ERROR:User ID is required");
        }
        Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
        if (rosterOpt.isEmpty()) {
            return Optional.of("NOT_FOUND:Roster not found");
        }
        Roster roster = rosterOpt.get();
        if (!guild.getId().equals(roster.getGuildID())) {
            return Optional.of("VALIDATION_ERROR:Roster does not belong to guild");
        }
        Map<String, String> vcMap = roster.getVoiceChannels();
        boolean channelOk = false;
        if (vcMap != null) {
            for (String cid : vcMap.values()) {
                if (cid != null && cid.equals(channelId)) {
                    channelOk = true;
                    break;
                }
            }
        }
        if (!channelOk) {
            return Optional.of("VALIDATION_ERROR:Channel is not part of this roster run");
        }
        if (guild.getVoiceChannelById(channelId) == null) {
            return Optional.of("NOT_FOUND:Voice channel not found");
        }
        Member target = guild.getMemberById(userId);
        if (target == null) {
            return Optional.of("NOT_FOUND:Member not found");
        }
        var vs = target.getVoiceState();
        if (vs == null || !vs.inAudioChannel() || vs.getChannel() == null
                || !channelId.equals(vs.getChannel().getId())) {
            return Optional.of("VALIDATION_ERROR:Member is not connected to this voice channel");
        }
        return switch (action) {
            case "mute" -> {
                target.mute(true).queue();
                yield Optional.of("OK:Member server-muted.");
            }
            case "unmute" -> {
                target.mute(false).queue();
                yield Optional.of("OK:Member unmuted.");
            }
            case "deafen" -> {
                target.deafen(true).queue();
                yield Optional.of("OK:Member server-deafened.");
            }
            case "undeafen" -> {
                target.deafen(false).queue();
                yield Optional.of("OK:Member undeafened.");
            }
            case "kick_voice" -> {
                guild.kickVoiceMember(target).queue();
                yield Optional.of("OK:Disconnected from voice.");
            }
            default -> Optional.of("VALIDATION_ERROR:Invalid moderation action");
        };
    }

    /**
     * Toggle push-to-talk style enforcement via VOICE_USE_VAD on @everyone for the channel.
     */
    public static Optional<String> voicePtt(Guild guild, String rosterId, String channelId, boolean pttRequired) {
        VoiceChannel channel = guild.getVoiceChannelById(channelId);
        if (channel == null) {
            return Optional.of("NOT_FOUND:Voice channel not found");
        }
        if (!isOpsVoiceTargetAllowed(guild, rosterId, channelId)) {
            return Optional.of("VALIDATION_ERROR:Channel is not a VC Manager channel or a live roster voice channel");
        }
        Role everyone = guild.getPublicRole();
        if (pttRequired) {
            channel.upsertPermissionOverride(everyone).setDenied(Permission.VOICE_USE_VAD).queue();
        } else {
            var po = channel.getPermissionOverride(everyone);
            if (po != null) {
                po.getManager().clear(Permission.VOICE_USE_VAD).queue();
            }
        }
        return Optional.of("OK:PTT preference updated.");
    }

    public static Optional<String> announce(Guild guild, String channelId, String title, String content,
                                            String mentionRoleId, String presetKey, Boolean asEmbed) {
        var channelOpt = MessageUtil.tryGetChannel(guild, channelId);
        if (channelOpt.isEmpty()) {
            return Optional.of("NOT_FOUND:Announcement channel not found");
        }
        MessageChannel messageChannel = channelOpt.get();
        String mentionPrefix = "";
        if (mentionRoleId != null && !mentionRoleId.isBlank()) {
            Role role = guild.getRoleById(mentionRoleId);
            if (role == null) {
                return Optional.of("NOT_FOUND:Mention role not found");
            }
            mentionPrefix = role.getAsMention() + "\n";
        }
        String finalContent = mentionPrefix + (content == null ? "" : content);
        boolean embedMode = Boolean.TRUE.equals(asEmbed) || (title != null && !title.isBlank());
        if (embedMode) {
            MessageEmbed embed = EmbedUtils.getBuilder()
                    .setTitle(title == null ? "Operations Update" : title)
                    .setDescription(content == null || content.isBlank() ? "No body provided." : content)
                    .setFooter("Sent from Ops Console" + (presetKey != null ? " • " + presetKey : ""))
                    .build();
            messageChannel.sendMessage(mentionPrefix.isBlank() ? "" : mentionPrefix).setEmbeds(embed).queue();
        } else {
            messageChannel.sendMessage(finalContent).queue();
        }
        return Optional.of("OK:Announcement sent.");
    }

    public static boolean canAccessOpsPlan(Guild guild, boolean enforce) {
        return true;
    }

    /**
     * Publish a draft roster (same rules as RosterControllerV2 HTTP publish).
     */
    public static Optional<String> publishRoster(Member member, String rosterId) {
        if (member == null) {
            return Optional.of("FORBIDDEN:User is not a member of this guild");
        }
        Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
        if (rosterOpt.isEmpty()) {
            return Optional.of("NOT_FOUND:Roster not found");
        }
        Roster roster = rosterOpt.get();
        Guild guild = Bot.jda.getGuildById(roster.getGuildID());
        if (guild == null) {
            return Optional.of("NOT_FOUND:Guild not found");
        }
        if (!guild.getId().equals(member.getGuild().getId())) {
            return Optional.of("VALIDATION_ERROR:Roster guild mismatch");
        }
        if (!canManageRosterWs(member, roster, guild)) {
            return Optional.of("FORBIDDEN:No permission to publish this roster");
        }
        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
        if (guildManager == null) {
            return Optional.of("INTERNAL_ERROR:Guild manager not found");
        }
        GuildConfig guildConfig = guildManager.getConfig();
        String defaultChannelId = guildConfig.getFeature(GuildFeatureType.ROSTER)
                .getOption("default_channel")
                .getValue();
        if (defaultChannelId == null || defaultChannelId.equals("DEFAULT_VALUE") || defaultChannelId.equals("unknown")) {
            return Optional.of("VALIDATION_ERROR:No default roster channel configured for this guild");
        }
        TextChannel channel = guild.getTextChannelById(defaultChannelId);
        if (channel == null) {
            return Optional.of("NOT_FOUND:Default roster channel not found");
        }
        roster.setDraft(false);
        roster.setChannelID(defaultChannelId);
        roster.bumpRosterStructureRevision();
        String uId = member.getId();
        try {
            channel.sendMessage("").useComponentsV2().setComponents(roster.asContainer()).queue(message -> {
                roster.setMessageID(message.getId());
                roster.bumpRosterStructureRevision();
                roster.updateSelf();
                RealtimeEvents.publishRosterUpdated(roster.getGuildID(), roster.getSnowflakeID(), "published", uId, roster);
                Log.info("Published roster " + rosterId + " to channel " + defaultChannelId);
            }, failure -> Log.error("Failed to publish roster " + rosterId + ": " + failure.getMessage()));
            roster.updateSelf();
            return Optional.of("OK:Roster published successfully");
        } catch (Exception e) {
            Log.logStackTrace(e);
            return Optional.of("INTERNAL_ERROR:Failed to post roster message: " + e.getMessage());
        }
    }

    private static boolean canManageRosterWs(Member member, Roster roster, Guild guild) {
        if (member.getId().equals(roster.getOwnerID())) {
            return true;
        }
        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
        if (guildManager == null) {
            return false;
        }
        GuildConfig guildConfig = guildManager.getConfig();
        List<String> manageRoleIds = guildConfig.getFeature(GuildFeatureType.ROSTER)
                .getOption("manage_role")
                .getValues();
        for (String roleId : manageRoleIds) {
            if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) {
                continue;
            }
            Role role = guild.getRoleById(roleId);
            if (role != null && member.getRoles().contains(role)) {
                return true;
            }
        }
        return false;
    }
}
