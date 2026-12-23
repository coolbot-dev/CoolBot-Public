package dev.coolbot.bot.interactions.commands.guild;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class PurgeCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        int amount = ctx.getOptions("amount").getAsInt();
        TextChannel textChannel = ctx.getChannel().asTextChannel();
        textChannel.getIterableHistory().takeAsync(amount).thenApply(list -> {
            textChannel.deleteMessages(list).queue();
            return list;
        });
        ctx.respondE("Queued!");
    }

    @Override
    public String getName() {
        return "purge";
    }

    @Override
    public String getHelp() {
        return "Purges messages in the channel\nUsage: /purge amount:int";
    }

    @Override
    public String category() {
        return "Guild";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.INTEGER, "amount", "The amount of messages to purge", true)
                .setMinValue(2)
                .setMaxValue(100));
    }
}
