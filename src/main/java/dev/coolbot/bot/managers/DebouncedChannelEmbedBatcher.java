package dev.coolbot.bot.managers;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.exceptions.InsufficientPermissionException;
import net.dv8tion.jda.api.exceptions.MissingAccessException;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Per-guild debounced embed delivery: batches up to {@value #MAX_EMBEDS_PER_MESSAGE} embeds per destination channel,
 * flushing after {@value #DEBOUNCE_SECONDS}s of inactivity. Uses {@link Bot#scheduler}.
 */
public final class DebouncedChannelEmbedBatcher {

    static final int DEBOUNCE_SECONDS = 10;
    static final int MAX_EMBEDS_PER_MESSAGE = 10;

    private final GuildManager guildManager;
    private final ConcurrentHashMap<String, ChannelBatch> batches = new ConcurrentHashMap<>();

    public DebouncedChannelEmbedBatcher(GuildManager guildManager) {
        this.guildManager = guildManager;
    }

    /**
     * Queue one embed for delivery to {@code channelId} in this guild. Null-safe no-ops.
     */
    public void enqueue(String channelId, MessageEmbed embed) {
        if (channelId == null || channelId.isBlank() || embed == null) {
            return;
        }

        ChannelBatch batch = batches.computeIfAbsent(channelId, id -> new ChannelBatch());
        List<MessageEmbed> flushImmediately = null;

        synchronized (batch) {
            batch.embeds.add(embed);
            if (batch.embeds.size() >= MAX_EMBEDS_PER_MESSAGE) {
                cancelFlushLocked(batch);
                flushImmediately = drainLocked(batch);
            } else if (batch.flushTask == null) {
                String gid = guildManager.guild.getId();
                String cid = channelId;
                batch.flushTask = Bot.scheduler.schedule(() -> flushChannel(gid, cid), DEBOUNCE_SECONDS, TimeUnit.SECONDS);
            }
        }

        if (flushImmediately != null && !flushImmediately.isEmpty()) {
            Guild guild = resolveGuild(guildManager.guild.getId());
            if (guild != null) {
                sendEmbedsNow(guild, channelId, flushImmediately);
            }
        }
    }

    private void flushChannel(String guildId, String channelId) {
        ChannelBatch batch = batches.get(channelId);
        if (batch == null) {
            return;
        }

        List<MessageEmbed> toSend;
        synchronized (batch) {
            if (batch.embeds.isEmpty()) {
                batch.flushTask = null;
                return;
            }
            toSend = drainLocked(batch);
            batch.flushTask = null;
        }

        Guild guild = resolveGuild(guildId);
        if (guild != null) {
            sendEmbedsNow(guild, channelId, toSend);
        }
    }

    private static void cancelFlushLocked(ChannelBatch batch) {
        if (batch.flushTask != null) {
            batch.flushTask.cancel(false);
            batch.flushTask = null;
        }
    }

    private static List<MessageEmbed> drainLocked(ChannelBatch batch) {
        List<MessageEmbed> drained = new ArrayList<>(batch.embeds);
        batch.embeds.clear();
        return drained;
    }

    private static Guild resolveGuild(String guildId) {
        if (Bot.jda == null) {
            return null;
        }
        return Bot.jda.getGuildById(guildId);
    }

    /**
     * Sends immediately when no {@link GuildManager} exists (startup race). Same permission behavior as batched send.
     */
    public static void sendImmediate(Guild guild, String channelId, MessageEmbed embed) {
        if (guild == null || channelId == null || channelId.isBlank() || embed == null) {
            return;
        }
        sendEmbedsNow(guild, channelId, List.of(embed));
    }

    static void sendEmbedsNow(Guild guild, String channelId, List<MessageEmbed> embeds) {
        if (embeds == null || embeds.isEmpty()) {
            return;
        }

        TextChannel channel = guild.getTextChannelById(channelId);
        if (channel == null) {
            Log.warn(String.format("Debounced log channel %s was not found in guild %s (%s)", channelId, guild.getName(), guild.getId()));
            return;
        }

        Member selfMember = guild.getSelfMember();
        if (!selfMember.hasPermission(channel, Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND, Permission.MESSAGE_EMBED_LINKS)) {
            if (dev.coolbot.bot.utils.LogThrottle.shouldLog("debounced-perms:" + channel.getId())) {
                Log.warn(String.format("Cannot send debounced log message to #%s (%s) in guild %s (%s): missing VIEW_CHANNEL, MESSAGE_SEND, or MESSAGE_EMBED_LINKS",
                        channel.getName(), channel.getId(), guild.getName(), guild.getId()));
            }
            return;
        }

        try {
            channel.sendMessageEmbeds(embeds).queue(null, error ->
                    Log.warn(String.format("Failed to send debounced log message to #%s (%s) in guild %s (%s): %s",
                            channel.getName(), channel.getId(), guild.getName(), guild.getId(), error.getMessage())));
        } catch (MissingAccessException e) {
            Log.warn(String.format("Cannot send debounced log message to #%s (%s) in guild %s (%s): %s",
                    channel.getName(), channel.getId(), guild.getName(), guild.getId(), e.getMessage()));
        } catch (InsufficientPermissionException e) {
            Log.warn(String.format("Cannot send debounced log message to #%s (%s) in guild %s (%s): %s",
                    channel.getName(), channel.getId(), guild.getName(), guild.getId(), e.getMessage()));
        }
    }

    private static final class ChannelBatch {
        private final List<MessageEmbed> embeds = new ArrayList<>();
        private ScheduledFuture<?> flushTask;
    }
}
