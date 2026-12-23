package dev.coolbot.bot.utils;

import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Invite;
import net.dv8tion.jda.api.entities.channel.middleman.GuildMessageChannel;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Tracks invite use counts per guild so member joins can be attributed to an invite when possible.
 */
public final class InviteJoinTracker {

    private static final ConcurrentHashMap<String, ConcurrentHashMap<String, Integer>> guildInviteUses =
            new ConcurrentHashMap<>();

    private InviteJoinTracker() {
    }

    public static void cacheInvites(Guild guild) {
        if (guild == null || guild.getSelfMember() == null
                || !guild.getSelfMember().hasPermission(Permission.MANAGE_SERVER)) {
            return;
        }
        guild.retrieveInvites().queue(
                invites -> {
                    ConcurrentHashMap<String, Integer> snapshot = new ConcurrentHashMap<>();
                    for (Invite invite : invites) {
                        snapshot.put(invite.getCode(), invite.getUses());
                    }
                    guildInviteUses.put(guild.getId(), snapshot);
                },
                failure -> {
                }
        );
    }

    public static void resolveJoinInvite(Guild guild, Consumer<ResolvedInvite> callback) {
        if (guild == null || callback == null) {
            return;
        }
        if (guild.getSelfMember() == null || !guild.getSelfMember().hasPermission(Permission.MANAGE_SERVER)) {
            callback.accept(null);
            return;
        }

        Map<String, Integer> before = guildInviteUses.get(guild.getId());
        guild.retrieveInvites().queue(
                invites -> {
                    ResolvedInvite resolved = null;
                    ConcurrentHashMap<String, Integer> after = new ConcurrentHashMap<>();

                    for (Invite invite : invites) {
                        int uses = invite.getUses();
                        after.put(invite.getCode(), uses);

                        if (resolved != null) {
                            continue;
                        }

                        int previousUses = before != null ? before.getOrDefault(invite.getCode(), 0) : 0;
                        if (uses > previousUses) {
                            resolved = toResolved(invite);
                        }
                    }

                    guildInviteUses.put(guild.getId(), after);
                    callback.accept(resolved);
                },
                failure -> callback.accept(null)
        );
    }

    private static ResolvedInvite toResolved(Invite invite) {
        String channelId = null;
        String channelName = null;
        String channelMention = null;
        if (invite.getChannel() instanceof GuildMessageChannel messageChannel) {
            channelId = messageChannel.getId();
            channelName = messageChannel.getName();
            channelMention = messageChannel.getAsMention();
        }

        String inviterId = null;
        String inviterName = null;
        String inviterMention = null;
        if (invite.getInviter() != null) {
            inviterId = invite.getInviter().getId();
            inviterName = invite.getInviter().getName();
            inviterMention = invite.getInviter().getAsMention();
        }

        return new ResolvedInvite(
                invite.getCode(),
                channelId,
                channelName,
                channelMention,
                inviterId,
                inviterName,
                inviterMention
        );
    }

    public record ResolvedInvite(
            String code,
            String channelId,
            String channelName,
            String channelMention,
            String inviterId,
            String inviterName,
            String inviterMention
    ) {
    }
}
