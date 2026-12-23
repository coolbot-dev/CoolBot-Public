package dev.coolbot.bot.interactions.commands.roster;

import dev.coolbot.bot.db.objects.Roster;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.components.selections.SelectOption;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public final class RosterChannelOptions {
    public static final int DISCORD_SELECT_OPTION_LIMIT = 25;

    private RosterChannelOptions() {
    }

    public static List<SelectOption> startCategoryOptions(Guild guild, Member actor, String defaultCategoryId) {
        List<Category> categories = guild.getCategories();
        List<SelectOption> options = new ArrayList<>();
        addDefaultCategoryOption(options, guild.getCategoryById(cleanId(defaultCategoryId)));

        for (Category category : categories) {
            if (options.size() >= DISCORD_SELECT_OPTION_LIMIT) {
                break;
            }
            if (isDefault(category.getId(), defaultCategoryId) || !canUseStartCategory(actor, category)) {
                continue;
            }
            options.add(toOption(category));
        }

        return options;
    }

    public static List<SelectOption> endVoiceChannelOptions(Guild guild, Member actor, Roster roster, String defaultChannelId) {
        List<VoiceChannel> channels = guild.getVoiceChannels();
        List<SelectOption> options = new ArrayList<>();
        addDefaultVoiceOption(options, guild.getVoiceChannelById(cleanId(defaultChannelId)));

        Set<String> rosterMemberIds = rosterVoiceMemberIds(guild, roster);
        Set<String> rosterVoiceChannelIds = rosterVoiceChannelIds(roster);
        for (VoiceChannel channel : channels) {
            if (options.size() >= DISCORD_SELECT_OPTION_LIMIT) {
                break;
            }
            if (isDefault(channel.getId(), defaultChannelId) || rosterVoiceChannelIds.contains(channel.getId()) || !canUseEndVoiceChannel(actor, channel, rosterMemberIds)) {
                continue;
            }
            options.add(toOption(channel));
        }

        return options;
    }

    public static boolean isAllowedStartCategory(Guild guild, Member actor, String categoryId, String defaultCategoryId) {
        Category category = guild.getCategoryById(cleanId(categoryId));
        if (category == null) {
            return false;
        }
        return canBotUseStartCategory(category) && (isDefault(categoryId, defaultCategoryId) || canActorSeeStartCategory(actor, category));
    }

    public static boolean isAllowedEndVoiceChannel(Guild guild, Member actor, Roster roster, String channelId, String defaultChannelId) {
        VoiceChannel channel = guild.getVoiceChannelById(cleanId(channelId));
        if (channel == null) {
            return false;
        }
        Set<String> rosterVoiceChannelIds = rosterVoiceChannelIds(roster);
        return !rosterVoiceChannelIds.contains(channel.getId())
                && canBotUseEndVoiceChannel(channel)
                && (isDefault(channelId, defaultChannelId) || canActorUseEndVoiceChannel(actor, channel, rosterVoiceMemberIds(guild, roster)));
    }

    private static void addDefaultCategoryOption(List<SelectOption> options, Category category) {
        if (category != null) {
            options.add(toOption(category).withDefault(true));
        }
    }

    private static void addDefaultVoiceOption(List<SelectOption> options, VoiceChannel channel) {
        if (channel != null) {
            options.add(toOption(channel).withDefault(true));
        }
    }

    private static boolean canUseStartCategory(Member actor, Category category) {
        return canBotUseStartCategory(category) && canActorSeeStartCategory(actor, category);
    }

    private static boolean canActorSeeStartCategory(Member actor, Category category) {
        return actor != null
                && actor.hasPermission(category, Permission.VIEW_CHANNEL);
    }

    private static boolean canBotUseStartCategory(Category category) {
        return category.getGuild().getSelfMember().hasPermission(category, Permission.VIEW_CHANNEL, Permission.MANAGE_CHANNEL);
    }

    private static boolean canUseEndVoiceChannel(Member actor, VoiceChannel channel, Set<String> rosterMemberIds) {
        return canBotUseEndVoiceChannel(channel) && canActorUseEndVoiceChannel(actor, channel, rosterMemberIds);
    }

    private static boolean canActorUseEndVoiceChannel(Member actor, VoiceChannel channel, Set<String> rosterMemberIds) {
        if (actor == null || !actor.hasPermission(channel, Permission.VIEW_CHANNEL, Permission.VOICE_CONNECT)) {
            return false;
        }
        int limit = channel.getUserLimit();
        if (limit <= 0) {
            return true;
        }
        long rosterMembersAlreadyInTarget = channel.getMembers().stream()
                .map(Member::getId)
                .filter(rosterMemberIds::contains)
                .count();
        return channel.getMembers().size() + Math.max(0, rosterMemberIds.size() - (int) rosterMembersAlreadyInTarget) <= limit;
    }

    private static boolean canBotUseEndVoiceChannel(VoiceChannel channel) {
        return channel.getGuild().getSelfMember().hasPermission(channel, Permission.VIEW_CHANNEL, Permission.VOICE_CONNECT, Permission.VOICE_MOVE_OTHERS);
    }

    private static Set<String> rosterVoiceMemberIds(Guild guild, Roster roster) {
        Set<String> memberIds = new HashSet<>();
        if (roster == null || roster.getVoiceChannels() == null) {
            return memberIds;
        }
        for (String channelId : roster.getVoiceChannels().values()) {
            VoiceChannel channel = guild.getVoiceChannelById(cleanId(channelId));
            if (channel == null) {
                continue;
            }
            channel.getMembers().stream()
                    .map(Member::getId)
                    .filter(Objects::nonNull)
                    .forEach(memberIds::add);
        }
        return memberIds;
    }

    private static Set<String> rosterVoiceChannelIds(Roster roster) {
        Set<String> channelIds = new HashSet<>();
        if (roster == null || roster.getVoiceChannels() == null) {
            return channelIds;
        }
        roster.getVoiceChannels().values().stream()
                .map(RosterChannelOptions::cleanId)
                .filter(Objects::nonNull)
                .forEach(channelIds::add);
        return channelIds;
    }

    private static SelectOption toOption(Category category) {
        return SelectOption.of(truncate(category.getName()), category.getId());
    }

    private static SelectOption toOption(VoiceChannel channel) {
        return SelectOption.of(truncate(channel.getName()), channel.getId());
    }

    private static boolean isDefault(String channelId, String defaultChannelId) {
        String cleanChannelId = cleanId(channelId);
        String cleanDefaultId = cleanId(defaultChannelId);
        return cleanChannelId != null && cleanChannelId.equals(cleanDefaultId);
    }

    private static String cleanId(String id) {
        if (id == null || id.isBlank() || id.equals("DEFAULT_VALUE") || id.equals("unknown")) {
            return null;
        }
        return id.trim();
    }

    private static String truncate(String label) {
        if (label == null || label.isBlank()) {
            return "Unnamed";
        }
        return label.length() <= 100 ? label : label.substring(0, 97) + "...";
    }
}
