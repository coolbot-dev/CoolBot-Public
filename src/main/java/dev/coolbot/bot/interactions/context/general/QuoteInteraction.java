package dev.coolbot.bot.interactions.context.general;

import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.context.handler.IMessageInteraction;
import dev.coolbot.bot.interactions.context.handler.MessageInteractionContext;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

import static dev.coolbot.bot.utils.EmbedUtils.getEmbedBuilderFromMessage;
import static dev.coolbot.bot.utils.GeneralUtils.getJumpLinkFromMessage;

public class QuoteInteraction implements IMessageInteraction {
    @Override
    public void handle(MessageInteractionContext ctx) {
        GuildConfig guildConfig = ctx.getGuildConfig();
        GuildFeature feature = guildConfig.getFeature(GuildFeatureType.QUOTE);
        if (!feature.enabled) {
            ctx.respond("Quotes are not enabled in this guild!");
            return;
        }


        Message message = ctx.getMessage();
        EmbedBuilder embedBuilder = getEmbedBuilderFromMessage(message);
        embedBuilder.setTitle(message.getAuthor().getEffectiveName() + " once said");
        embedBuilder.setFooter("Quoted by: " + ctx.getMember().getEffectiveName() + ", original message was sent ");
        embedBuilder.setColor(651652789);

        Guild guild = ctx.getGuild();
        String channelId = feature.getOption("channel").getValue();
        TextChannel channel = guild.getTextChannelById(channelId);
        if (channel == null) {
            ctx.respond("Could not find that channel, ask your server staff to check the config!");
        }
        channel.sendMessageEmbeds(embedBuilder.build()).queue(e -> ctx.respond("Complete! " + getJumpLinkFromMessage(e)));


    }

    @Override
    public String getName() {
        return "Quote";
    }

}
