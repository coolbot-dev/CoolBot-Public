package dev.coolbot.bot.interactions.commands.vc;

import dev.coolbot.bot.db.dbutils.VoiceChannelUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.VCManChannel;
import dev.coolbot.bot.listeners.GuildLogListener;
import dev.coolbot.bot.managers.guild.features.FeatureOption;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.services.GuildAuditService;
import dev.coolbot.bot.utils.VCManagerRouteSupport;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.PermissionOverride;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.entities.channel.middleman.AudioChannel;

import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

public final class VCCommandSupport {
    static final int RENAME_COOLDOWN_SECONDS = 360;
    private static final EnumSet<Permission> VC_MANAGER_BYPASS_PERMISSIONS = EnumSet.of(
        Permission.VIEW_CHANNEL,
        Permission.VOICE_CONNECT,
        Permission.VOICE_SPEAK,
        Permission.VOICE_MOVE_OTHERS,
        Permission.VOICE_MUTE_OTHERS,
        Permission.VOICE_DEAF_OTHERS,
        Permission.USE_APPLICATION_COMMANDS
    );

    private VCCommandSupport() {
    }

    static Optional<ManagedChannelContext> resolveManagedChannel(SlashCommandContext ctx) {
        if (ctx.getMember() == null || ctx.getMember().getVoiceState() == null || !ctx.getMember().getVoiceState().inAudioChannel()) {
            return Optional.empty();
        }

        AudioChannel currentChannel = ctx.getMember().getVoiceState().getChannel();
        if (!(currentChannel instanceof VoiceChannel voiceChannel)) {
            return Optional.empty();
        }

        GuildConfig guildConfig = ctx.getGuildConfig();
        if (!guildConfig.isVcMan()
            || !VCManagerRouteSupport.isManagedCategory(guildConfig, voiceChannel.getParentCategoryId())
            || !VoiceChannelUtils.isVoiceChannelInDB(voiceChannel.getId())) {
            return Optional.empty();
        }

        VCManChannel managedChannel = VoiceChannelUtils.findVoiceChannelByID(voiceChannel.getId());
        if (managedChannel == null) {
            return Optional.empty();
        }

        String ownerId = managedChannel.getOwnerId();
        if ((ownerId == null || ownerId.isBlank()) && !voiceChannel.getMembers().isEmpty()) {
            Member inferredOwner = firstNonBotMember(voiceChannel.getMembers());
            if (inferredOwner != null) {
                managedChannel.setOwnerId(inferredOwner.getId()).updateSelf();
                ownerId = inferredOwner.getId();
            }
        }

        Member owner = ownerId != null ? ctx.getGuild().getMemberById(ownerId) : null;
        return Optional.of(new ManagedChannelContext(guildConfig, voiceChannel, managedChannel, owner));
    }

    static boolean canManage(Member member, ManagedChannelContext context) {
        return member != null
            && (member.hasPermission(Permission.MANAGE_SERVER)
            || member.hasPermission(Permission.ADMINISTRATOR)
            || hasManagerRole(member, context.guildConfig())
            || member.getId().equals(context.managedChannel().getOwnerId()));
    }

    static boolean canClaim(Member member, ManagedChannelContext context) {
        if (member == null) {
            return false;
        }
        if (member.hasPermission(Permission.MANAGE_SERVER) || member.hasPermission(Permission.ADMINISTRATOR)) {
            return true;
        }
        if (hasManagerRole(member, context.guildConfig())) {
            return true;
        }

        Member owner = context.owner();
        if (owner == null || owner.getVoiceState() == null || !owner.getVoiceState().inAudioChannel()) {
            return true;
        }
        AudioChannel ownerChannel = owner.getVoiceState().getChannel();
        return ownerChannel == null || !Objects.equals(ownerChannel.getId(), context.channel().getId());
    }

    static boolean isLocked(ManagedChannelContext context) {
        Set<String> managerRoleIds = getManagerRoleIds(context.guildConfig(), context.channel().getGuild());
        Role everyone = context.channel().getGuild().getPublicRole();
        boolean anyRoleOverride = false;
        for (PermissionOverride override : context.channel().getPermissionOverrides()) {
            Role role = override.getRole();
            if (role == null || role.equals(everyone) || managerRoleIds.contains(role.getId())) {
                continue;
            }
            anyRoleOverride = true;
            if (!override.getDenied().contains(Permission.VOICE_CONNECT)) {
                return false;
            }
        }
        return anyRoleOverride;
    }

    static int lockWithoutManagerRole(ManagedChannelContext context) {
        return lockWithoutManagerRole(context, null);
    }

    static int lockWithoutManagerRole(ManagedChannelContext context, String auditReason) {
        Set<String> managerRoleIds = getManagerRoleIds(context.guildConfig(), context.channel().getGuild());
        Role everyone = context.channel().getGuild().getPublicRole();
        int updated = 0;
        for (PermissionOverride override : context.channel().getPermissionOverrides()) {
            Role role = override.getRole();
            if (role == null || role.equals(everyone) || managerRoleIds.contains(role.getId())) {
                continue;
            }
            if (auditReason == null || auditReason.isBlank()) {
                override.getManager()
                    .deny(Permission.VOICE_CONNECT)
                    .grant(Permission.USE_APPLICATION_COMMANDS)
                    .queue();
            } else {
                override.getManager()
                    .deny(Permission.VOICE_CONNECT)
                    .grant(Permission.USE_APPLICATION_COMMANDS)
                    .reason(auditReason)
                    .queue();
            }
            updated++;
        }
        applyManagerRolePermissions(context.guildConfig(), context.channel());
        return updated;
    }

    static int unlockWithoutManagerRole(ManagedChannelContext context) {
        return unlockWithoutManagerRole(context, null);
    }

    static int unlockWithoutManagerRole(ManagedChannelContext context, String auditReason) {
        Set<String> managerRoleIds = getManagerRoleIds(context.guildConfig(), context.channel().getGuild());
        Role everyone = context.channel().getGuild().getPublicRole();
        int updated = 0;
        for (PermissionOverride override : context.channel().getPermissionOverrides()) {
            Role role = override.getRole();
            if (role == null || role.equals(everyone) || managerRoleIds.contains(role.getId())) {
                continue;
            }
            if (auditReason == null || auditReason.isBlank()) {
                override.getManager()
                    .clear(Permission.VOICE_CONNECT)
                    .grant(Permission.VOICE_CONNECT)
                    .grant(Permission.USE_APPLICATION_COMMANDS)
                    .queue();
            } else {
                override.getManager()
                    .clear(Permission.VOICE_CONNECT)
                    .grant(Permission.VOICE_CONNECT)
                    .grant(Permission.USE_APPLICATION_COMMANDS)
                    .reason(auditReason)
                    .queue();
            }
            updated++;
        }
        
        applyManagerRolePermissions(context.guildConfig(), context.channel());
        return updated;
    }

    public static boolean allowUserTargetedActions(GuildConfig guildConfig) {
        FeatureOption option = guildConfig.getFeature(GuildFeatureType.VCMAN).getOption("allow_user_targeted_actions");
        String value = option != null ? option.getValue() : null;
        return value == null || value.isBlank() || Boolean.parseBoolean(value);
    }

    static boolean hasManagerRole(Member member, GuildConfig guildConfig) {
        if (member == null) {
            return false;
        }
        Set<String> managerRoleIds = getManagerRoleIds(guildConfig, member.getGuild());
        return member.getRoles().stream().anyMatch(role -> managerRoleIds.contains(role.getId()));
    }

    public static void applyManagerRolePermissions(GuildConfig guildConfig, VoiceChannel channel) {
        for (Role managerRole : getManagerRoles(guildConfig, channel.getGuild())) {
            channel.upsertPermissionOverride(managerRole).grant(VC_MANAGER_BYPASS_PERMISSIONS).queue();
        }
    }

    static String auditReason(SlashCommandContext ctx, String action) {
        String actor = ctx.getUser() != null ? ctx.getUser().getName() : "unknown";
        String actorId = ctx.getUser() != null ? ctx.getUser().getId() : "unknown";
        return "VCMAN: " + action + " by " + actor + " (" + actorId + ")";
    }

    static void logCommandEvent(SlashCommandContext ctx, ManagedChannelContext context, String action, String details) {
        GuildAuditService.record(
            ctx.getGuild().getId(),
            "vc_channel",
            context.channel().getId(),
            context.channel().getName(),
            action,
            ctx.getUser() != null ? ctx.getUser().getId() : null,
            "user",
            "discord",
            List.of(),
            GuildAuditService.compactMetadata(
                GuildAuditService.toMetadata(
                    "channelId", context.channel().getId(),
                    "channelName", context.channel().getName(),
                    "ownerId", context.managedChannel().getOwnerId(),
                    "sourceChannelId", context.managedChannel().getSourceChannelId()
                ),
                "details", details
            )
        );
        GuildLogListener.logVCManCommandEvent(
            ctx.getGuild(),
            ctx.getMember(),
            context.channel().getName(),
            context.channel().getId(),
            action,
            details
        );
    }

    private static List<Role> getManagerRoles(GuildConfig guildConfig, net.dv8tion.jda.api.entities.Guild guild) {
        if (guildConfig == null || guild == null) {
            return List.of();
        }
        FeatureOption managerRoleOption = guildConfig.getFeature(GuildFeatureType.VCMAN).getOption("manager_role");
        List<String> managerRoleIds = managerRoleOption != null ? managerRoleOption.getValues() : List.of();
        return managerRoleIds.stream()
            .filter(VCManagerRouteSupport::isConfiguredId)
            .map(guild::getRoleById)
            .filter(Objects::nonNull)
            .toList();
    }

    private static Set<String> getManagerRoleIds(GuildConfig guildConfig, net.dv8tion.jda.api.entities.Guild guild) {
        return getManagerRoles(guildConfig, guild).stream()
            .map(Role::getId)
            .collect(java.util.stream.Collectors.toSet());
    }

    static Member firstNonBotMember(List<Member> members) {
        if (members == null) {
            return null;
        }
        return members.stream()
            .filter(Objects::nonNull)
            .filter(member -> !member.getUser().isBot())
            .findFirst()
            .orElse(members.stream().filter(Objects::nonNull).findFirst().orElse(null));
    }

    record ManagedChannelContext(GuildConfig guildConfig, VoiceChannel channel, VCManChannel managedChannel, Member owner) {
    }
}
