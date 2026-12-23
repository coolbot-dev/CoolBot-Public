package dev.coolbot.bot.interactions.commands.general;


import dev.coolbot.bot.db.dbutils.ReminderUtils;
import dev.coolbot.bot.db.objects.Reminder;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.time.Instant;
import java.util.Date;
import java.util.List;

public class RemindCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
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


        String content = ctx.getOptions("message").getAsString();

        ReminderUtils.addReminderToDB(new Reminder(content, ctx.getAuthorId(), date));

        ctx.respondE("Reminder " + "<t:" + date / 1000 + ":R>");
    }

    private int getIntOption(SlashCommandContext ctx, String name) {
        OptionMapping option = ctx.getOptions(name);
        return option != null ? option.getAsInt() : 0;
    }

    @Override
    public String getName() {
        return "remind";
    }

    @Override
    public String getHelp() {
        return "Sends a reminder after the specified time\nUsage: /remind message:string hours:integer";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "message", "The message to send you", true),
                new OptionData(OptionType.INTEGER, "hours", "The time in hours from now", false)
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
                        .setMaxValue(20));
    }

    @Override
    public boolean isGuildCommand() {
        return false;
    }
}
