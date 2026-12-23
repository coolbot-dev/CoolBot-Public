package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.internal.utils.Helpers;

import java.text.SimpleDateFormat;
import java.time.ZoneId;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

public class TimeAtCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        Calendar calendar = Calendar.getInstance();


        int day = calendar.get(Calendar.DAY_OF_MONTH);
        int month = calendar.get(Calendar.MONTH) + 1;
        int hour = calendar.get(Calendar.HOUR_OF_DAY);
        int minute = calendar.get(Calendar.MINUTE);
        int year = calendar.get(Calendar.YEAR);
        String timezone = "America/New_York";



        day = getIntOption(ctx, "day", day);
        month = getIntOption(ctx, "month", month);
        hour = getIntOption(ctx, "hour", hour);
        minute = getIntOption(ctx, "minute", minute);
        year = getIntOption(ctx, "year", year);

        OptionMapping timezoneOption = ctx.getOptions("timezone");
        if (timezoneOption != null) {
            timezone = timezoneOption.getAsString();
        }
        calendar.setTimeZone(TimeZone.getTimeZone(ZoneId.of(timezone)));

        calendar.set(year, month - 1, day, hour, minute, 0);


        Long date = calendar.getTime().getTime();

        long timestampDate = date / 1000;

        SimpleDateFormat simpleDateFormat = new SimpleDateFormat("MM-dd-yyyy kk:mm:ss");
        String builder = Helpers.format("The America/New_York time at %s (`%s`)\n", simpleDateFormat.format(date), timestampDate) +
                "`<t:" + timestampDate + ":d>` -> <t:" + timestampDate + ":d>\n" +
                "`<t:" + timestampDate + ":D>` -> <t:" + timestampDate + ":D>\n" +
                "`<t:" + timestampDate + ":t>` -> <t:" + timestampDate + ":t>\n" +
                "`<t:" + timestampDate + ":T>` -> <t:" + timestampDate + ":T>\n" +
                "`<t:" + timestampDate + ":f>` -> <t:" + timestampDate + ":f>\n" +
                "`<t:" + timestampDate + ":F>` -> <t:" + timestampDate + ":F>\n" +
                "`<t:" + timestampDate + ":R>` -> <t:" + timestampDate + ":R>\n";

        ctx.respondE(builder);

    }

    private int getIntOption(SlashCommandContext ctx, String name, int defaultValue) {
        OptionMapping option = ctx.getOptions(name);
        return option != null ? option.getAsInt() : defaultValue;
    }

    @Override
    public String getName() {
        return "time at";
    }

    @Override
    public String getHelp() {
        return "Generates a timestamp for a certain time\nUsage:/ts in time:int unit:unit\nExample: /time in hours:1 minutes:30";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.INTEGER, "day", "The day, defaults to today", false)
                        .setMinValue(1)
                        .setMaxValue(31),
                new OptionData(OptionType.INTEGER, "month", "The month, defaults to this month", false)
                        .setMinValue(1)
                        .setMaxValue(12),
                new OptionData(OptionType.INTEGER, "hour", "The hour, defaults to this hour", false)
                        .setMinValue(1)
                        .setMaxValue(24),
                new OptionData(OptionType.INTEGER, "minute", "The minute, defaults to 0", false)
                        .setMinValue(0)
                        .setMaxValue(60),
                new OptionData(OptionType.INTEGER, "year", "The year, defaults to this year", false)
                        .setMinValue(2000)
                        .setMaxValue(2050),
                new OptionData(OptionType.STRING, "timezone", "The time zone, as a TZ identifier, default America/New_York", false)
                        .setAutoComplete(true)
        );
    }

    @Override
    public boolean isGuildCommand() {
        return false;
    }
}
