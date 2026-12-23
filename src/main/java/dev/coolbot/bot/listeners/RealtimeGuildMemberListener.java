package dev.coolbot.bot.listeners;

import dev.coolbot.bot.api.realtime.RealtimeEvents;
import net.dv8tion.jda.api.events.guild.member.GuildMemberRemoveEvent;
import net.dv8tion.jda.api.events.guild.member.update.GuildMemberUpdateNicknameEvent;
import net.dv8tion.jda.api.events.guild.member.GuildMemberRoleAddEvent;
import net.dv8tion.jda.api.events.guild.member.GuildMemberRoleRemoveEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import org.jetbrains.annotations.NotNull;

/**
 * Publishes guild.member.updated and guild.member.left to the realtime WebSocket
 * so the dashboard can refresh RSI Compare or update rows when Discord members change.
 */
public class RealtimeGuildMemberListener extends ListenerAdapter {

    @Override
    public void onGuildMemberUpdateNickname(@NotNull GuildMemberUpdateNicknameEvent event) {
        RsiCompareRealtimeHelper.onGuildMemberUpdated(event.getGuild(), event.getMember(), "nickname");
    }

    @Override
    public void onGuildMemberRoleAdd(@NotNull GuildMemberRoleAddEvent event) {
        RsiCompareRealtimeHelper.onGuildMemberUpdated(event.getGuild(), event.getMember(), "roles");
    }

    @Override
    public void onGuildMemberRoleRemove(@NotNull GuildMemberRoleRemoveEvent event) {
        RsiCompareRealtimeHelper.onGuildMemberUpdated(event.getGuild(), event.getMember(), "roles");
    }

    @Override
    public void onGuildMemberRemove(@NotNull GuildMemberRemoveEvent event) {
        RealtimeEvents.publishGuildMemberLeft(event.getGuild().getId(), event.getUser().getId());
    }
}
