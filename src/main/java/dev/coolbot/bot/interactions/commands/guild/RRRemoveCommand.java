package dev.coolbot.bot.interactions.commands.guild;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.ReactionRoleUtils;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.events.message.react.MessageReactionAddEvent;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.requests.restaction.pagination.MessagePaginationAction;

import java.util.List;
import java.util.concurrent.TimeUnit;

public class RRRemoveCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) {
        final String messageID = ctx.getOptions("message_id").getAsString();
        String channelID;
        try {
            channelID = ReactionRoleUtils.findReactionRoleByID(messageID).getChannelSnowflakeID();
        } catch (NullPointerException e) {
            ctx.respondE("That message does not have any reaction roles attached to it!");
            return;
        }


        try {
            Long.parseLong(messageID);
        } catch (Exception e) {
            ctx.respondE("There was an issue with the messageID: " + e);
            return;
        }

        MessagePaginationAction history = ctx.getGuild().getTextChannelById(channelID).getIterableHistory();
        for (Message m : history) {
            if (m.getId().equals(messageID)) {
                break;
            }
            if (m.equals(history.getLast())) {
                ctx.respondE("That message does not exist!");
                return;
            }
        }


        ctx.getEvent().reply("React to this message with the emote you want to remove the reaction role for").queue((hook -> {
            hook.retrieveOriginal().queue(message -> {
                Bot.waiter.waitForEvent(
                        MessageReactionAddEvent.class,
                        (e) -> e.getMember().getId().equals(ctx.getAuthor().getId()),
                        (e) -> {
                            ReactionRoleUtils.removeReactionRoleFromReactionRoleByID(messageID, e.getReaction().getEmoji().toString());

                            for (Message m : history) {
                                if (m.getId().equals(messageID)) {
                                    m.removeReaction(e.getEmoji()).queue();
                                    break;
                                }
                            }
                            message.editMessage("Complete!").queue((message1 -> {
                                message1.delete().queueAfter(5, TimeUnit.SECONDS);

                            }));
                        },
                        1L, TimeUnit.MINUTES,
                        () -> {
                            ctx.respond("Timed out!");
                        }
                );
            });

        }));


    }

    @Override
    public String getName() {
        return "rr remove";
    }

    @Override
    public String getHelp() {
        return "Removes a reaction role\nUsage: /rr remove message_id:id";
    }

    @Override
    public String category() {
        return "Guild";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "message_id", "The id of the message with reactionroles", true));
    }
}
