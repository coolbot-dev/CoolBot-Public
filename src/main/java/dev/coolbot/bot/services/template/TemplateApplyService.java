package dev.coolbot.bot.services.template;

import dev.coolbot.bot.api.v2.dto.template.*;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.attribute.IPositionableChannel;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import net.dv8tion.jda.api.managers.GuildManager;
import net.dv8tion.jda.api.requests.restaction.ChannelAction;
import net.dv8tion.jda.api.requests.restaction.RoleAction;

import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * Applies a Xenon-compatible template to a guild: delete existing channels/roles,
 * create roles and channels from template, set permission overwrites, update guild settings.
 */
public class TemplateApplyService {

    private static final long RATE_LIMIT_DELAY_MS = 600;

    public static ApplyResult apply(Guild guild, XenonTemplateData data) {
        ApplyResult result = new ApplyResult();
        try {
            // 1. Delete all channels (children first, then categories)
            List<GuildChannel> channels = new ArrayList<>(guild.getChannels());
            channels.sort((a, b) -> {
                boolean aCat = a.getType() == ChannelType.CATEGORY;
                boolean bCat = b.getType() == ChannelType.CATEGORY;
                if (aCat && !bCat) return 1;
                if (!aCat && bCat) return -1;
                int posA = a instanceof IPositionableChannel ? ((IPositionableChannel) a).getPositionRaw() : 0;
                int posB = b instanceof IPositionableChannel ? ((IPositionableChannel) b).getPositionRaw() : 0;
                return Integer.compare(posA, posB);
            });
            for (GuildChannel ch : channels) {
                try {
                    ch.delete().complete();
                    result.channelsDeleted++;
                    delay();
                } catch (Exception e) {
                    result.errors.add("Delete channel " + ch.getName() + ": " + e.getMessage());
                }
            }

            // 2. Delete all roles except @everyone
            Role everyone = guild.getPublicRole();
            for (Role role : guild.getRoles()) {
                if (role.getId().equals(everyone.getId()) || role.isManaged()) continue;
                try {
                    role.delete().complete();
                    result.rolesDeleted++;
                    delay();
                } catch (Exception e) {
                    result.errors.add("Delete role " + role.getName() + ": " + e.getMessage());
                }
            }

            // 3. Build template role id -> Discord Role (0 = @everyone, 1..n = created)
            Map<Integer, Role> templateRoleIdToRole = new HashMap<>();
            templateRoleIdToRole.put(0, everyone);

            List<XenonRole> roles = data.getRoles() != null ? data.getRoles() : Collections.emptyList();
            for (XenonRole xr : roles) {
                int tid = xr.getId();
                if (tid == 0) {
                    try {
                        everyone.getManager().setPermissions(xr.getPermissions()).complete();
                        delay();
                    } catch (Exception e) {
                        result.errors.add("Update @everyone: " + e.getMessage());
                    }
                    continue;
                }
                try {
                    RoleAction action = guild.createRole()
                        .setName(sanitizeName(xr.getName(), 100))
                        .setPermissions(xr.getPermissions())
                        .setColor(xr.getColor())
                        .setHoisted(xr.isHoist())
                        .setMentionable(xr.isMentionable());
                    Role created = action.complete();
                    templateRoleIdToRole.put(tid, created);
                    result.rolesCreated++;
                    delay();
                } catch (Exception e) {
                    result.errors.add("Create role " + xr.getName() + ": " + e.getMessage());
                }
            }

            // 4. Create channels (categories first, then children by parent_id)
            List<XenonChannel> templateChannels = data.getChannels() != null ? data.getChannels() : Collections.emptyList();
            Map<Integer, GuildChannel> templateChannelIdToChannel = new HashMap<>();

            List<XenonChannel> categories = new ArrayList<>();
            List<XenonChannel> others = new ArrayList<>();
            for (XenonChannel xc : templateChannels) {
                if (xc.getType() == 4) categories.add(xc);
                else others.add(xc);
            }
            categories.sort(Comparator.comparingInt(XenonChannel::getPosition));
            others.sort(Comparator.comparingInt(XenonChannel::getPosition));

            for (XenonChannel xc : categories) {
                try {
                    ChannelAction<Category> action = guild.createCategory(sanitizeName(xc.getName(), 100));
                    applyOverwrites(action, xc, templateRoleIdToRole);
                    Category cat = action.complete();
                    templateChannelIdToChannel.put(xc.getId(), cat);
                    result.channelsCreated++;
                    delay();
                } catch (Exception e) {
                    result.errors.add("Create category " + xc.getName() + ": " + e.getMessage());
                }
            }

            for (XenonChannel xc : others) {
                try {
                    Category parent = (Category) templateChannelIdToChannel.get(xc.getParent_id());
                    GuildChannel created;
                    if (xc.getType() == 0) {
                        ChannelAction<TextChannel> action = parent != null
                            ? parent.createTextChannel(sanitizeName(xc.getName(), 100))
                            : guild.createTextChannel(sanitizeName(xc.getName(), 100));
                        action.setTopic(xc.getTopic() != null ? xc.getTopic() : "").setNSFW(xc.isNsfw());
                        if (xc.getRate_limit_per_user() > 0) action.setSlowmode(xc.getRate_limit_per_user());
                        applyOverwrites(action, xc, templateRoleIdToRole);
                        created = action.complete();
                    } else if (xc.getType() == 2) {
                        ChannelAction<VoiceChannel> action = parent != null
                            ? parent.createVoiceChannel(sanitizeName(xc.getName(), 100))
                            : guild.createVoiceChannel(sanitizeName(xc.getName(), 100));
                        action.setBitrate(Math.min(384000, Math.max(8000, xc.getBitrate())));
                        applyOverwrites(action, xc, templateRoleIdToRole);
                        created = action.complete();
                        if (xc.getUser_limit() > 0 && created instanceof VoiceChannel) {
                            ((VoiceChannel) created).getManager().setUserLimit(xc.getUser_limit()).complete();
                            delay();
                        }
                    } else {
                        continue;
                    }
                    templateChannelIdToChannel.put(xc.getId(), created);
                    result.channelsCreated++;
                    delay();
                } catch (Exception e) {
                    result.errors.add("Create channel " + xc.getName() + ": " + e.getMessage());
                }
            }

            // 5. Guild settings
            try {
                GuildManager mgr = guild.getManager();
                if (data.getName() != null && !data.getName().isEmpty()) {
                    mgr.setName(sanitizeName(data.getName(), 100));
                }
                mgr.setVerificationLevel(net.dv8tion.jda.api.entities.Guild.VerificationLevel.fromKey(data.getVerification_level()));
                mgr.setDefaultNotificationLevel(net.dv8tion.jda.api.entities.Guild.NotificationLevel.fromKey(data.getDefault_message_notifications()));
                mgr.setExplicitContentLevel(net.dv8tion.jda.api.entities.Guild.ExplicitContentLevel.fromKey(data.getExplicit_content_filter()));
                mgr.setAfkTimeout(net.dv8tion.jda.api.entities.Guild.Timeout.fromKey(data.getAfk_timeout()));
                if (data.getAfk_channel_id() > 0) {
                    GuildChannel afk = templateChannelIdToChannel.get(data.getAfk_channel_id());
                    if (afk instanceof VoiceChannel) mgr.setAfkChannel((VoiceChannel) afk);
                } else {
                    mgr.setAfkChannel(null);
                }
                if (data.getSystem_channel_id() > 0) {
                    GuildChannel sys = templateChannelIdToChannel.get(data.getSystem_channel_id());
                    if (sys instanceof TextChannel) mgr.setSystemChannel((TextChannel) sys);
                } else {
                    mgr.setSystemChannel(null);
                }
                mgr.setSystemChannelFlags(net.dv8tion.jda.api.entities.guild.SystemChannelFlag.getFlags(data.getSystem_channel_flags()));
                mgr.complete();
                result.settingsUpdated = true;
            } catch (Exception e) {
                result.errors.add("Guild settings: " + e.getMessage());
            }

            result.newChannelIdByTemplateId = new HashMap<>();
            for (Map.Entry<Integer, GuildChannel> e : templateChannelIdToChannel.entrySet()) {
                result.newChannelIdByTemplateId.put(e.getKey(), e.getValue().getId());
            }
            result.newRoleIdByTemplateId = new HashMap<>();
            for (Map.Entry<Integer, Role> e : templateRoleIdToRole.entrySet()) {
                result.newRoleIdByTemplateId.put(e.getKey(), e.getValue().getId());
            }
        } catch (Exception e) {
            result.errors.add("Apply: " + e.getMessage());
        }
        return result;
    }

    private static void applyOverwrites(ChannelAction<?> action, XenonChannel xc, Map<Integer, Role> templateRoleIdToRole) {
        if (xc.getPermission_overwrites() == null) return;
        for (XenonPermissionOverwrite po : xc.getPermission_overwrites()) {
            if (po.getType() != 0) continue;
            Role role = templateRoleIdToRole.get(po.getId());
            if (role != null) {
                action.addPermissionOverride(role, po.getAllow(), po.getDeny());
            }
        }
    }

    private static String sanitizeName(String name, int maxLen) {
        if (name == null) return "channel";
        String s = name.trim();
        if (s.isEmpty()) return "channel";
        if (s.length() > maxLen) s = s.substring(0, maxLen);
        return s;
    }

    private static void delay() {
        try {
            TimeUnit.MILLISECONDS.sleep(RATE_LIMIT_DELAY_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Interrupted", e);
        }
    }

    public static class ApplyResult {
        public int channelsDeleted;
        public int channelsCreated;
        public int rolesDeleted;
        public int rolesCreated;
        public boolean settingsUpdated;
        public final List<String> errors = new ArrayList<>();
        /** Xenon template channel ID -> new Discord channel ID (for config remapping). */
        public Map<Integer, String> newChannelIdByTemplateId = new HashMap<>();
        /** Xenon template role ID -> new Discord role ID (for config remapping). */
        public Map<Integer, String> newRoleIdByTemplateId = new HashMap<>();
    }
}
