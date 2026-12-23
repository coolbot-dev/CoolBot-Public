package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class VoteStartCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String topic = ctx.getOptions("topic").getAsString();
        long greenId = Bot.config.getVoteGreenCheckEmojiId();
        long redId = Bot.config.getVoteRedCrossEmojiId();
        ctx.respond("## " + ctx.getMember().getEffectiveName() + " has started a vote\n\n" + topic,
                (e) -> e.retrieveOriginal().queue(message ->
                        message.addReaction(Emoji.fromCustom("greencheck", greenId, false)).queue(
                                s -> message.addReaction(Emoji.fromCustom("redcross", redId, false)).queue()))
        );
    }

    @Override
    public String getName() {
        return "vote";
    }

    @Override
    public String getHelp() {
        return "Start a vote on a topic. \nUsage: /vote start topic:topic";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "topic", "The topic to vote on", true));
    }
}
