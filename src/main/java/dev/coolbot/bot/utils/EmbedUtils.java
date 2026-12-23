package dev.coolbot.bot.utils;

import com.jagrosh.jdautilities.menu.ButtonEmbedPaginator;
import dev.coolbot.bot.Bot;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.entities.EmbedType;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.MessageEmbed.AuthorInfo;
import net.dv8tion.jda.api.entities.MessageEmbed.Footer;
import net.dv8tion.jda.api.entities.MessageEmbed.Thumbnail;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.internal.components.buttons.ButtonImpl;

import java.awt.*;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Utility class for working with embeds.
 */
public class EmbedUtils {

    /**
     * Returns a ButtonEmbedPaginator.Builder object.
     * The builder is used to create a ButtonEmbedPaginator object with specified settings.
     *
     * @return the ButtonEmbedPaginator.Builder object
     */
    public static ButtonEmbedPaginator.Builder getBPbuilder() {
        return new ButtonEmbedPaginator.Builder()
                .setText("")
                .setFinalAction(e -> {
                    e.delete().queue();
                })
                .waitOnSinglePage(false)
                .setEventWaiter(Bot.waiter)
                .setTimeout(2, TimeUnit.MINUTES);
    }

    /**
     * Returns an EmbedBuilder object created from the given MessageEmbed object.
     *
     * @param embed the MessageEmbed object to create the EmbedBuilder from
     * @return the created EmbedBuilder object
     */
    public static EmbedBuilder getBuilderFromEmbed(MessageEmbed embed) {

        EmbedBuilder embedBuilder = EmbedUtils.getBuilder();
        embedBuilder.setUrl(embed.getUrl());
        embedBuilder.setTitle(embed.getTitle());
        embedBuilder.setDescription(embed.getDescription());
        embedBuilder.setTimestamp(embed.getTimestamp());
        embedBuilder.setColor(embed.getColor());
        embed.getFields().forEach(embedBuilder::addField);
        Thumbnail thumbnail = embed.getThumbnail();
        if (thumbnail != null) {
            embedBuilder.setThumbnail(thumbnail.getUrl());
        }
        AuthorInfo author = embed.getAuthor();
        if (author != null) {
            embedBuilder.setAuthor(author.getName(), author.getUrl(), author.getIconUrl());
        }
        Footer footer = embed.getFooter();
        if (footer != null) {
            embedBuilder.setFooter(footer.getText(), footer.getIconUrl());
        }
        return embedBuilder;
    }

    /**
     * Generates and returns an EmbedBuilder object based on the given Message.
     *
     * @param message the Message to generate the EmbedBuilder from
     * @return the generated EmbedBuilder object
     */
    public static EmbedBuilder getEmbedBuilderFromMessage(Message message) {

        String mainImageURL = null;
        StringBuilder descriptionBuilder = new StringBuilder();
        for (MessageEmbed embedFromMessage : message.getEmbeds()) {
            boolean isRightType = embedFromMessage.getType().equals(EmbedType.RICH) || embedFromMessage.getType().equals(EmbedType.LINK);
            if (isRightType) {
                EmbedBuilder messageEmbedBuilder = getBuilderFromEmbed(embedFromMessage);
                String title = embedFromMessage.getTitle();
                String description = embedFromMessage.getDescription();
                if (embedFromMessage.getImage() != null) {
                    mainImageURL = embedFromMessage.getUrl();
                }
                descriptionBuilder.append("== BEGIN EMBED CONTENT ==\n");
                descriptionBuilder.append("# ").append(title).append("\n");
                descriptionBuilder.append(description).append("\n=== END EMBED CONTENT ===");

            }
        }


        String content = message.getContentRaw();

        List<Message.Attachment> attachments = message.getAttachments();

        descriptionBuilder.append(content);


        for (Message.Attachment attachment : attachments) {
            if (attachment.isImage() && mainImageURL == null) {
                mainImageURL = attachment.getUrl();
            } else {
                descriptionBuilder.append("[").append(attachment.getUrl().substring(attachment.getUrl().lastIndexOf("/") + 1)).append("](").append(attachment.getUrl()).append(")");
            }
        }

        Member member = message.getMember();

        EmbedBuilder embedBuilder = EmbedUtils.getBuilder();
        if (mainImageURL != null) {
            embedBuilder.setImage(mainImageURL);
        }
        embedBuilder.setDescription(descriptionBuilder.toString().trim());
        embedBuilder.setTimestamp(message.getTimeCreated());
        embedBuilder.setAuthor(member.getEffectiveName(), null, member.getEffectiveAvatarUrl());

        return embedBuilder;
    }

    /**
     * Returns an EmbedBuilder object with default settings.
     * The returned EmbedBuilder object has a timestamp set to the current time,
     * and a color set to a custom RGB value (250, 250, 75).
     *
     * @return the EmbedBuilder object
     */
    public static EmbedBuilder getBuilder() {
        EmbedBuilder embedBuilder = new EmbedBuilder();
        embedBuilder.setTimestamp(ZonedDateTime.now());
        embedBuilder.setColor(new Color(250, 250, 75));

        return embedBuilder;
    }

    /**
     * Returns a MessageEmbed object with the current timestamp.
     *
     * @param embed the MessageEmbed object to add the timestamp to
     * @return the updated MessageEmbed object with the current timestamp
     */
    public static MessageEmbed withTimeOfNow(MessageEmbed embed) {
        return getBuilderFromEmbed(embed).setTimestamp(ZonedDateTime.now()).build();

    }

    public static MessageEmbed error(Exception e) {
        return errorBuilder(e).build();
    }

    public static EmbedBuilder errorBuilder(Exception e) {
        return getBuilder().setColor(Color.red).setTitle("An error occurred").setDescription(e.getMessage());
    }

    public static ActionRow delRow(String id){
        return ActionRow.of(delBtn(id));
    }
    public static ButtonImpl delBtn(String id){
        return new ButtonImpl("embed_del:" + id, "", ButtonStyle.DANGER, false, Emoji.fromUnicode("\uD83D\uDDD1"));
    }


}
