package dev.coolbot.bot.messages;

import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.emoji.Emoji;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class MessageTemplateRenderer {
    private MessageTemplateRenderer() {}

    public static MessageEmbed buildEmbed(MessageTemplate template) {
        if (template == null || !template.hasEmbed()) {
            return null;
        }
        return template.getEmbed().toMessageEmbed();
    }

    public static List<ActionRow> buildLinkButtonRows(MessageTemplate template) {
        if (template == null || template.getLinkButtons() == null || template.getLinkButtons().isEmpty()) {
            return List.of();
        }

        List<Button> buttons = new ArrayList<>();
        for (MessageTemplate.LinkButton linkButton : template.getLinkButtons()) {
            if (linkButton == null || !linkButton.isValid()) {
                continue;
            }
            Button button = Button.link(linkButton.getUrl(), linkButton.getLabel());
            String emoji = linkButton.getEmoji();
            if (emoji != null && !emoji.isBlank()) {
                try {
                    button = button.withEmoji(Emoji.fromUnicode(emoji));
                } catch (Exception ignored) {
                    try {
                        button = button.withEmoji(Emoji.fromFormatted(emoji));
                    } catch (Exception ignoredAgain) {
                        // Ignore invalid emojis and still render the link button.
                    }
                }
            }
            buttons.add(button);
        }

        if (buttons.isEmpty()) {
            return List.of();
        }
        return List.of(ActionRow.of(buttons.subList(0, Math.min(5, buttons.size()))));
    }

    public static List<ActionRow> mergeActionRows(MessageTemplate template, List<ActionRow> extraRows) {
        List<ActionRow> rows = new ArrayList<>(buildLinkButtonRows(template));
        if (extraRows != null && !extraRows.isEmpty()) {
            rows.addAll(extraRows);
        }
        return rows.isEmpty() ? Collections.emptyList() : rows;
    }
}