package dev.coolbot.bot.services.template;

import dev.coolbot.bot.api.v2.dto.template.*;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.IPermissionHolder;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.attribute.ICategorizableChannel;
import net.dv8tion.jda.api.entities.channel.attribute.IPositionableChannel;
import net.dv8tion.jda.api.entities.channel.attribute.IAgeRestrictedChannel;
import net.dv8tion.jda.api.entities.channel.attribute.ISlowmodeChannel;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.entities.PermissionOverride;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Builds Xenon-compatible guild template JSON from JDA Guild.
 * Template-local ids: roles 0=@everyone, 1..n; channels 1..m (categories first, then children).
 */
public class TemplateExportService {

    /**
     * Build Xenon-shaped template data and ID mappings from the guild.
     * Mappings allow config (channel/role IDs) to be remapped when restoring to another guild.
     */
    public static TemplateExportResult exportFromGuild(Guild guild) {
        XenonTemplateData data = new XenonTemplateData();

        data.setName(guild.getName());
        data.setDescription(getGuildDescription(guild));
        data.setRegion(getGuildRegion(guild));
        data.setVerification_level(getVerificationLevelKey(guild));
        data.setDefault_message_notifications(getDefaultNotificationLevelKey(guild));
        data.setExplicit_content_filter(getExplicitContentFilterKey(guild));
        data.setPreferred_locale(getGuildLocale(guild));
        data.setAfk_timeout(getAfkTimeoutSeconds(guild));
        data.setSystem_channel_flags(guild.getSystemChannelFlagsRaw());

        // Build role map: snowflake -> template id (0 = @everyone, 1..n)
        List<Role> roleList = guild.getRoles();
        Map<String, Integer> roleIdToTemplateId = new HashMap<>();
        int roleTemplateId = 0;
        for (Role role : roleList) {
            roleIdToTemplateId.put(role.getId(), roleTemplateId++);
        }

        List<XenonRole> xenonRoles = new ArrayList<>();
        for (Role role : roleList) {
            XenonRole xr = new XenonRole();
            xr.setId(roleIdToTemplateId.get(role.getId()));
            xr.setName(role.getName());
            xr.setPermissions(role.getPermissionsRaw());
            xr.setColor(role.getColorRaw());
            xr.setHoist(role.isHoisted());
            xr.setMentionable(role.isMentionable());
            xr.setIcon("");
            xr.setUnicode_emoji("");
            xenonRoles.add(xr);
        }
        data.setRoles(xenonRoles);

        // Channels: topological order - categories first (by position), then non-category (by position, then by parent)
        List<GuildChannel> allChannels = guild.getChannels();
        List<GuildChannel> categories = allChannels.stream()
            .filter(c -> c.getType() == ChannelType.CATEGORY)
            .sorted(Comparator.comparingInt(TemplateExportService::getChannelPosition))
            .collect(Collectors.toList());
        List<GuildChannel> nonCategories = allChannels.stream()
            .filter(c -> c.getType() != ChannelType.CATEGORY)
            .sorted(Comparator
                .comparing(TemplateExportService::getParentCategoryPosition, Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparingInt(TemplateExportService::getChannelPosition))
            .collect(Collectors.toList());

        List<GuildChannel> orderedChannels = new ArrayList<>(categories);
        orderedChannels.addAll(nonCategories);

        Map<String, Integer> channelIdToTemplateId = new HashMap<>();
        int channelTemplateId = 1; // 1..m (0 = no parent)
        for (GuildChannel ch : orderedChannels) {
            channelIdToTemplateId.put(ch.getId(), channelTemplateId++);
        }

        data.setAfk_channel_id(mapAfkChannelToTemplateId(guild, channelIdToTemplateId));
        data.setSystem_channel_id(mapSystemChannelToTemplateId(guild, channelIdToTemplateId));

        List<XenonChannel> xenonChannels = new ArrayList<>();
        for (GuildChannel ch : orderedChannels) {
            XenonChannel xc = toXenonChannel(ch, channelIdToTemplateId, roleIdToTemplateId);
            xc.setId(channelIdToTemplateId.get(ch.getId()));
            xenonChannels.add(xc);
        }
        data.setChannels(xenonChannels);

        return new TemplateExportResult(data, channelIdToTemplateId, roleIdToTemplateId);
    }

    /** Convenience: returns only the template (e.g. for JSON export endpoint). */
    public static XenonTemplateData exportTemplateOnly(Guild guild) {
        return exportFromGuild(guild).getTemplate();
    }

    private static int getChannelPosition(GuildChannel ch) {
        return ch instanceof IPositionableChannel ? ((IPositionableChannel) ch).getPositionRaw() : 0;
    }

    private static Integer getParentCategoryPosition(GuildChannel ch) {
        if (!(ch instanceof ICategorizableChannel)) return null;
        Category parent = ((ICategorizableChannel) ch).getParentCategory();
        return parent != null && parent instanceof IPositionableChannel ? ((IPositionableChannel) parent).getPositionRaw() : null;
    }

    private static XenonChannel toXenonChannel(GuildChannel ch, Map<String, Integer> channelIdToTemplateId, Map<String, Integer> roleIdToTemplateId) {
        XenonChannel xc = new XenonChannel();
        xc.setType(channelTypeToDiscordId(ch.getType()));
        xc.setName(ch.getName());
        xc.setPosition(getChannelPosition(ch));
        Category parent = ch instanceof ICategorizableChannel ? ((ICategorizableChannel) ch).getParentCategory() : null;
        xc.setParent_id(parent != null ? channelIdToTemplateId.getOrDefault(parent.getId(), 0) : 0);
        xc.setNsfw(ch instanceof IAgeRestrictedChannel && ((IAgeRestrictedChannel) ch).isNSFW());
        xc.setRate_limit_per_user(ch instanceof ISlowmodeChannel ? ((ISlowmodeChannel) ch).getSlowmode() : 0);

        if (ch instanceof TextChannel) {
            xc.setTopic(((TextChannel) ch).getTopic());
            xc.setDefault_auto_archive_duration(getDefaultArchiveDurationKey(((TextChannel) ch)));
        }
        if (ch instanceof VoiceChannel) {
            xc.setBitrate(((VoiceChannel) ch).getBitrate());
            xc.setUser_limit(((VoiceChannel) ch).getUserLimit());
        }

        List<XenonPermissionOverwrite> overwrites = new ArrayList<>();
        for (PermissionOverride po : ch.getPermissionContainer().getPermissionOverrides()) {
            IPermissionHolder holder = po.getPermissionHolder();
            int templateId;
            int type;
            if (holder instanceof Role) {
                templateId = roleIdToTemplateId.getOrDefault(holder.getId(), -1);
                type = 0;
            } else {
                // Member overwrite: Xenon type 1. We don't have template member ids; skip or use 0. Skip for template compatibility.
                continue;
            }
            if (templateId < 0) continue;
            overwrites.add(new XenonPermissionOverwrite(templateId, type, po.getAllowedRaw(), po.getDeniedRaw()));
        }
        xc.setPermission_overwrites(overwrites);

        return xc;
    }

    private static int channelTypeToDiscordId(ChannelType type) {
        if (type == ChannelType.TEXT || type == ChannelType.NEWS) return 0; // GUILD_TEXT
        if (type == ChannelType.VOICE) return 2;
        if (type == ChannelType.CATEGORY) return 4;
        return 0;
    }

    private static int getDefaultArchiveDurationKey(TextChannel ch) {
        return 0;
    }

    private static int mapAfkChannelToTemplateId(Guild guild, Map<String, Integer> channelIdToTemplateId) {
        VoiceChannel afkChannel = guild.getAfkChannel();
        if (afkChannel != null) {
            return channelIdToTemplateId.getOrDefault(afkChannel.getId(), 0);
        }
        return 0;
    }

    private static int mapSystemChannelToTemplateId(Guild guild, Map<String, Integer> channelIdToTemplateId) {
        TextChannel systemChannel = guild.getSystemChannel();
        if (systemChannel != null) {
            return channelIdToTemplateId.getOrDefault(systemChannel.getId(), 0);
        }
        return 0;
    }

    private static String getGuildDescription(Guild guild) {
        try {
            return guild.getDescription() != null ? guild.getDescription() : "";
        } catch (Exception e) {
            return "";
        }
    }

    private static String getGuildRegion(Guild guild) {
        try {
            return guild.getLocale() != null ? "us-east" : "us-east";
        } catch (Exception e) {
            return "us-east";
        }
    }

    private static int getVerificationLevelKey(Guild guild) {
        try {
            return guild.getVerificationLevel().getKey();
        } catch (Exception e) {
            return 0;
        }
    }

    private static int getDefaultNotificationLevelKey(Guild guild) {
        try {
            return guild.getDefaultNotificationLevel().getKey();
        } catch (Exception e) {
            return 0;
        }
    }

    private static int getExplicitContentFilterKey(Guild guild) {
        try {
            return guild.getExplicitContentLevel().getKey();
        } catch (Exception e) {
            return 0;
        }
    }

    private static String getGuildLocale(Guild guild) {
        try {
            return guild.getLocale() != null ? guild.getLocale().getLocale() : "en-US";
        } catch (Exception e) {
            return "en-US";
        }
    }

    private static int getAfkTimeoutSeconds(Guild guild) {
        try {
            return (int) guild.getAfkTimeout().getSeconds();
        } catch (Exception e) {
            return 900;
        }
    }
}
