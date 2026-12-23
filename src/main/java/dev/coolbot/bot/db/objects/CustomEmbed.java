package dev.coolbot.bot.db.objects;

import dev.coolbot.bot.api.v1.dataobject.APIMember;
import dev.coolbot.bot.messages.MessageTemplate;
import dev.coolbot.bot.messages.MessageTemplateRenderer;
import net.dv8tion.jda.api.entities.MessageEmbed;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class CustomEmbed extends DBObject {
    private String guildID;
    private String channelID;
    private String messageID;
    private String ownerID;
    private APIMember owner;

    // Message content (text above embed)
    private String messageContent;

    // Basic embed fields
    private String title;
    private String description;
    private String url; // Title URL
    private Integer color; // Stored as integer (0-0xFFFFFF)
    private boolean timestamp;

    // Author fields
    private String authorName;
    private String authorUrl;
    private String authorIconUrl;

    // Footer fields
    private String footerText;
    private String footerIconUrl;

    // Image fields
    private String thumbnailUrl;
    private String imageUrl;

    // Fields list
    private List<EmbedField> fields;

    // Shared message-template link buttons
    private List<MessageTemplate.LinkButton> linkButtons;

    // State
    private boolean draft;
    private long createdAt;
    private long lastUpdated; // Shadows DBObject's transient field for serialization

    public CustomEmbed(String guildID, String ownerID, APIMember owner) {
        super(UUID.randomUUID().toString().substring(0, 16).replaceAll("-", ""));
        this.guildID = guildID;
        this.ownerID = ownerID;
        this.owner = owner;
        this.fields = new ArrayList<>();
        this.linkButtons = new ArrayList<>();
        this.draft = true;
        this.createdAt = System.currentTimeMillis();
        this.lastUpdated = 0;
        this.timestamp = false;
        this.color = null;
    }

    public MessageEmbed asEmbed() {
        return MessageTemplateRenderer.buildEmbed(toMessageTemplate());
    }

    public boolean isEmpty() {
        return toMessageTemplate().isEmpty();
    }

    public MessageTemplate toMessageTemplate() {
        MessageTemplate template = new MessageTemplate()
                .setContent(messageContent)
                .setLinkButtons(linkButtons != null ? new ArrayList<>(linkButtons) : new ArrayList<>());

        MessageTemplate.EmbedData embedData = new MessageTemplate.EmbedData()
                .setTitle(title)
                .setDescription(description)
                .setUrl(url)
                .setColor(color)
                .setTimestamp(timestamp)
                .setThumbnailUrl(thumbnailUrl)
                .setImageUrl(imageUrl);

        if (authorName != null || authorUrl != null || authorIconUrl != null) {
            embedData.setAuthor(new MessageTemplate.AuthorData()
                    .setName(authorName)
                    .setUrl(authorUrl)
                    .setIconUrl(authorIconUrl));
        }

        if (footerText != null || footerIconUrl != null) {
            embedData.setFooter(new MessageTemplate.FooterData()
                    .setText(footerText)
                    .setIconUrl(footerIconUrl));
        }

        List<MessageTemplate.EmbedField> mappedFields = new ArrayList<>();
        if (fields != null) {
            for (EmbedField field : fields) {
                if (field == null) {
                    continue;
                }
                mappedFields.add(new MessageTemplate.EmbedField()
                        .setName(field.getName())
                        .setValue(field.getValue())
                        .setInline(field.isInline()));
            }
        }
        embedData.setFields(mappedFields);

        if (!embedData.isEmpty()) {
            template.setEmbed(embedData);
        }
        return template;
    }

    public CustomEmbed applyMessageTemplate(MessageTemplate template) {
        MessageTemplate safeTemplate = template != null ? template : new MessageTemplate();
        this.messageContent = safeTemplate.getContent();
        this.linkButtons = safeTemplate.getLinkButtons() != null ? new ArrayList<>(safeTemplate.getLinkButtons()) : new ArrayList<>();

        MessageTemplate.EmbedData embedData = safeTemplate.getEmbed();
        if (embedData == null || embedData.isEmpty()) {
            this.title = null;
            this.description = null;
            this.url = null;
            this.color = null;
            this.timestamp = false;
            this.authorName = null;
            this.authorUrl = null;
            this.authorIconUrl = null;
            this.footerText = null;
            this.footerIconUrl = null;
            this.thumbnailUrl = null;
            this.imageUrl = null;
            this.fields = new ArrayList<>();
            return this;
        }

        this.title = embedData.getTitle();
        this.description = embedData.getDescription();
        this.url = embedData.getUrl();
        this.color = embedData.getColor();
        this.timestamp = embedData.isTimestamp();
        this.authorName = embedData.getAuthor() != null ? embedData.getAuthor().getName() : null;
        this.authorUrl = embedData.getAuthor() != null ? embedData.getAuthor().getUrl() : null;
        this.authorIconUrl = embedData.getAuthor() != null ? embedData.getAuthor().getIconUrl() : null;
        this.footerText = embedData.getFooter() != null ? embedData.getFooter().getText() : null;
        this.footerIconUrl = embedData.getFooter() != null ? embedData.getFooter().getIconUrl() : null;
        this.thumbnailUrl = embedData.getThumbnailUrl();
        this.imageUrl = embedData.getImageUrl();

        List<EmbedField> mappedFields = new ArrayList<>();
        if (embedData.getFields() != null) {
            for (MessageTemplate.EmbedField field : embedData.getFields()) {
                if (field == null) {
                    continue;
                }
                mappedFields.add(new EmbedField(field.getName(), field.getValue(), field.isInline()));
            }
        }
        this.fields = mappedFields;
        return this;
    }

    public String getGuildID() {
        return guildID;
    }

    public CustomEmbed setGuildID(String guildID) {
        this.guildID = guildID;
        return this;
    }

    public String getChannelID() {
        return channelID;
    }

    public CustomEmbed setChannelID(String channelID) {
        this.channelID = channelID;
        return this;
    }

    public String getMessageID() {
        return messageID;
    }

    public CustomEmbed setMessageID(String messageID) {
        this.messageID = messageID;
        return this;
    }

    public String getMessageContent() {
        return messageContent;
    }

    public CustomEmbed setMessageContent(String messageContent) {
        this.messageContent = messageContent;
        return this;
    }

    public String getOwnerID() {
        return ownerID;
    }

    public CustomEmbed setOwnerID(String ownerID) {
        this.ownerID = ownerID;
        return this;
    }

    public APIMember getOwner() {
        return owner;
    }

    public CustomEmbed setOwner(APIMember owner) {
        this.owner = owner;
        return this;
    }

    public String getTitle() {
        return title;
    }

    public CustomEmbed setTitle(String title) {
        this.title = title;
        return this;
    }

    public String getDescription() {
        return description;
    }

    public CustomEmbed setDescription(String description) {
        this.description = description;
        return this;
    }

    public String getUrl() {
        return url;
    }

    public CustomEmbed setUrl(String url) {
        this.url = url;
        return this;
    }

    public Integer getColor() {
        return color;
    }

    public CustomEmbed setColor(Integer color) {
        this.color = color;
        return this;
    }

    public boolean isTimestamp() {
        return timestamp;
    }

    public CustomEmbed setTimestamp(boolean timestamp) {
        this.timestamp = timestamp;
        return this;
    }

    public String getAuthorName() {
        return authorName;
    }

    public CustomEmbed setAuthorName(String authorName) {
        this.authorName = authorName;
        return this;
    }

    public String getAuthorUrl() {
        return authorUrl;
    }

    public CustomEmbed setAuthorUrl(String authorUrl) {
        this.authorUrl = authorUrl;
        return this;
    }

    public String getAuthorIconUrl() {
        return authorIconUrl;
    }

    public CustomEmbed setAuthorIconUrl(String authorIconUrl) {
        this.authorIconUrl = authorIconUrl;
        return this;
    }

    public String getFooterText() {
        return footerText;
    }

    public CustomEmbed setFooterText(String footerText) {
        this.footerText = footerText;
        return this;
    }

    public String getFooterIconUrl() {
        return footerIconUrl;
    }

    public CustomEmbed setFooterIconUrl(String footerIconUrl) {
        this.footerIconUrl = footerIconUrl;
        return this;
    }

    public String getThumbnailUrl() {
        return thumbnailUrl;
    }

    public CustomEmbed setThumbnailUrl(String thumbnailUrl) {
        this.thumbnailUrl = thumbnailUrl;
        return this;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public CustomEmbed setImageUrl(String imageUrl) {
        this.imageUrl = imageUrl;
        return this;
    }

    public List<EmbedField> getFields() {
        return fields;
    }

    public CustomEmbed setFields(List<EmbedField> fields) {
        this.fields = fields;
        return this;
    }

    public List<MessageTemplate.LinkButton> getLinkButtons() {
        return linkButtons;
    }

    public CustomEmbed setLinkButtons(List<MessageTemplate.LinkButton> linkButtons) {
        this.linkButtons = linkButtons;
        return this;
    }

    public boolean isDraft() {
        return draft;
    }

    public CustomEmbed setDraft(boolean draft) {
        this.draft = draft;
        return this;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public CustomEmbed setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
        return this;
    }

    public long getLastUpdated() {
        return lastUpdated;
    }

    public void setLastUpdated(long lastUpdated) {
        this.lastUpdated = lastUpdated;
    }

    public static class EmbedField {
        private String name;
        private String value;
        private boolean inline;

        public EmbedField() {
            this.inline = false;
        }

        public EmbedField(String name, String value, boolean inline) {
            this.name = name;
            this.value = value;
            this.inline = inline;
        }

        public String getName() {
            return name;
        }

        public EmbedField setName(String name) {
            this.name = name;
            return this;
        }

        public String getValue() {
            return value;
        }

        public EmbedField setValue(String value) {
            this.value = value;
            return this;
        }

        public boolean isInline() {
            return inline;
        }

        public EmbedField setInline(boolean inline) {
            this.inline = inline;
            return this;
        }
    }
}