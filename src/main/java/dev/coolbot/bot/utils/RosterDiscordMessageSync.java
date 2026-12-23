package dev.coolbot.bot.utils;

import dev.coolbot.bot.db.objects.Roster;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.channel.concrete.NewsChannel;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.channel.concrete.ThreadChannel;

import java.util.function.Consumer;

/**
 * Keeps posted roster Components V2 messages in Discord in sync with roster DB state.
 * Shared by REST v2 and dashboard WebSocket mutations.
 */
public final class RosterDiscordMessageSync {

    private RosterDiscordMessageSync() {
    }

    /**
     * Edits the linked Discord message for a roster (fire-and-forget). No-op if draft or unlinked.
     */
    public static void updateDiscordMessageAsync(Roster roster, Guild guild) {
        if (roster == null || guild == null || roster.isDraft()) {
            return;
        }
        String messageId = roster.getMessageID();
        String channelId = roster.getChannelID();
        if (messageId == null || messageId.isBlank() || channelId == null || channelId.isBlank()) {
            return;
        }

        retrieveMessage(guild, channelId, messageId,
                message -> message.editMessage("").useComponentsV2().setComponents(roster.asContainer()).queue(
                        ok -> {
                        },
                        Log::logStackTrace
                ),
                Log::logStackTrace
        );
    }

    /**
     * Deletes the linked Discord message for a roster (fire-and-forget). No-op if unlinked.
     */
    public static void deleteDiscordMessageAsync(Roster roster, Guild guild) {
        if (roster == null || guild == null) {
            return;
        }
        String messageId = roster.getMessageID();
        String channelId = roster.getChannelID();
        if (messageId == null || messageId.isBlank() || channelId == null || channelId.isBlank()) {
            return;
        }

        retrieveMessage(guild, channelId, messageId,
                message -> message.delete().queue(
                        ok -> {
                        },
                        Log::logStackTrace
                ),
                Log::logStackTrace
        );
    }

    private static void retrieveMessage(
            Guild guild,
            String channelId,
            String messageId,
            Consumer<Message> onMessage,
            Consumer<Throwable> onFinalFailure
    ) {
        TextChannel text = guild.getTextChannelById(channelId);
        if (text != null) {
            text.retrieveMessageById(messageId).queue(
                    onMessage,
                    err -> retrieveFromThreadThenNews(guild, channelId, messageId, onMessage, onFinalFailure)
            );
            return;
        }
        retrieveFromThreadThenNews(guild, channelId, messageId, onMessage, onFinalFailure);
    }

    private static void retrieveFromThreadThenNews(
            Guild guild,
            String channelId,
            String messageId,
            Consumer<Message> onMessage,
            Consumer<Throwable> onFinalFailure
    ) {
        ThreadChannel thread = guild.getThreadChannelById(channelId);
        if (thread != null) {
            thread.retrieveMessageById(messageId).queue(
                    onMessage,
                    err -> retrieveFromNews(guild, channelId, messageId, onMessage, onFinalFailure)
            );
            return;
        }
        retrieveFromNews(guild, channelId, messageId, onMessage, onFinalFailure);
    }

    private static void retrieveFromNews(
            Guild guild,
            String channelId,
            String messageId,
            Consumer<Message> onMessage,
            Consumer<Throwable> onFinalFailure
    ) {
        NewsChannel news = guild.getNewsChannelById(channelId);
        if (news != null) {
            news.retrieveMessageById(messageId).queue(onMessage, onFinalFailure);
        } else if (onFinalFailure != null) {
            onFinalFailure.accept(new IllegalStateException("No text/thread/news channel for id " + channelId));
        }
    }
}
