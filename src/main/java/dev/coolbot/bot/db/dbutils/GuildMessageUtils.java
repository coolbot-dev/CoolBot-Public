package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Sorts;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.GuildMessage;
import dev.coolbot.bot.utils.GsonUtils;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageReaction;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import org.bson.conversions.Bson;
import org.bson.Document;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import static com.mongodb.client.model.Filters.eq;
import static dev.coolbot.bot.db.dbutils.DBUtils.updateObjInDB;

public class GuildMessageUtils {

    public static void addGuildMessageToDB(GuildMessage guildMessage) {
        updateObjInDB(guildMessage, false);
    }

    public static GuildMessage findGuildMessageByID(String messageID) {
        MongoCollection<Document> guildmessages = Bot.database.getCollection("guildmessages");
        Document doc = guildmessages.find(eq("snowflakeID", messageID)).first();

        if (doc == null) {
            throw new NullPointerException("Object does not exist!");
        }

        return (GsonUtils.getGson()).fromJson(doc.toJson(), GuildMessage.class);
    }

    public static Optional<GuildMessage> findGuildMessageByIDOptional(String messageID) {
        MongoCollection<Document> guildmessages = Bot.database.getCollection("guildmessages");
        Document doc = guildmessages.find(eq("snowflakeID", messageID)).first();
        if (doc == null) {
            return Optional.empty();
        }
        return Optional.of((GsonUtils.getGson()).fromJson(doc.toJson(), GuildMessage.class));
    }


    public static void updateGuildMessageContent(String messageID, String newContent) {
        MongoCollection<Document> guildmessages = Bot.database.getCollection("guildmessages");
        GuildMessage guildMessage = findGuildMessageByID(messageID);
        guildMessage.updateContentRaw(newContent);
        updateObjInDB(guildMessage, false);
    }

    public static boolean isGuildMessageInDB(String guildMessageID) {
        MongoCollection<Document> guildmessages = Bot.database.getCollection("guildmessages");
        Document doc = guildmessages.find(eq("snowflakeID", guildMessageID)).first();
        return doc != null;
    }

    public static void markGuildMessageDeleted(String messageID, String deletedBy) {
        findGuildMessageByIDOptional(messageID).ifPresent(guildMessage -> {
            guildMessage.markDeleted(deletedBy);
            updateObjInDB(guildMessage, false);
        });
    }

    public static List<GuildMessage> listByGuild(String guildId, int limit) {
        return listByGuild(guildId, limit, null, null, null, null, null, null);
    }

    public static List<GuildMessage> listByGuild(
            String guildId,
            int limit,
            String authorUserId,
            String channelId,
            Boolean deleted,
            String search,
            Long before,
            Long after
    ) {
        MongoCollection<Document> guildmessages = Bot.database.getCollection("guildmessages");
        int safeLimit = Math.max(1, Math.min(500, limit));
        List<Bson> filters = new ArrayList<>();
        filters.add(Filters.eq("guildID", guildId));
        if (authorUserId != null && !authorUserId.isBlank()) {
            filters.add(Filters.eq("authorID", authorUserId));
        }
        if (channelId != null && !channelId.isBlank()) {
            filters.add(Filters.eq("channelID", channelId));
        }
        if (deleted != null) {
            filters.add(Filters.eq("deleted", deleted));
        }
        if (search != null && !search.isBlank()) {
            filters.add(Filters.regex("contentRaw", Pattern.compile(Pattern.quote(search), Pattern.CASE_INSENSITIVE)));
        }
        if (before != null) {
            filters.add(Filters.lte("timeCreated", before));
        }
        if (after != null) {
            filters.add(Filters.gte("timeCreated", after));
        }
        List<GuildMessage> rows = new ArrayList<>();
        Bson query = filters.size() == 1 ? filters.get(0) : Filters.and(filters);
        for (Document doc : guildmessages.find(query).sort(Sorts.descending("timeCreated")).limit(safeLimit)) {
            rows.add((GsonUtils.getGson()).fromJson(doc.toJson(), GuildMessage.class));
        }
        return rows;
    }

    public static void upsertFromDiscordMessage(Message message, Member member) {
        if (message == null || !message.isFromGuild()) {
            return;
        }
        GuildMessage row = findGuildMessageByIDOptional(message.getId()).orElseGet(() ->
                new GuildMessage(
                        message.getId(),
                        message.getAuthor().getId(),
                        message.getContentRaw(),
                        message.getGuild().getId(),
                        message.getChannel().getId()
                ));
        row.authorID = message.getAuthor().getId();
        row.contentRaw = message.getContentRaw();
        row.guildID = message.getGuild().getId();
        row.channelID = message.getChannel().getId();
        row.jumpUrl = message.getJumpUrl();
        row.authorName = message.getAuthor().getName();
        if (member != null) {
            row.authorDisplayName = member.getEffectiveName();
            row.authorAvatarUrl = member.getEffectiveAvatarUrl();
        } else {
            row.authorDisplayName = message.getAuthor().getName();
            row.authorAvatarUrl = message.getAuthor().getEffectiveAvatarUrl();
        }
        row.attachments = new ArrayList<>();
        for (Message.Attachment attachment : message.getAttachments()) {
            GuildMessage.AttachmentMeta meta = new GuildMessage.AttachmentMeta();
            meta.id = attachment.getId();
            meta.fileName = attachment.getFileName();
            meta.url = attachment.getUrl();
            meta.contentType = attachment.getContentType();
            meta.size = attachment.getSize();
            meta.width = attachment.getWidth();
            meta.height = attachment.getHeight();
            row.attachments.add(meta);
        }
        row.reactions = new ArrayList<>();
        for (MessageReaction reaction : message.getReactions()) {
            GuildMessage.ReactionMeta meta = new GuildMessage.ReactionMeta();
            meta.emoji = reaction.getEmoji().getFormatted();
            meta.count = reaction.getCount();
            meta.reactorUserIds = new ArrayList<>();
            int cap = Math.min(50, Math.max(0, reaction.getCount()));
            if (cap > 0) {
                try {
                    List<User> users = reaction.retrieveUsers().takeAsync(cap).join();
                    if (users != null) {
                        for (User u : users) {
                            meta.reactorUserIds.add(u.getId());
                        }
                    }
                } catch (Exception ignored) {
                }
            }
            row.reactions.add(meta);
        }
        row.timeUpdated = System.currentTimeMillis();
        updateObjInDB(row, false);
    }

    public static void backfillRecentMessagesForGuild(Guild guild, int maxPerChannel) {
        if (guild == null || maxPerChannel <= 0) {
            return;
        }
        int batchSize = 100;
        int channelCap = Math.min(maxPerChannel, 1000);
        for (TextChannel channel : guild.getTextChannels()) {
            try {
                String beforeId = null;
                int fetched = 0;
                while (fetched < channelCap) {
                    int requestCount = Math.min(batchSize, channelCap - fetched);
                    List<Message> messages;
                    if (beforeId == null) {
                        messages = channel.getHistory().retrievePast(requestCount).complete();
                    } else {
                        messages = channel.getHistoryBefore(beforeId, requestCount).complete().getRetrievedHistory();
                    }
                    if (messages == null || messages.isEmpty()) {
                        break;
                    }
                    for (Message message : messages) {
                        if (message.getAuthor().isBot() || !message.isFromGuild()) {
                            continue;
                        }
                        upsertFromDiscordMessage(message, message.getMember());
                    }
                    fetched += messages.size();
                    beforeId = messages.get(messages.size() - 1).getId();
                    if (messages.size() < requestCount) {
                        break;
                    }
                }
            } catch (Exception ignored) {
                // Background best-effort enrichment should not block startup.
            }
        }
    }


}
