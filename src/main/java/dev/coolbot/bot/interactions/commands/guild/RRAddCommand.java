package dev.coolbot.bot.interactions.commands.guild;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.ReactionRoleUtils;
import dev.coolbot.bot.db.objects.ReactionRole;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.events.message.react.MessageReactionAddEvent;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.requests.restaction.pagination.MessagePaginationAction;

import java.util.List;
import java.util.concurrent.TimeUnit;

public class RRAddCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) {
        TextChannel channel = ctx.getChannel().asTextChannel();
        String messageID = ctx.getOptions("message_id").getAsString();
        Role role = ctx.getOptions("role").getAsRole();


        try {
            Long.parseLong(messageID);
        } catch (Exception e) {
            ctx.respondE("There was an issue with the messageID: " + e);
            return;
        }
        if (channel == null) {
            ctx.respondE("That channel does not exist!");
            return;
        }
        if (role == null) {
            ctx.respondE("That role does not exist!");
            return;
        }
        if (!ctx.getSelfMember().canInteract(role)) {
            ctx.respondE("Unable to interact with that role! Move my role up!");
            return;
        }
        MessagePaginationAction history = channel.getIterableHistory();
        for (Message m : history) {
            if (m.getId().equals(messageID)) {
                break;
            }
            if (m.equals(history.getLast())) {
                ctx.respondE("That message does not exist!");
                return;
            }
        }

        ctx.getEvent().reply("React to this message with the emote you want to use for the role").queue((hook -> {
            hook.retrieveOriginal().queue(message -> {
                Bot.waiter.waitForEvent(
                        MessageReactionAddEvent.class,
                        (e) -> e.getMember().getId().equals(ctx.getAuthor().getId()),
                        (e) -> {
                            String emoteString = e.getReaction().getEmoji().toString();
                            if (!ReactionRoleUtils.isReactionRoleInDB(messageID)) {
                                ReactionRoleUtils.addReactionRoleToDB(new ReactionRole(messageID, channel.getId(), role.getId(), emoteString));
                            } else {
                                if (ReactionRoleUtils.isReactionRoleReactionRoleInDB(messageID, role.getId(), emoteString)) {
                                    message.editMessage("A reaction role with that emote or role already exists on this message!").queue();
                                    return;
                                }
                                ReactionRoleUtils.addReactionRoleToReactionRoleByID(messageID, role.getId(), emoteString);
                            }
                            boolean success = false;
                            for (Message m : history) {
                                if (m.getId().equals(messageID)) {
                                    m.addReaction(e.getEmoji()).queue();
                                    success = true;
                                    break;
                                }
                            }
                            if (success) {
                                message.editMessage("Complete!").queue((message1 -> {
                                    message1.delete().queueAfter(5, TimeUnit.SECONDS);

                                }));
                            } else {
                                message.editMessage("There was an error! The message could not be found!")
                                        .queue(message1 -> message1.delete().queueAfter(10, TimeUnit.SECONDS));
                            }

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
        return "rr add";
    }

    @Override
    public String getHelp() {
        return "Adds a new reaction role, must be run in the channel with the message\n" +
                "Sends another message afterwards to collect the reaction information\n" +
                "Usage: /rr add message_id:id role:role";
    }

    @Override
    public String category() {
        return "Guild";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "message_id", "The id of the message with the reaction role", true),
                new OptionData(OptionType.ROLE, "role", "The role the reaction will give", true));
    }
}
