package dev.coolbot.bot.managers.workflow.blocks;

import dev.coolbot.bot.managers.workflow.WorkflowBlockUtils;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;
import dev.coolbot.bot.messages.MessageTemplate;
import dev.coolbot.bot.messages.MessageTemplateRenderer;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.channel.concrete.PrivateChannel;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.middleman.MessageChannel;
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
import net.dv8tion.jda.api.interactions.InteractionHook;

import java.awt.Color;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class WorkflowMessageTemplateSupport {
    private WorkflowMessageTemplateSupport() {}

    static MessageTemplate resolveMessageTemplate(
            Map<String, Object> nodeData,
            WorkflowExecutionContext context,
            boolean legacyDescriptionFallsBackToMessage
    ) {
        MessageTemplate structured = resolveStructuredMessageTemplate(nodeData, context);
        if (structured != null && !structured.isEmpty()) {
            return structured;
        }
        return resolveLegacyMessageTemplate(nodeData, context, legacyDescriptionFallsBackToMessage);
    }

    static Map<String, Object> buildPreview(MessageTemplate template) {
        Map<String, Object> preview = new HashMap<>();
        if (template == null) {
            return preview;
        }
        preview.put("message", template.getContent());
        if (template.hasEmbed() && template.getEmbed() != null) {
            Map<String, Object> embedPreview = new HashMap<>();
            embedPreview.put("title", template.getEmbed().getTitle());
            embedPreview.put("description", template.getEmbed().getDescription());
            embedPreview.put("url", template.getEmbed().getUrl());
            preview.put("embed", embedPreview);
        }
        if (template.hasLinkButtons()) {
            preview.put("linkButtons", template.getLinkButtons());
        }
        return preview;
    }

    static boolean hasMessagePayload(MessageTemplate template) {
        return template != null && (template.hasContent() || template.hasEmbed());
    }

    static boolean sendToMessageChannel(
            MessageChannel channel,
            WorkflowExecutionContext context,
            MessageTemplate template,
            List<ActionRow> extraRows,
            Map<String, Object> outputs
    ) {
        if (!hasMessagePayload(template)) {
            context.logError("Message delivery requires content or an embed");
            return false;
        }

        MessageEmbed embed = MessageTemplateRenderer.buildEmbed(template);
        List<ActionRow> rows = MessageTemplateRenderer.mergeActionRows(template, extraRows);
        String content = template != null ? template.getContent() : null;

        net.dv8tion.jda.api.requests.restaction.MessageCreateAction action;
        if (embed != null && content != null && !content.trim().isEmpty()) {
            action = channel.sendMessage(content).setEmbeds(embed);
        } else if (embed != null) {
            action = channel.sendMessageEmbeds(embed);
        } else {
            action = channel.sendMessage(content);
        }

        if (!rows.isEmpty()) {
            action.setComponents(rows);
        }
        action.queue(sentMessage -> outputs.put("message_id", sentMessage.getId()));
        return true;
    }

    static boolean sendDirectMessage(
            User user,
            WorkflowExecutionContext context,
            MessageTemplate template,
            List<ActionRow> extraRows,
            Map<String, Object> outputs
    ) {
        if (!hasMessagePayload(template)) {
            context.logError("Message delivery requires content or an embed");
            return false;
        }
        user.openPrivateChannel().queue(
                channel -> sendToPrivateChannel(channel, context, template, extraRows, outputs),
                failure -> context.logError("Failed to open DM channel: " + failure.getMessage(), failure)
        );
        return true;
    }

    static boolean sendCurrentContextMessage(
            WorkflowExecutionContext context,
            MessageTemplate template,
            List<ActionRow> extraRows,
            boolean ephemeral,
            Map<String, Object> outputs
    ) {
        GenericInteractionCreateEvent event = context.getEvent();
        if (event == null) {
            MessageChannel channel = context.getChannel();
            if (channel == null) {
                context.logError("Message delivery requires a current channel");
                return false;
            }
            if (ephemeral) {
                context.addWarning("Message delivery ignores ephemeral outside interaction workflows.");
            }
            return sendToMessageChannel(channel, context, template, extraRows, outputs);
        }

        if (event instanceof SlashCommandInteractionEvent slashEvent) {
            return sendSlashReply(context, slashEvent, template, extraRows, ephemeral);
        }
        if (event instanceof ButtonInteractionEvent buttonEvent) {
            return sendButtonReply(context, buttonEvent, template, extraRows, ephemeral);
        }
        if (event instanceof ModalInteractionEvent modalEvent) {
            return sendModalReply(context, modalEvent, template, extraRows, ephemeral);
        }

        context.logError("Unsupported interaction type for message delivery: " + event.getClass().getName());
        return false;
    }

    static void editButtonInteractionMessage(
            ButtonInteractionEvent event,
            WorkflowExecutionContext context,
            MessageTemplate template,
            List<ActionRow> extraRows
    ) {
        MessageEmbed embed = MessageTemplateRenderer.buildEmbed(template);
        List<ActionRow> rows = MessageTemplateRenderer.mergeActionRows(template, extraRows);
        String content = template != null ? template.getContent() : null;

        net.dv8tion.jda.api.requests.restaction.interactions.MessageEditCallbackAction action;
        if (embed != null && content != null && !content.trim().isEmpty()) {
            action = event.editMessage(content).setEmbeds(embed);
        } else if (embed != null) {
            action = event.editMessageEmbeds(embed);
        } else if (content != null && !content.trim().isEmpty()) {
            action = event.editMessage(content);
        } else {
            action = event.editMessage("");
        }

        if (!rows.isEmpty()) {
            action.setComponents(rows);
        } else {
            action.setComponents((List<ActionRow>) null);
        }
        action.queue();
    }

    static void editOriginalViaHook(
            InteractionHook hook,
            WorkflowExecutionContext context,
            MessageTemplate template,
            List<ActionRow> extraRows
    ) {
        if (hook == null) {
            context.logError("Message delivery could not resolve an interaction hook");
            return;
        }

        MessageEmbed embed = MessageTemplateRenderer.buildEmbed(template);
        List<ActionRow> rows = MessageTemplateRenderer.mergeActionRows(template, extraRows);
        String content = template != null ? template.getContent() : null;

        net.dv8tion.jda.api.requests.restaction.WebhookMessageEditAction<Message> action;
        if (embed != null && content != null && !content.trim().isEmpty()) {
            action = hook.editOriginal(content).setEmbeds(embed);
        } else if (embed != null) {
            action = hook.editOriginalEmbeds(embed);
        } else if (content != null && !content.trim().isEmpty()) {
            action = hook.editOriginal(content);
        } else {
            action = hook.editOriginal("");
        }
        if (!rows.isEmpty()) {
            action.setComponents(rows);
        } else {
            action.setComponents((List<ActionRow>) null);
        }
        action.queue();
    }

    private static void sendToPrivateChannel(
            PrivateChannel channel,
            WorkflowExecutionContext context,
            MessageTemplate template,
            List<ActionRow> extraRows,
            Map<String, Object> outputs
    ) {
        sendToMessageChannel(channel, context, template, extraRows, outputs);
    }

    private static boolean sendSlashReply(
            WorkflowExecutionContext context,
            SlashCommandInteractionEvent event,
            MessageTemplate template,
            List<ActionRow> extraRows,
            boolean ephemeral
    ) {
        if (!hasMessagePayload(template)) {
            context.logError("Message delivery requires content or an embed");
            return false;
        }

        if (context.isDeferredReply() && context.getHook() != null) {
            sendViaInteractionHook(context.getHook(), template, extraRows, context);
        } else if (event.isAcknowledged()) {
            sendViaInteractionHook(context.getHook() != null ? context.getHook() : event.getHook(), template, extraRows, context);
        } else {
            net.dv8tion.jda.api.requests.restaction.interactions.ReplyCallbackAction action = buildReplyAction(event, template);
            List<ActionRow> rows = MessageTemplateRenderer.mergeActionRows(template, extraRows);
            if (!rows.isEmpty()) {
                action.setComponents(rows);
            }
            action.setEphemeral(ephemeral).queue();
        }
        context.markReplySent();
        return true;
    }

    private static boolean sendButtonReply(
            WorkflowExecutionContext context,
            ButtonInteractionEvent event,
            MessageTemplate template,
            List<ActionRow> extraRows,
            boolean ephemeral
    ) {
        if (!hasMessagePayload(template)) {
            context.logError("Message delivery requires content or an embed");
            return false;
        }

        if (context.isDeferredReply() && context.getHook() != null) {
            sendViaInteractionHook(context.getHook(), template, extraRows, context);
        } else if (event.isAcknowledged()) {
            sendViaInteractionHook(context.getHook() != null ? context.getHook() : event.getHook(), template, extraRows, context);
        } else {
            net.dv8tion.jda.api.requests.restaction.interactions.ReplyCallbackAction action = buildReplyAction(event, template);
            List<ActionRow> rows = MessageTemplateRenderer.mergeActionRows(template, extraRows);
            if (!rows.isEmpty()) {
                action.setComponents(rows);
            }
            action.setEphemeral(ephemeral).queue();
        }
        context.markReplySent();
        return true;
    }

    private static boolean sendModalReply(
            WorkflowExecutionContext context,
            ModalInteractionEvent event,
            MessageTemplate template,
            List<ActionRow> extraRows,
            boolean ephemeral
    ) {
        if (!hasMessagePayload(template)) {
            context.logError("Message delivery requires content or an embed");
            return false;
        }

        if (context.isDeferredReply() && context.getHook() != null) {
            sendViaInteractionHook(context.getHook(), template, extraRows, context);
        } else if (event.isAcknowledged()) {
            sendViaInteractionHook(context.getHook() != null ? context.getHook() : event.getHook(), template, extraRows, context);
        } else {
            net.dv8tion.jda.api.requests.restaction.interactions.ReplyCallbackAction action = buildReplyAction(event, template);
            List<ActionRow> rows = MessageTemplateRenderer.mergeActionRows(template, extraRows);
            if (!rows.isEmpty()) {
                action.setComponents(rows);
            }
            action.setEphemeral(ephemeral).queue();
        }
        context.markReplySent();
        return true;
    }

    private static net.dv8tion.jda.api.requests.restaction.interactions.ReplyCallbackAction buildReplyAction(
            SlashCommandInteractionEvent event,
            MessageTemplate template
    ) {
        MessageEmbed embed = MessageTemplateRenderer.buildEmbed(template);
        String content = template != null ? template.getContent() : null;
        if (embed != null && content != null && !content.trim().isEmpty()) {
            return event.reply(content).setEmbeds(embed);
        }
        if (embed != null) {
            return event.replyEmbeds(embed);
        }
        return event.reply(content);
    }

    private static net.dv8tion.jda.api.requests.restaction.interactions.ReplyCallbackAction buildReplyAction(
            ButtonInteractionEvent event,
            MessageTemplate template
    ) {
        MessageEmbed embed = MessageTemplateRenderer.buildEmbed(template);
        String content = template != null ? template.getContent() : null;
        if (embed != null && content != null && !content.trim().isEmpty()) {
            return event.reply(content).setEmbeds(embed);
        }
        if (embed != null) {
            return event.replyEmbeds(embed);
        }
        return event.reply(content);
    }

    private static net.dv8tion.jda.api.requests.restaction.interactions.ReplyCallbackAction buildReplyAction(
            ModalInteractionEvent event,
            MessageTemplate template
    ) {
        MessageEmbed embed = MessageTemplateRenderer.buildEmbed(template);
        String content = template != null ? template.getContent() : null;
        if (embed != null && content != null && !content.trim().isEmpty()) {
            return event.reply(content).setEmbeds(embed);
        }
        if (embed != null) {
            return event.replyEmbeds(embed);
        }
        return event.reply(content);
    }

    private static void sendViaInteractionHook(
            InteractionHook hook,
            MessageTemplate template,
            List<ActionRow> extraRows,
            WorkflowExecutionContext context
    ) {
        if (hook == null) {
            context.logError("Message delivery could not resolve an interaction hook");
            return;
        }

        MessageEmbed embed = MessageTemplateRenderer.buildEmbed(template);
        List<ActionRow> rows = MessageTemplateRenderer.mergeActionRows(template, extraRows);
        String content = template != null ? template.getContent() : null;

        net.dv8tion.jda.api.requests.restaction.WebhookMessageCreateAction<Message> action;
        if (embed != null && content != null && !content.trim().isEmpty()) {
            action = hook.sendMessage(content).setEmbeds(embed);
        } else if (embed != null) {
            action = hook.sendMessageEmbeds(embed);
        } else {
            action = hook.sendMessage(content);
        }
        if (!rows.isEmpty()) {
            action.setComponents(rows);
        }
        action.queue();
    }

    private static MessageTemplate resolveStructuredMessageTemplate(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        if (nodeData == null || !nodeData.containsKey("messageTemplate")) {
            return null;
        }

        Map<String, Object> messageTemplateMap = WorkflowBlockUtils.toMap(nodeData.get("messageTemplate"));
        if (messageTemplateMap == null) {
            return null;
        }

        MessageTemplate template = new MessageTemplate();
        template.setContent(WorkflowBlockUtils.renderValue(messageTemplateMap.get("content"), context, "messageTemplate.content", null));

        Map<String, Object> embedMap = WorkflowBlockUtils.toMap(messageTemplateMap.get("embed"));
        if (embedMap != null) {
            MessageTemplate.EmbedData embed = new MessageTemplate.EmbedData()
                    .setTitle(WorkflowBlockUtils.renderValue(embedMap.get("title"), context, "messageTemplate.embed.title", null))
                    .setDescription(WorkflowBlockUtils.renderValue(embedMap.get("description"), context, "messageTemplate.embed.description", null))
                    .setUrl(WorkflowBlockUtils.renderValue(embedMap.get("url"), context, "messageTemplate.embed.url", null))
                    .setColor(parseColor(WorkflowBlockUtils.renderValue(embedMap.get("color"), context, "messageTemplate.embed.color", null), context))
                    .setTimestamp(Boolean.TRUE.equals(embedMap.get("timestamp")) || Boolean.parseBoolean(String.valueOf(embedMap.get("timestamp"))));

            Map<String, Object> authorMap = WorkflowBlockUtils.toMap(embedMap.get("author"));
            if (authorMap != null) {
                embed.setAuthor(new MessageTemplate.AuthorData()
                        .setName(WorkflowBlockUtils.renderValue(authorMap.get("name"), context, "messageTemplate.embed.author.name", null))
                        .setUrl(WorkflowBlockUtils.renderValue(authorMap.get("url"), context, "messageTemplate.embed.author.url", null))
                        .setIconUrl(WorkflowBlockUtils.renderValue(authorMap.get("iconUrl"), context, "messageTemplate.embed.author.iconUrl", null)));
            }

            Map<String, Object> footerMap = WorkflowBlockUtils.toMap(embedMap.get("footer"));
            if (footerMap != null) {
                embed.setFooter(new MessageTemplate.FooterData()
                        .setText(WorkflowBlockUtils.renderValue(footerMap.get("text"), context, "messageTemplate.embed.footer.text", null))
                        .setIconUrl(WorkflowBlockUtils.renderValue(footerMap.get("iconUrl"), context, "messageTemplate.embed.footer.iconUrl", null)));
            }

            embed.setThumbnailUrl(WorkflowBlockUtils.renderValue(embedMap.get("thumbnailUrl"), context, "messageTemplate.embed.thumbnailUrl", null));
            embed.setImageUrl(WorkflowBlockUtils.renderValue(embedMap.get("imageUrl"), context, "messageTemplate.embed.imageUrl", null));

            List<MessageTemplate.EmbedField> fields = new ArrayList<>();
            Object rawFields = embedMap.get("fields");
            if (rawFields instanceof List<?> fieldList) {
                for (Object rawField : fieldList) {
                    Map<String, Object> fieldMap = WorkflowBlockUtils.toMap(rawField);
                    if (fieldMap == null) {
                        continue;
                    }
                    fields.add(new MessageTemplate.EmbedField()
                            .setName(WorkflowBlockUtils.renderValue(fieldMap.get("name"), context, "messageTemplate.embed.fields.name", null))
                            .setValue(WorkflowBlockUtils.renderValue(fieldMap.get("value"), context, "messageTemplate.embed.fields.value", null))
                            .setInline(Boolean.TRUE.equals(fieldMap.get("inline")) || Boolean.parseBoolean(String.valueOf(fieldMap.get("inline")))));
                }
            }
            embed.setFields(fields);

            if (!embed.isEmpty()) {
                template.setEmbed(embed);
            }
        }

        List<MessageTemplate.LinkButton> linkButtons = new ArrayList<>();
        Object rawButtons = messageTemplateMap.get("linkButtons");
        if (rawButtons instanceof List<?> buttonList) {
            for (Object rawButton : buttonList) {
                Map<String, Object> buttonMap = WorkflowBlockUtils.toMap(rawButton);
                if (buttonMap == null) {
                    continue;
                }
                linkButtons.add(new MessageTemplate.LinkButton()
                        .setLabel(WorkflowBlockUtils.renderValue(buttonMap.get("label"), context, "messageTemplate.linkButtons.label", null))
                        .setUrl(WorkflowBlockUtils.renderValue(buttonMap.get("url"), context, "messageTemplate.linkButtons.url", null))
                        .setEmoji(WorkflowBlockUtils.renderValue(buttonMap.get("emoji"), context, "messageTemplate.linkButtons.emoji", null)));
            }
        }
        template.setLinkButtons(linkButtons);

        return template;
    }

    private static MessageTemplate resolveLegacyMessageTemplate(
            Map<String, Object> nodeData,
            WorkflowExecutionContext context,
            boolean legacyDescriptionFallsBackToMessage
    ) {
        String message = WorkflowBlockUtils.renderString(nodeData, "message", context, "");
        boolean useEmbed = WorkflowBlockUtils.renderBoolean(nodeData, "use_embed", context, false);

        MessageTemplate template = new MessageTemplate().setContent(message);
        if (!useEmbed) {
            return template;
        }

        EmbedBuilder builder = new EmbedBuilder();
        String title = WorkflowBlockUtils.renderString(nodeData, "embed_title", context);
        if (title != null && !title.isBlank()) {
            builder.setTitle(title, WorkflowBlockUtils.renderString(nodeData, "embed_url", context));
        }

        String description = WorkflowBlockUtils.renderString(nodeData, "embed_description", context);
        if (description != null && !description.isBlank()) {
            builder.setDescription(description);
        } else if (legacyDescriptionFallsBackToMessage && message != null && !message.isBlank()) {
            builder.setDescription(message);
        }

        String colorValue = WorkflowBlockUtils.renderString(nodeData, "embed_color", context);
        Integer color = parseColor(colorValue, context);
        if (color != null) {
            builder.setColor(new Color(color));
        }

        String footer = WorkflowBlockUtils.renderString(nodeData, "embed_footer", context);
        if (footer != null && !footer.isBlank()) {
            builder.setFooter(footer, WorkflowBlockUtils.renderString(nodeData, "embed_footer_icon_url", context));
        }

        String authorName = WorkflowBlockUtils.renderString(nodeData, "embed_author_name", context);
        if (authorName != null && !authorName.isBlank()) {
            builder.setAuthor(
                    authorName,
                    WorkflowBlockUtils.renderString(nodeData, "embed_author_url", context),
                    WorkflowBlockUtils.renderString(nodeData, "embed_author_icon_url", context)
            );
        }

        String thumbnailUrl = WorkflowBlockUtils.renderString(nodeData, "embed_thumbnail", context);
        if (isValidImageUrl(thumbnailUrl)) {
            builder.setThumbnail(thumbnailUrl.trim());
        }

        String imageUrl = WorkflowBlockUtils.renderString(nodeData, "embed_image", context);
        if (isValidImageUrl(imageUrl)) {
            builder.setImage(imageUrl.trim());
        }

        boolean timestamp = WorkflowBlockUtils.renderBoolean(nodeData, "embed_timestamp", context, false);

        List<MessageTemplate.EmbedField> fields = new ArrayList<>();
        Object rawFields = nodeData.get("embed_fields");
        if (rawFields instanceof List<?> fieldList) {
            for (Object rawField : fieldList) {
                Map<String, Object> fieldMap = WorkflowBlockUtils.toMap(rawField);
                if (fieldMap == null) {
                    continue;
                }
                fields.add(new MessageTemplate.EmbedField()
                        .setName(WorkflowBlockUtils.renderValue(fieldMap.get("name"), context, "embed_fields.name", null))
                        .setValue(WorkflowBlockUtils.renderValue(fieldMap.get("value"), context, "embed_fields.value", null))
                        .setInline(Boolean.TRUE.equals(fieldMap.get("inline")) || Boolean.parseBoolean(String.valueOf(fieldMap.get("inline")))));
            }
        }

        MessageTemplate.EmbedData embed = new MessageTemplate.EmbedData()
                .setTitle(title)
                .setDescription(description != null && !description.isBlank() ? description : (legacyDescriptionFallsBackToMessage ? message : null))
                .setUrl(WorkflowBlockUtils.renderString(nodeData, "embed_url", context))
                .setColor(color)
                .setTimestamp(timestamp)
                .setThumbnailUrl(isValidImageUrl(thumbnailUrl) ? thumbnailUrl.trim() : null)
                .setImageUrl(isValidImageUrl(imageUrl) ? imageUrl.trim() : null)
                .setFields(fields);

        if (authorName != null && !authorName.isBlank()) {
            embed.setAuthor(new MessageTemplate.AuthorData()
                    .setName(authorName)
                    .setUrl(WorkflowBlockUtils.renderString(nodeData, "embed_author_url", context))
                    .setIconUrl(WorkflowBlockUtils.renderString(nodeData, "embed_author_icon_url", context)));
        }
        if (footer != null && !footer.isBlank()) {
            embed.setFooter(new MessageTemplate.FooterData()
                    .setText(footer)
                    .setIconUrl(WorkflowBlockUtils.renderString(nodeData, "embed_footer_icon_url", context)));
        }

        template.setEmbed(embed.isEmpty() ? null : embed);
        return template;
    }

    private static Integer parseColor(String value, WorkflowExecutionContext context) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            String trimmed = value.trim();
            if (trimmed.startsWith("#")) {
                return Color.decode(trimmed).getRGB() & 0xFFFFFF;
            }
            return Integer.parseInt(trimmed);
        } catch (Exception ignored) {
            if (context != null) {
                context.addWarning("Invalid embed color in block " + context.getCurrentBlockId());
            }
            return null;
        }
    }

    private static boolean isValidImageUrl(String url) {
        if (url == null) {
            return false;
        }
        String trimmed = url.trim();
        return !trimmed.isEmpty() && (
                trimmed.startsWith("http://") ||
                trimmed.startsWith("https://") ||
                trimmed.startsWith("attachment://")
        );
    }
}

