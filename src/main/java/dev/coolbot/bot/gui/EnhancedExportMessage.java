package dev.coolbot.bot.gui;

import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.MessageReaction;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.emoji.EmojiUnion;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class EnhancedExportMessage {
    public String messageId;
    public String authorId;
    public String authorName;
    public String authorProfileURL;
    public String contentRaw;
    public String contentDisplay;
    public List<Attachment> attachments = new ArrayList<>();
    public List<Embed> embeds;
    public List<Reaction> reactions = new ArrayList<>();
    public String timeCreated;
    public String timeEdited;
    public boolean isPinned;
    public String channelId;
    public String channelName;
    public String guildId;
    public String guildName;
    public List<EnhancedExportMessage> threadMessages;
    public String threadId;
    public String threadName;
    public String messageType; // "DEFAULT", "REPLY", "CHAT_INPUT_COMMAND", etc.

    public EnhancedExportMessage(Message message) {
        this.messageId = message.getId();
        this.authorId = message.getAuthor().getId();
        this.authorName = message.getAuthor().getEffectiveName();
        this.authorProfileURL = message.getAuthor().getEffectiveAvatarUrl();
        this.contentRaw = message.getContentRaw();
        this.contentDisplay = message.getContentDisplay();
        
        // Attachments
        this.attachments = new ArrayList<>();
        for (Message.Attachment attachment : message.getAttachments()) {
            attachments.add(new Attachment(attachment));
        }
        
        // Embeds
        this.embeds = new ArrayList<>();
        for (MessageEmbed embed : message.getEmbeds()) {
            embeds.add(new Embed(embed));
        }
        
        // Reactions
        this.reactions = new ArrayList<>();
        for (MessageReaction reaction : message.getReactions()) {
            try {
                List<User> users = reaction.retrieveUsers().complete();
                reactions.add(new Reaction(reaction, users));
            } catch (Exception e) {
                // If we can't retrieve users, still include the reaction without user data
                reactions.add(new Reaction(reaction, new ArrayList<>()));
            }
        }
        
        // Timestamps
        this.timeCreated = message.getTimeCreated().toInstant().toString();
        try {
            this.timeEdited = message.getTimeEdited().toInstant().toString();
        } catch (NullPointerException e) {
            this.timeEdited = this.timeCreated;
        }
        
        // Message metadata
        this.isPinned = message.isPinned();
        this.channelId = message.getChannel().getId();
        this.channelName = message.getChannel().getName();
        this.guildId = message.getGuild() != null ? message.getGuild().getId() : null;
        this.guildName = message.getGuild() != null ? message.getGuild().getName() : null;
        this.messageType = message.getType().toString();
        
        // Thread information
        if (message.getStartedThread() != null) {
            this.threadId = message.getStartedThread().getId();
            this.threadName = message.getStartedThread().getName();
            
            try {
                List<Message> threadMessages = message.getStartedThread().getIterableHistory()
                        .takeAsync(5000)
                        .join();
                
                this.threadMessages = new ArrayList<>();
                for (Message threadMessage : threadMessages) {
                    this.threadMessages.add(new EnhancedExportMessage(threadMessage));
                }
            } catch (Exception e) {
                this.threadMessages = new ArrayList<>();
            }
        } else {
            this.threadId = null;
            this.threadName = null;
            this.threadMessages = new ArrayList<>();
        }
    }

    public static class Attachment {
        public String url;
        public String name;
        public String description;
        public long size;
        public String contentType;
        public boolean isSpoiler;

        public Attachment(Message.Attachment attachment) {
            this.url = attachment.getUrl();
            this.name = attachment.getFileName();
            this.description = attachment.getDescription();
            this.size = attachment.getSize();
            this.contentType = attachment.getContentType();
            this.isSpoiler = attachment.isSpoiler();
        }
    }

    public static class Embed {
        public String title;
        public String description;
        public String url;
        public String color;
        public String timestamp;
        public Map<String, String> fields;
        public String authorName;
        public String authorURL;
        public String authorIconUrl;
        public String footer;
        public String footerIconUrl;
        public String thumbnailUrl;
        public String imageUrl;

        public Embed(MessageEmbed embed) {
            this.title = embed.getTitle();
            this.description = embed.getDescription();
            this.url = embed.getUrl();
            this.color = embed.getColor() != null ? String.format("#%06x", embed.getColor().getRGB() & 0xFFFFFF) : null;
            this.timestamp = embed.getTimestamp() != null ? embed.getTimestamp().toInstant().toString() : null;
            
            this.fields = new HashMap<>();
            for (MessageEmbed.Field field : embed.getFields()) {
                this.fields.put(field.getName(), field.getValue());
            }
            
            try {
                this.authorName = embed.getAuthor().getName();
                this.authorURL = embed.getAuthor().getUrl();
                this.authorIconUrl = embed.getAuthor().getIconUrl();
            } catch (Exception e) {
                this.authorName = null;
                this.authorURL = null;
                this.authorIconUrl = null;
            }

            try {
                this.footer = embed.getFooter().getText();
                this.footerIconUrl = embed.getFooter().getIconUrl();
            } catch (Exception e) {
                this.footer = null;
                this.footerIconUrl = null;
            }
            
            this.thumbnailUrl = embed.getThumbnail() != null ? embed.getThumbnail().getUrl() : null;
            this.imageUrl = embed.getImage() != null ? embed.getImage().getUrl() : null;
        }
    }

    public static class Reaction {
        public String emojiName;
        public String emojiId;
        public boolean isCustomEmoji;
        public String emojiUrl;
        public int count;
        public List<ReactionUser> users = new ArrayList<>();

        public Reaction(MessageReaction reaction, List<User> users) {
            EmojiUnion emoji = reaction.getEmoji();
            this.emojiName = emoji.getName();
            this.emojiId = emoji.getType() == net.dv8tion.jda.api.entities.emoji.Emoji.Type.CUSTOM ? emoji.asCustom().getId() : null;
            this.isCustomEmoji = emoji.getType() == net.dv8tion.jda.api.entities.emoji.Emoji.Type.CUSTOM;
            this.emojiUrl = this.isCustomEmoji ? emoji.asCustom().getImageUrl() : null;
            this.count = reaction.getCount();
            
            for (User user : users) {
                this.users.add(new ReactionUser(user));
            }
        }

        public static class ReactionUser {
            public String userId;
            public String username;
            public String displayName;
            public String avatarUrl;
            public boolean isBot;

            public ReactionUser(User user) {
                this.userId = user.getId();
                this.username = user.getName();
                this.displayName = user.getEffectiveName();
                this.avatarUrl = user.getEffectiveAvatarUrl();
                this.isBot = user.isBot();
            }
        }
    }
}
