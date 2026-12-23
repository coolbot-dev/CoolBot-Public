package dev.coolbot.bot.listeners;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.Starcount;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.StarboardUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.StarredMessage;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.channel.middleman.MessageChannel;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.events.message.react.MessageReactionAddEvent;
import net.dv8tion.jda.api.events.message.react.MessageReactionRemoveEvent;
import net.dv8tion.jda.internal.components.buttons.ButtonImpl;

import java.time.ZonedDateTime;

import static dev.coolbot.bot.utils.EmbedUtils.getBuilderFromEmbed;

public class StarboardListener extends CBGenericListener {

    public StarboardListener() {
        super();
    }

    @Override
    public void onMessageReactionAdd(MessageReactionAddEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        if (!event.isFromGuild()) {
            return;
        }
        GuildConfig gc = GuildsUtils.findGuildByID(event.getGuild().getId());
        if (!gc.isStarboard()) {
            return;
        }
        try {
            event.getReaction().getEmoji().asUnicode();
        } catch (IllegalStateException e) {
            return;
        }

        try {
            if (event.getReaction().getEmoji().asUnicode().getAsCodepoints().equals("U+2b50")) {
                MessageChannel starboard = event.getGuild().getTextChannelById(gc.getStarboardChannelID());
                Message starredMessage = event.retrieveMessage().complete();

                if (event.getChannel().getId().equals(starboard.getId())) {
                    return;
                }
                if (event.getUserId().equals(starredMessage.getAuthor().getId())) {
                    return;
                }
                int count = starredMessage.getReaction(Emoji.fromUnicode("\u2B50")).getCount();
                if (count >= gc.getFeature(GuildFeatureType.STARBOARD).getOption("threshold").getValueAsInt()) {
                    if (StarboardUtils.isStarredMessageInDB(starredMessage.getId())) {
                        StarredMessage smObj = StarboardUtils.addStarToStarredMessageByID(starredMessage.getId());
                        Message starboardMessage = starboard.retrieveMessageById(smObj.getStarboardMessageID()).complete();
                        EmbedBuilder eb = getBuilderFromEmbed(starboardMessage.getEmbeds().get(0));
                        eb.setColor(Starcount.get(smObj.getStars()).getColor());
                        starboardMessage.editMessage("**" + smObj.getStars() + "** " +
                                Starcount.get(smObj.getStars()).getEmoji() + " " + starredMessage.getChannel().getAsMention()).setEmbeds(eb.build()).queue();
                    } else {
                        String starredMessageContent = starredMessage.getContentRaw();
                        if (starredMessageContent.length() > 250) {
                            starredMessageContent = starredMessageContent.substring(0, 250);
                            starredMessageContent += "...";
                        }
                        EmbedBuilder embedBuilder = EmbedUtils.getBuilder();
                        embedBuilder.setAuthor(starredMessage.getAuthor().getName(), null, starredMessage.getAuthor().getAvatarUrl());
                        embedBuilder.setDescription(starredMessageContent);
                        if (!starredMessage.getAttachments().isEmpty()) {
                            embedBuilder.setImage(starredMessage.getAttachments().get(0).getUrl());
                        }
                        embedBuilder.setColor(Starcount.get(count).getColor());
                        embedBuilder.setTimestamp(ZonedDateTime.now());
                        String finalStarredMessageContent = starredMessageContent;
                        starboard.sendMessage("**" + count + "**" + Starcount.get(count).getEmoji() + " " + starredMessage.getChannel().getAsMention())
                                .addComponents(ActionRow.of(new ButtonImpl("jump", "Go to message", ButtonStyle.LINK, "https://discord.com/channels/" +
                                        event.getGuild().getId() + "/" + event.getChannel().getId() + "/" + starredMessage.getId(), null,false, Emoji.fromUnicode("\uD83D\uDD17"))))
                                .queue((message -> {
                                    message.editMessageEmbeds(embedBuilder.build()).queue();
                                    StarboardUtils.addStarredMessageToDB(new StarredMessage(starredMessage.getId(), starredMessage.getChannel().getId(),
                                            starredMessage.getAuthor().getId(), finalStarredMessageContent,
                                            starredMessage.getGuild().getId(), message.getId(), count));
                                }));
                    }
                }
            }
        } catch (IllegalStateException e) {
            Log.error("This is from Starboard, probably doesn't matter");
            Log.logStackTrace(e, event.getGuild(), getClass().getSimpleName() + " On star add");
        }
    }

    @Override
    public void onMessageReactionRemove(MessageReactionRemoveEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        if (!event.isFromGuild()) {
            return;
        }
        GuildConfig gc = GuildsUtils.findGuildByID(event.getGuild().getId());
        if (!gc.isStarboard()) {
            return;
        }
        try {
            event.getReaction().getEmoji().asUnicode();
        } catch (IllegalStateException e) {
            return;
        }
        try {
            if (event.getReaction().getEmoji().asUnicode().getAsCodepoints().equals("U+2b50")) {
                MessageChannel starboard = event.getGuild().getTextChannelById(gc.getStarboardChannelID());
                Message starredMessage = event.retrieveMessage().complete();
                if (event.getChannel().getId().equals(starboard.getId())) {
                    return;
                }
                if (event.getUserId().equals(starredMessage.getAuthor().getId())) {
                    return;
                }
                if (StarboardUtils.isStarredMessageInDB(starredMessage.getId())) {
                    StarboardUtils.removeStarFromStarredMessageByID(starredMessage.getId());
                    StarredMessage starredMessageObject = StarboardUtils.findStarredMessageByID(starredMessage.getId());
                    Message starboardMessage = starboard.retrieveMessageById(starredMessageObject.getStarboardMessageID()).complete();
                    if (starredMessageObject.getStars() < gc.getFeature(GuildFeatureType.STARBOARD).getOption("threshold").getValueAsInt()) {
                        starboardMessage.delete().queue();
                        StarboardUtils.removeStarFromStarredMessageByID(starredMessageObject.getSnowflakeID());
                    } else {
                        EmbedBuilder eb = getBuilderFromEmbed(starboardMessage.getEmbeds().get(0));
                        eb.setColor(Starcount.get(starredMessageObject.getStars()).getColor());
                        starboardMessage.editMessage("**" + starredMessageObject.getStars() + "** " +
                                Starcount.get(starredMessageObject.getStars()).getEmoji() + " " + starredMessage.getChannel().getAsMention()).setEmbeds(eb.build()).queue();
                    }
                }
            }
        } catch (Exception e) {
            Log.error("This is from Starboard, probably doesn't matter");
            Log.logStackTrace(e, event.getGuild(), getClass().getSimpleName() + " Reaction Roles - On Reaction Remove");
        }
    }
}
