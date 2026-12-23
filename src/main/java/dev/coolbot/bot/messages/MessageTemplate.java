package dev.coolbot.bot.messages;

import dev.coolbot.bot.utils.EmbedUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.MessageEmbed;

import java.awt.Color;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

public class MessageTemplate {
    private String content;
    private EmbedData embed;
    private List<LinkButton> linkButtons;

    public MessageTemplate() {
        this.linkButtons = new ArrayList<>();
    }

    public String getContent() {
        return content;
    }

    public MessageTemplate setContent(String content) {
        this.content = content;
        return this;
    }

    public EmbedData getEmbed() {
        return embed;
    }

    public MessageTemplate setEmbed(EmbedData embed) {
        this.embed = embed;
        return this;
    }

    public List<LinkButton> getLinkButtons() {
        return linkButtons;
    }

    public MessageTemplate setLinkButtons(List<LinkButton> linkButtons) {
        this.linkButtons = linkButtons != null ? linkButtons : new ArrayList<>();
        return this;
    }

    public boolean hasContent() {
        return content != null && !content.isBlank();
    }

    public boolean hasEmbed() {
        return embed != null && !embed.isEmpty();
    }

    public boolean hasLinkButtons() {
        return linkButtons != null && linkButtons.stream().anyMatch(LinkButton::isValid);
    }

    public boolean isEmpty() {
        return !hasContent() && !hasEmbed() && !hasLinkButtons();
    }

    public static MessageTemplate fromContent(String content) {
        return new MessageTemplate().setContent(content);
    }

    public static class EmbedData {
        private String title;
        private String description;
        private String url;
        private Integer color;
        private boolean timestamp;
        private AuthorData author;
        private FooterData footer;
        private String thumbnailUrl;
        private String imageUrl;
        private List<EmbedField> fields;

        public EmbedData() {
            this.fields = new ArrayList<>();
        }

        public String getTitle() {
            return title;
        }

        public EmbedData setTitle(String title) {
            this.title = title;
            return this;
        }

        public String getDescription() {
            return description;
        }

        public EmbedData setDescription(String description) {
            this.description = description;
            return this;
        }

        public String getUrl() {
            return url;
        }

        public EmbedData setUrl(String url) {
            this.url = url;
            return this;
        }

        public Integer getColor() {
            return color;
        }

        public EmbedData setColor(Integer color) {
            this.color = color;
            return this;
        }

        public boolean isTimestamp() {
            return timestamp;
        }

        public EmbedData setTimestamp(boolean timestamp) {
            this.timestamp = timestamp;
            return this;
        }

        public AuthorData getAuthor() {
            return author;
        }

        public EmbedData setAuthor(AuthorData author) {
            this.author = author;
            return this;
        }

        public FooterData getFooter() {
            return footer;
        }

        public EmbedData setFooter(FooterData footer) {
            this.footer = footer;
            return this;
        }

        public String getThumbnailUrl() {
            return thumbnailUrl;
        }

        public EmbedData setThumbnailUrl(String thumbnailUrl) {
            this.thumbnailUrl = thumbnailUrl;
            return this;
        }

        public String getImageUrl() {
            return imageUrl;
        }

        public EmbedData setImageUrl(String imageUrl) {
            this.imageUrl = imageUrl;
            return this;
        }

        public List<EmbedField> getFields() {
            return fields;
        }

        public EmbedData setFields(List<EmbedField> fields) {
            this.fields = fields != null ? fields : new ArrayList<>();
            return this;
        }

        public boolean isEmpty() {
            boolean hasFields = fields != null && fields.stream().anyMatch(EmbedField::isValid);
            return (title == null || title.isBlank())
                    && (description == null || description.isBlank())
                    && (url == null || url.isBlank())
                    && color == null
                    && !timestamp
                    && (author == null || author.isEmpty())
                    && (footer == null || footer.isEmpty())
                    && (thumbnailUrl == null || thumbnailUrl.isBlank())
                    && (imageUrl == null || imageUrl.isBlank())
                    && !hasFields;
        }

        public MessageEmbed toMessageEmbed() {
            EmbedBuilder eb = EmbedUtils.getBuilder();
            if (title != null && !title.isBlank()) {
                eb.setTitle(title, url != null && !url.isBlank() ? url : null);
            }
            if (description != null && !description.isBlank()) {
                eb.setDescription(description);
            }
            if (color != null) {
                eb.setColor(new Color(color));
            }
            if (author != null && !author.isEmpty()) {
                eb.setAuthor(
                        author.getName(),
                        author.getUrl() != null && !author.getUrl().isBlank() ? author.getUrl() : null,
                        author.getIconUrl() != null && !author.getIconUrl().isBlank() ? author.getIconUrl() : null
                );
            }
            if (footer != null && !footer.isEmpty()) {
                eb.setFooter(
                        footer.getText(),
                        footer.getIconUrl() != null && !footer.getIconUrl().isBlank() ? footer.getIconUrl() : null
                );
            }
            if (timestamp) {
                eb.setTimestamp(ZonedDateTime.now());
            }
            if (thumbnailUrl != null && !thumbnailUrl.isBlank()) {
                eb.setThumbnail(thumbnailUrl);
            }
            if (imageUrl != null && !imageUrl.isBlank()) {
                eb.setImage(imageUrl);
            }
            if (fields != null) {
                for (EmbedField field : fields) {
                    if (field != null && field.isValid()) {
                        eb.addField(field.getName(), field.getValue(), field.isInline());
                    }
                }
            }
            return eb.build();
        }
    }

    public static class AuthorData {
        private String name;
        private String url;
        private String iconUrl;

        public String getName() {
            return name;
        }

        public AuthorData setName(String name) {
            this.name = name;
            return this;
        }

        public String getUrl() {
            return url;
        }

        public AuthorData setUrl(String url) {
            this.url = url;
            return this;
        }

        public String getIconUrl() {
            return iconUrl;
        }

        public AuthorData setIconUrl(String iconUrl) {
            this.iconUrl = iconUrl;
            return this;
        }

        public boolean isEmpty() {
            return name == null || name.isBlank();
        }
    }

    public static class FooterData {
        private String text;
        private String iconUrl;

        public String getText() {
            return text;
        }

        public FooterData setText(String text) {
            this.text = text;
            return this;
        }

        public String getIconUrl() {
            return iconUrl;
        }

        public FooterData setIconUrl(String iconUrl) {
            this.iconUrl = iconUrl;
            return this;
        }

        public boolean isEmpty() {
            return text == null || text.isBlank();
        }
    }

    public static class EmbedField {
        private String name;
        private String value;
        private boolean inline;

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

        public boolean isValid() {
            return name != null && !name.isBlank() && value != null && !value.isBlank();
        }
    }

    public static class LinkButton {
        private String label;
        private String url;
        private String emoji;

        public String getLabel() {
            return label;
        }

        public LinkButton setLabel(String label) {
            this.label = label;
            return this;
        }

        public String getUrl() {
            return url;
        }

        public LinkButton setUrl(String url) {
            this.url = url;
            return this;
        }

        public String getEmoji() {
            return emoji;
        }

        public LinkButton setEmoji(String emoji) {
            this.emoji = emoji;
            return this;
        }

        public boolean isValid() {
            return label != null && !label.isBlank() && url != null && !url.isBlank();
        }
    }
}