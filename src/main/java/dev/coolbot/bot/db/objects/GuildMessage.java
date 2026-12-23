package dev.coolbot.bot.db.objects;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

public class GuildMessage extends DBObject {
    public static class AttachmentMeta {
        public String id;
        public String fileName;
        public String url;
        public String contentType;
        public long size;
        public int width;
        public int height;
    }

    public static class ReactionMeta {
        public String emoji;
        public int count;
        /** Up to 50 user IDs who reacted (best-effort; empty for legacy rows or if retrieval fails). */
        public List<String> reactorUserIds;
    }

    public String authorID;
    public String authorName;
    public String authorDisplayName;
    public String authorAvatarUrl;
    public String contentRaw;
    public String guildID;
    public String channelID;
    public String jumpUrl;
    public List<AttachmentMeta> attachments;
    public List<ReactionMeta> reactions;
    public List<String> pastContents;
    public long timeCreated;
    public long timeUpdated;
    public boolean deleted;
    public long deletedAt;
    public String deletedBy;

    public GuildMessage(String snowflakeID, String authorID, String contentRaw, String guildID, String channelID) {
        super(snowflakeID);
        this.authorID = authorID;
        this.contentRaw = contentRaw;
        this.guildID = guildID;
        this.channelID = channelID;
        this.attachments = new ArrayList<>();
        this.reactions = new ArrayList<>();
        this.pastContents = new ArrayList<>();
        this.timeCreated = new Date().getTime();
        this.timeUpdated = this.timeCreated;
        this.deleted = false;
    }

    public String getSnowflakeID() {
        return snowflakeID;
    }

    public String getContentRaw() {
        return contentRaw;
    }

    public void updateContentRaw(String newContent) {
        pastContents.add(contentRaw);
        this.contentRaw = newContent;
        this.timeUpdated = new Date().getTime();
    }

    public void markDeleted(String deletedBy) {
        this.deleted = true;
        this.deletedAt = new Date().getTime();
        this.deletedBy = deletedBy;
        this.timeUpdated = this.deletedAt;
    }

    public String getLatestUpdate() {
        if (pastContents.size() > 0) {
            return pastContents.get(pastContents.size() - 1);
        } else {
            return contentRaw;
        }

    }

    public String getGuildID() {
        return guildID;
    }

    public String getChannelID() {
        return channelID;
    }

    public String getAuthorID() {
        return authorID;
    }
}
