package dev.coolbot.bot.interactions.context.general;

import dev.coolbot.bot.interactions.context.handler.IMessageInteraction;
import dev.coolbot.bot.interactions.context.handler.MessageInteractionContext;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Message;

import java.util.List;

import static dev.coolbot.bot.utils.EmbedUtils.getEmbedBuilderFromMessage;
import static dev.coolbot.bot.utils.GeneralUtils.getJumpLinkFromMessage;

public class ConvertToEmbedInteraction implements IMessageInteraction {
    @Override
    public void handle(MessageInteractionContext ctx) {
        if (!ctx.getMember().hasPermission(Permission.MESSAGE_MANAGE)) {
            ctx.respond("You do not have permission to use this command!");
            return;
        }

        Message message = ctx.getMessage();
        String content = message.getContentRaw();
        List<Message.Attachment> attachments = message.getAttachments();


        String embedTitle = null;
        StringBuilder descriptionBuilder = new StringBuilder();

        String[] contentList = content.split("\n");
        for (String line : contentList) {
            if (line.startsWith("title:") && embedTitle == null) {
                embedTitle = line.substring(6);
            } else {
                descriptionBuilder.append(line);
                descriptionBuilder.append("\n");
            }
        }
        if (embedTitle == null) {
            embedTitle = ctx.getMember().getEffectiveName() + "'s embed";
        }
        EmbedBuilder embedBuilder = getEmbedBuilderFromMessage(ctx.getMessage());
        embedBuilder.setTitle(embedTitle);


        ctx.getMessage().delete().queue(e -> ctx.getChannel().sendMessageEmbeds(embedBuilder.build()).queue(m -> ctx.respond("Complete! " + getJumpLinkFromMessage(m))));


    }

    @Override
    public String getName() {
        return "Convert to embed";
    }

}
