package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.internal.utils.Helpers;

import java.time.Instant;
import java.util.Date;
import java.util.List;

public class TimeInCommand extends CommandBase {
    @Override
    public boolean isGuildCommand() {
        return false;
    }

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        int hours = getIntOption(ctx, "hours");
        int minutes = getIntOption(ctx, "minutes");
        int days = getIntOption(ctx, "days");
        int weeks = getIntOption(ctx, "weeks");


        Long date = Date.from(Instant.now()).getTime();

        date += hours * 3600000L;
        date += minutes * 60000L;
        date += days * 86400000L;
        date += weeks * 604800000L;

        long timestampDate = date / 1000;

        String builder = Helpers.format("The time in %s weeks, %s days, %s hours, %s minutes:\n", weeks, days, hours, minutes) +
                "`<t:" + timestampDate + ":d>` -> <t:" + timestampDate + ":d>\n" +
                "`<t:" + timestampDate + ":D>` -> <t:" + timestampDate + ":D>\n" +
                "`<t:" + timestampDate + ":t>` -> <t:" + timestampDate + ":t>\n" +
                "`<t:" + timestampDate + ":T>` -> <t:" + timestampDate + ":T>\n" +
                "`<t:" + timestampDate + ":f>` -> <t:" + timestampDate + ":f>\n" +
                "`<t:" + timestampDate + ":F>` -> <t:" + timestampDate + ":F>\n" +
                "`<t:" + timestampDate + ":R>` -> <t:" + timestampDate + ":R>\n";

        ctx.respond(builder);

    }

    private int getIntOption(SlashCommandContext ctx, String name) {
        OptionMapping option = ctx.getOptions(name);
        return option != null ? option.getAsInt() : 0;
    }

    @Override
    public String getName() {
        return "time in";
    }

    @Override
    public String getHelp() {
        return "Generates a timestamp for a certain time from now\nUsage:/ts in time:int unit:unit\nExample: /time in hours:1 minutes:30";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.INTEGER, "hours", "The time in hours from now", false)
                        .setMinValue(1)
                        .setMaxValue(24),
                new OptionData(OptionType.INTEGER, "minutes", "The time in minutes from now", false)
                        .setMinValue(1)
                        .setMaxValue(60),
                new OptionData(OptionType.INTEGER, "days", "The time in days from now", false)
                        .setMinValue(1)
                        .setMaxValue(7),
                new OptionData(OptionType.INTEGER, "weeks", "The time in weeks from now", false)
                        .setMinValue(1)
                        .setMaxValue(20)
        );
    }
}
