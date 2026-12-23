package dev.coolbot.bot.messages;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import dev.coolbot.bot.db.objects.CustomEmbed;
import dev.coolbot.bot.utils.GsonUtils;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class MessageTemplatePayloads {
    private static final Gson gson = GsonUtils.getGson();
    private static final Type LINK_BUTTON_LIST_TYPE = new TypeToken<List<MessageTemplate.LinkButton>>() {}.getType();

    private MessageTemplatePayloads() {}

    public static MessageTemplate readEmbedRequestTemplate(JsonObject body) {
        if (body == null) {
            return new MessageTemplate();
        }

        MessageTemplate template = new MessageTemplate();
        template.setContent(firstString(body, "content", "messageContent"));

        if (body.has("embed") && body.get("embed").isJsonObject()) {
            template.setEmbed(normalizeEmbed(gson.fromJson(body.get("embed"), MessageTemplate.EmbedData.class)));
        } else {
            MessageTemplate.EmbedData legacyEmbed = fromLegacyEmbedBody(body);
            if (legacyEmbed != null && !legacyEmbed.isEmpty()) {
                template.setEmbed(legacyEmbed);
            }
        }

        if (body.has("linkButtons") && body.get("linkButtons").isJsonArray()) {
            List<MessageTemplate.LinkButton> linkButtons = gson.fromJson(body.get("linkButtons"), LINK_BUTTON_LIST_TYPE);
            template.setLinkButtons(linkButtons);
        }

        return normalize(template);
    }

    public static MessageTemplate readTemplateField(JsonObject body, String templateKey, String legacyContentKey) {
        if (body == null) {
            return null;
        }

        if (body.has(templateKey) && body.get(templateKey).isJsonObject()) {
            return normalize(gson.fromJson(body.get(templateKey), MessageTemplate.class));
        }

        if (legacyContentKey != null && body.has(legacyContentKey)) {
            String content = nullableString(body.get(legacyContentKey));
            if (content != null && !content.isBlank()) {
                return MessageTemplate.fromContent(content);
            }
        }

        return null;
    }

    public static Map<String, Object> toApiPayload(CustomEmbed embed) {
        Map<String, Object> payload = new LinkedHashMap<>();
        MessageTemplate template = normalize(embed != null ? embed.toMessageTemplate() : null);

        payload.put("snowflakeID", embed != null ? embed.getSnowflakeID() : null);
        payload.put("guildID", embed != null ? embed.getGuildID() : null);
        payload.put("channelID", embed != null ? embed.getChannelID() : null);
        payload.put("messageID", embed != null ? embed.getMessageID() : null);
        payload.put("ownerID", embed != null ? embed.getOwnerID() : null);
        payload.put("owner", embed != null ? embed.getOwner() : null);
        payload.put("draft", embed != null && embed.isDraft());
        payload.put("createdAt", embed != null ? embed.getCreatedAt() : 0L);
        payload.put("lastUpdated", embed != null ? embed.getLastUpdated() : 0L);

        payload.put("content", template != null ? template.getContent() : null);
        payload.put("embed", template != null ? template.getEmbed() : null);
        payload.put("linkButtons", template != null ? template.getLinkButtons() : List.of());

        payload.put("messageContent", embed != null ? embed.getMessageContent() : null);
        payload.put("title", embed != null ? embed.getTitle() : null);
        payload.put("description", embed != null ? embed.getDescription() : null);
        payload.put("url", embed != null ? embed.getUrl() : null);
        payload.put("color", embed != null ? embed.getColor() : null);
        payload.put("timestamp", embed != null && embed.isTimestamp());
        payload.put("authorName", embed != null ? embed.getAuthorName() : null);
        payload.put("authorUrl", embed != null ? embed.getAuthorUrl() : null);
        payload.put("authorIconUrl", embed != null ? embed.getAuthorIconUrl() : null);
        payload.put("footerText", embed != null ? embed.getFooterText() : null);
        payload.put("footerIconUrl", embed != null ? embed.getFooterIconUrl() : null);
        payload.put("thumbnailUrl", embed != null ? embed.getThumbnailUrl() : null);
        payload.put("imageUrl", embed != null ? embed.getImageUrl() : null);
        payload.put("fields", embed != null && embed.getFields() != null ? embed.getFields() : List.of());

        return payload;
    }

    public static MessageTemplate normalize(MessageTemplate template) {
        MessageTemplate safeTemplate = template != null ? template : new MessageTemplate();
        if (safeTemplate.getLinkButtons() == null) {
            safeTemplate.setLinkButtons(new ArrayList<>());
        }
        safeTemplate.setEmbed(normalizeEmbed(safeTemplate.getEmbed()));
        return safeTemplate;
    }

    private static MessageTemplate.EmbedData normalizeEmbed(MessageTemplate.EmbedData embed) {
        if (embed == null) {
            return null;
        }
        if (embed.getFields() == null) {
            embed.setFields(new ArrayList<>());
        }
        return embed;
    }

    private static MessageTemplate.EmbedData fromLegacyEmbedBody(JsonObject body) {
        if (body == null) {
            return null;
        }

        boolean hasLegacyEmbedField = body.has("title") || body.has("description") || body.has("url") || body.has("color")
                || body.has("timestamp") || body.has("authorName") || body.has("authorUrl") || body.has("authorIconUrl")
                || body.has("footerText") || body.has("footerIconUrl") || body.has("thumbnailUrl") || body.has("imageUrl")
                || body.has("fields");
        if (!hasLegacyEmbedField) {
            return null;
        }

        MessageTemplate.EmbedData embed = new MessageTemplate.EmbedData()
                .setTitle(nullableString(body.get("title")))
                .setDescription(nullableString(body.get("description")))
                .setUrl(nullableString(body.get("url")))
                .setColor(nullableInteger(body.get("color")))
                .setTimestamp(nullableBoolean(body.get("timestamp")));

        if (body.has("authorName") || body.has("authorUrl") || body.has("authorIconUrl")) {
            embed.setAuthor(new MessageTemplate.AuthorData()
                    .setName(nullableString(body.get("authorName")))
                    .setUrl(nullableString(body.get("authorUrl")))
                    .setIconUrl(nullableString(body.get("authorIconUrl"))));
        }

        if (body.has("footerText") || body.has("footerIconUrl")) {
            embed.setFooter(new MessageTemplate.FooterData()
                    .setText(nullableString(body.get("footerText")))
                    .setIconUrl(nullableString(body.get("footerIconUrl"))));
        }

        embed.setThumbnailUrl(nullableString(body.get("thumbnailUrl")));
        embed.setImageUrl(nullableString(body.get("imageUrl")));

        if (body.has("fields") && body.get("fields").isJsonArray()) {
            List<MessageTemplate.EmbedField> fields = new ArrayList<>();
            for (JsonElement fieldElement : body.getAsJsonArray("fields")) {
                if (!fieldElement.isJsonObject()) {
                    continue;
                }
                JsonObject fieldObject = fieldElement.getAsJsonObject();
                fields.add(new MessageTemplate.EmbedField()
                        .setName(nullableString(fieldObject.get("name")))
                        .setValue(nullableString(fieldObject.get("value")))
                        .setInline(nullableBoolean(fieldObject.get("inline"))));
            }
            embed.setFields(fields);
        }

        return embed;
    }

    private static String firstString(JsonObject body, String... keys) {
        for (String key : keys) {
            if (body.has(key)) {
                String value = nullableString(body.get(key));
                if (value != null) {
                    return value;
                }
            }
        }
        return null;
    }

    private static String nullableString(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return null;
        }
        try {
            String value = element.getAsString();
            return value != null && !value.isBlank() ? value : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Integer nullableInteger(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return null;
        }
        try {
            return element.getAsInt();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static boolean nullableBoolean(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return false;
        }
        try {
            return element.getAsBoolean();
        } catch (Exception ignored) {
            return false;
        }
    }
}
